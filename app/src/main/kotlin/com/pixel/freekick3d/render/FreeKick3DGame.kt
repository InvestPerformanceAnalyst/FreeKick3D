package com.pixel.freekick3d.render

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.PerspectiveCamera
import com.badlogic.gdx.graphics.VertexAttributes.Usage
import com.badlogic.gdx.graphics.g3d.Environment
import com.badlogic.gdx.graphics.g3d.Material
import com.badlogic.gdx.graphics.g3d.Model
import com.badlogic.gdx.graphics.g3d.ModelBatch
import com.badlogic.gdx.graphics.g3d.ModelInstance
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute
import com.badlogic.gdx.graphics.g3d.attributes.FloatAttribute
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight
import com.badlogic.gdx.graphics.g3d.environment.DirectionalShadowLight
import com.badlogic.gdx.graphics.g3d.utils.DepthShaderProvider
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Vector3
import com.pixel.freekick3d.audio.SoundEffectsManager
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.KickParameters
import com.pixel.freekick3d.game.LevelConfig
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.SwipeAnalyzer
import com.pixel.freekick3d.game.SwipeSample
import com.pixel.freekick3d.physics.BulletFreeKickWorld
import com.pixel.freekick3d.physics.PhysicsEventListener
import com.pixel.freekick3d.physics.ShotOutcome
import com.pixel.freekick3d.physics.ShotPhase
import com.pixel.freekick3d.physics.TrailPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

interface GameHudCallbacks {
    fun onLevelLoaded(level: LevelConfig, attempts: Int)
    fun onKickLaunched(kick: KickParameters, attempts: Int)
    fun onShotResolved(outcome: ShotOutcome, starsEarned: Int, kick: KickParameters?, unlockedNext: Boolean)
}

class FreeKick3DGame(
    private val saveManager: GameSaveManager,
    private val soundManager: SoundEffectsManager,
    private val hudCallbacks: GameHudCallbacks,
    private val screenDensity: Float,
) : ApplicationAdapter(), PhysicsEventListener {

    private lateinit var camera: PerspectiveCamera
    private lateinit var modelBatch: ModelBatch
    private lateinit var shadowBatch: ModelBatch
    private lateinit var shapeRenderer: ShapeRenderer
    private lateinit var environment: Environment
    private lateinit var shadowLight: DirectionalShadowLight
    private lateinit var textures: ProceduralTextures
    private lateinit var physicsWorld: BulletFreeKickWorld

    private val disposableModels = mutableListOf<Model>()
    private val staticSceneInstances = mutableListOf<ModelInstance>()
    private val netInstances = mutableListOf<ModelInstance>()
    private lateinit var skyDomeInstance: ModelInstance
    private lateinit var ballInstance: ModelInstance
    private lateinit var trailBeadModel: Model
    private lateinit var ghostBeadModel: Model
    private val trailBeadPool = mutableListOf<ModelInstance>()
    private val ghostBeadPool = mutableListOf<ModelInstance>()

    // Articulated human character parts (pre-allocated instances for zero GC & accurate deferred ModelBatch)
    private lateinit var defenderParts: ArticulatedHumanModels
    private lateinit var goalieParts: ArticulatedHumanModels
    private val defenderInstances = mutableListOf<ArticulatedHumanInstance>()
    private lateinit var goalieInstance: ArticulatedHumanInstance

    private val swipeSamples = mutableListOf<SwipeSample>()
    private var isSwiping = false
    private var animTime = 0f

    private val camPos = Vector3()
    private val camLookAt = Vector3()
    private val targetCamPos = Vector3()
    private val targetCamLookAt = Vector3()
    private val ballPos = Vector3()
    private val ballTransform = Matrix4()
    private val tmpRootMatrix = Matrix4()
    private val tmpLocalMatrix = Matrix4()

    @Volatile
    private var pendingLevelToLoad: Int? = null

    @Volatile
    private var pendingRetry = false

    @Volatile
    var inputLockedByOverlay: Boolean = false

    private data class ArticulatedHumanModels(
        val head: Model,
        val hair: Model,
        val torso: Model,
        val shorts: Model,
        val leg: Model,
        val sock: Model,
        val cleat: Model,
        val arm: Model,
        val hand: Model,
    ) {
        fun dispose() {
            head.dispose(); hair.dispose(); torso.dispose(); shorts.dispose()
            leg.dispose(); sock.dispose(); cleat.dispose(); arm.dispose(); hand.dispose()
        }
    }

    private class ArticulatedHumanInstance(parts: ArticulatedHumanModels) {
        val head = ModelInstance(parts.head)
        val hair = ModelInstance(parts.hair)
        val torso = ModelInstance(parts.torso)
        val shorts = ModelInstance(parts.shorts)
        val leftLeg = ModelInstance(parts.leg)
        val rightLeg = ModelInstance(parts.leg)
        val leftSock = ModelInstance(parts.sock)
        val rightSock = ModelInstance(parts.sock)
        val leftCleat = ModelInstance(parts.cleat)
        val rightCleat = ModelInstance(parts.cleat)
        val leftArm = ModelInstance(parts.arm)
        val rightArm = ModelInstance(parts.arm)
        val leftHand = ModelInstance(parts.hand)
        val rightHand = ModelInstance(parts.hand)

        val allParts = listOf(
            head, hair, torso, shorts,
            leftLeg, rightLeg, leftSock, rightSock, leftCleat, rightCleat,
            leftArm, rightArm, leftHand, rightHand,
        )
    }

    override fun create() {
        textures = ProceduralTextures()
        physicsWorld = BulletFreeKickWorld(this)

        camera = PerspectiveCamera(52f, Gdx.graphics.width.toFloat(), Gdx.graphics.height.toFloat()).apply {
            near = 0.25f
            far = 260f
        }

        modelBatch = ModelBatch()
        shadowBatch = ModelBatch(DepthShaderProvider())
        shapeRenderer = ShapeRenderer()

        // Stadium twilight + floodlight lighting with real-time dynamic shadow map
        shadowLight = DirectionalShadowLight(2048, 2048, 44f, 44f, 1f, 95f)
        shadowLight.set(0.95f, 0.93f, 0.88f, -0.35f, -0.82f, -0.45f)

        environment = Environment().apply {
            set(ColorAttribute(ColorAttribute.AmbientLight, 0.42f, 0.45f, 0.50f, 1f))
            set(ColorAttribute(ColorAttribute.Fog, 0.16f, 0.24f, 0.36f, 1f))
            add(shadowLight)
            add(DirectionalLight().set(0.32f, 0.38f, 0.52f, 0.45f, -0.5f, 0.7f))
            shadowMap = shadowLight
        }

        build3DScene()

        // Load saved level
        val startLevel = LevelRepository.getLevel(saveManager.currentLevel)
        loadLevelInternal(startLevel)

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer != 0 || inputLockedByOverlay) return false
                if (physicsWorld.phase != ShotPhase.READY) return false
                swipeSamples.clear()
                swipeSamples.add(SwipeSample(screenX.toFloat(), screenY.toFloat(), System.currentTimeMillis()))
                isSwiping = true
                return true
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (pointer != 0 || !isSwiping || inputLockedByOverlay) return false
                val now = System.currentTimeMillis()
                val last = swipeSamples.lastOrNull()
                if (last == null || hypot((screenX - last.xPx).toDouble(), (screenY - last.yPx).toDouble()) >= 4.0) {
                    swipeSamples.add(SwipeSample(screenX.toFloat(), screenY.toFloat(), now))
                }
                return true
            }

            override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer != 0 || !isSwiping) return false
                isSwiping = false
                if (inputLockedByOverlay || physicsWorld.phase != ShotPhase.READY) {
                    swipeSamples.clear()
                    return false
                }
                swipeSamples.add(SwipeSample(screenX.toFloat(), screenY.toFloat(), System.currentTimeMillis()))

                val kick = SwipeAnalyzer.analyze(
                    samples = swipeSamples,
                    screenWidthPx = Gdx.graphics.width.toFloat(),
                    screenHeightPx = Gdx.graphics.height.toFloat(),
                    density = screenDensity,
                    ballX = physicsWorld.level.ballX,
                    ballZ = physicsWorld.level.ballZ,
                )
                swipeSamples.clear()

                if (kick != null) {
                    physicsWorld.launchBall(kick)
                    saveManager.recordAttempt()
                    soundManager.playKick(kick.powerNormalized)
                    hudCallbacks.onKickLaunched(kick, physicsWorld.attemptsOnCurrentLevel)
                }
                return true
            }
        }
    }

    fun requestLoadLevel(levelNumber: Int) {
        pendingLevelToLoad = levelNumber
    }

    fun requestRetry() {
        pendingRetry = true
    }

    private fun loadLevelInternal(config: LevelConfig) {
        saveManager.currentLevel = config.levelNumber
        physicsWorld.loadLevel(config, preserveAttempts = false)
        snapCameraToReadyPose()
        soundManager.playWhistle()
        hudCallbacks.onLevelLoaded(config, physicsWorld.attemptsOnCurrentLevel)
    }

    private fun build3DScene() {
        val mb = ModelBuilder()
        val posNormTex = (Usage.Position or Usage.Normal or Usage.TextureCoordinates).toLong()
        val posNorm = (Usage.Position or Usage.Normal).toLong()

        // 1. Sky Dome
        val skyMat = Material(
            TextureAttribute.createDiffuse(textures.skyTexture),
            IntAttribute.createCullFace(GL20.GL_NONE),
        )
        val skyModel = mb.createSphere(210f, 210f, 210f, 24, 16, skyMat, posNormTex)
        disposableModels.add(skyModel)
        skyDomeInstance = ModelInstance(skyModel)

        // 2. Stadium Pitch (70m x 52m mapped accurately so goal line is at Z=0)
        val pitchMat = Material(
            TextureAttribute.createDiffuse(textures.pitchTexture),
            ColorAttribute.createSpecular(0.10f, 0.14f, 0.10f, 1f),
            FloatAttribute.createShininess(6f),
        )
        val pitchModel = mb.createRect(
            -35f, 0f, -10f,
            -35f, 0f, 42f,
            35f, 0f, 42f,
            35f, 0f, -10f,
            0f, 1f, 0f,
            pitchMat,
            posNormTex,
        )
        disposableModels.add(pitchModel)
        staticSceneInstances.add(ModelInstance(pitchModel))

        // 3. Soccer Ball (32-panel textured FIFA Size 5 sphere)
        val ballMat = Material(
            TextureAttribute.createDiffuse(textures.ballTexture),
            ColorAttribute.createSpecular(0.45f, 0.45f, 0.45f, 1f),
            FloatAttribute.createShininess(28f),
        )
        val d = BulletFreeKickWorld.BALL_RADIUS * 2f
        val ballModel = mb.createSphere(d, d, d, 24, 24, ballMat, posNormTex)
        disposableModels.add(ballModel)
        ballInstance = ModelInstance(ballModel)

        // 4. Goal Frame (glossy white tubular posts, crossbar, back stanchions)
        val postMat = Material(
            ColorAttribute.createDiffuse(0.96f, 0.97f, 0.98f, 1f),
            ColorAttribute.createSpecular(0.75f, 0.75f, 0.75f, 1f),
            FloatAttribute.createShininess(48f),
        )
        val gw = BulletFreeKickWorld.GOAL_HALF_WIDTH
        val gh = BulletFreeKickWorld.GOAL_HEIGHT
        val gd = BulletFreeKickWorld.GOAL_DEPTH
        val pr = BulletFreeKickWorld.POST_RADIUS * 2f

        val postModel = mb.createCylinder(pr, gh, pr, 16, postMat, posNorm)
        val crossbarModel = mb.createCylinder(pr, gw * 2f + pr, pr, 16, postMat, posNorm)
        val backSupportModel = mb.createCylinder(0.055f, gd, 0.055f, 10, postMat, posNorm)
        val backBarModel = mb.createCylinder(0.055f, gw * 2f, 0.055f, 10, postMat, posNorm)
        disposableModels.addAll(listOf(postModel, crossbarModel, backSupportModel, backBarModel))

        staticSceneInstances.add(ModelInstance(postModel).apply { transform.setToTranslation(-gw, gh * 0.5f, 0f) })
        staticSceneInstances.add(ModelInstance(postModel).apply { transform.setToTranslation(gw, gh * 0.5f, 0f) })
        staticSceneInstances.add(ModelInstance(crossbarModel).apply {
            transform.setToTranslation(0f, gh, 0f).rotate(Vector3.Z, 90f)
        })
        // Back frame stanchions
        staticSceneInstances.add(ModelInstance(backSupportModel).apply {
            transform.setToTranslation(-gw, gh, -gd * 0.5f).rotate(Vector3.X, 90f)
        })
        staticSceneInstances.add(ModelInstance(backSupportModel).apply {
            transform.setToTranslation(gw, gh, -gd * 0.5f).rotate(Vector3.X, 90f)
        })
        staticSceneInstances.add(ModelInstance(postModel).apply {
            transform.setToTranslation(-gw, gh * 0.5f, -gd)
        })
        staticSceneInstances.add(ModelInstance(postModel).apply {
            transform.setToTranslation(gw, gh * 0.5f, -gd)
        })
        staticSceneInstances.add(ModelInstance(backBarModel).apply {
            transform.setToTranslation(0f, gh, -gd).rotate(Vector3.Z, 90f)
        })
        staticSceneInstances.add(ModelInstance(backBarModel).apply {
            transform.setToTranslation(0f, 0.03f, -gd).rotate(Vector3.Z, 90f)
        })

        // 5. Semi-transparent 3D Goal Net (back, left, right, top)
        val netMat = Material(
            TextureAttribute.createDiffuse(textures.netTexture),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.85f),
            IntAttribute.createCullFace(GL20.GL_NONE),
        )
        val backNet = mb.createRect(
            -gw, 0f, -gd,
            gw, 0f, -gd,
            gw, gh, -gd,
            -gw, gh, -gd,
            0f, 0f, 1f,
            netMat, posNormTex,
        )
        val leftNet = mb.createRect(
            -gw, 0f, 0f,
            -gw, 0f, -gd,
            -gw, gh, -gd,
            -gw, gh, 0f,
            1f, 0f, 0f,
            netMat, posNormTex,
        )
        val rightNet = mb.createRect(
            gw, 0f, -gd,
            gw, 0f, 0f,
            gw, gh, 0f,
            gw, gh, -gd,
            -1f, 0f, 0f,
            netMat, posNormTex,
        )
        val topNet = mb.createRect(
            -gw, gh, -gd,
            gw, gh, -gd,
            gw, gh, 0f,
            -gw, gh, 0f,
            0f, -1f, 0f,
            netMat, posNormTex,
        )
        disposableModels.addAll(listOf(backNet, leftNet, rightNet, topNet))
        netInstances.add(ModelInstance(backNet))
        netInstances.add(ModelInstance(leftNet))
        netInstances.add(ModelInstance(rightNet))
        netInstances.add(ModelInstance(topNet))

        // 6. Stadium Perimeter LED Boards
        val adMat = Material(TextureAttribute.createDiffuse(textures.adBoardTexture))
        val adBack = mb.createBox(64f, 1.15f, 0.3f, adMat, posNormTex)
        val adSide = mb.createBox(0.3f, 1.15f, 52f, adMat, posNormTex)
        disposableModels.addAll(listOf(adBack, adSide))
        staticSceneInstances.add(ModelInstance(adBack).apply { transform.setToTranslation(0f, 0.58f, -6.5f) })
        staticSceneInstances.add(ModelInstance(adSide).apply { transform.setToTranslation(-32f, 0.58f, 16f) })
        staticSceneInstances.add(ModelInstance(adSide).apply { transform.setToTranslation(32f, 0.58f, 16f) })

        // 7. Tiered Stadium Grandstands with Crowd Texture + Canopy Roof
        val crowdMat = Material(TextureAttribute.createDiffuse(textures.crowdTexture))
        val roofMat = Material(ColorAttribute.createDiffuse(0.14f, 0.17f, 0.23f, 1f))
        val standBack = mb.createBox(72f, 13f, 9f, crowdMat, posNormTex)
        val standSide = mb.createBox(9f, 12f, 62f, crowdMat, posNormTex)
        val roofBack = mb.createBox(74f, 0.9f, 14f, roofMat, posNorm)
        val roofSide = mb.createBox(13f, 0.9f, 64f, roofMat, posNorm)
        disposableModels.addAll(listOf(standBack, standSide, roofBack, roofSide))

        staticSceneInstances.add(ModelInstance(standBack).apply {
            transform.setToTranslation(0f, 6.2f, -15.5f).rotate(Vector3.X, 24f)
        })
        staticSceneInstances.add(ModelInstance(roofBack).apply {
            transform.setToTranslation(0f, 15.2f, -14.2f)
        })
        staticSceneInstances.add(ModelInstance(standSide).apply {
            transform.setToTranslation(-39f, 5.8f, 15f).rotate(Vector3.Z, -22f)
        })
        staticSceneInstances.add(ModelInstance(roofSide).apply {
            transform.setToTranslation(-37.5f, 14.5f, 15f)
        })
        staticSceneInstances.add(ModelInstance(standSide).apply {
            transform.setToTranslation(39f, 5.8f, 15f).rotate(Vector3.Z, 22f)
        })
        staticSceneInstances.add(ModelInstance(roofSide).apply {
            transform.setToTranslation(37.5f, 14.5f, 15f)
        })

        // 8. Four Stadium Floodlight Towers with Bright Light Panels
        val towerMat = Material(ColorAttribute.createDiffuse(0.28f, 0.31f, 0.36f, 1f))
        val lampMat = Material(
            ColorAttribute.createDiffuse(1f, 0.98f, 0.88f, 1f),
            ColorAttribute.createEmissive(0.95f, 0.92f, 0.78f, 1f),
        )
        val towerPole = mb.createCylinder(0.45f, 26f, 0.45f, 8, towerMat, posNorm)
        val lampHead = mb.createBox(5.5f, 2.2f, 0.6f, lampMat, posNorm)
        disposableModels.addAll(listOf(towerPole, lampHead))

        val towerCoords = listOf(
            floatArrayOf(-33f, -13f, 28f),
            floatArrayOf(33f, -13f, -28f),
            floatArrayOf(-35f, 34f, 130f),
            floatArrayOf(35f, 34f, -130f),
        )
        for (tc in towerCoords) {
            staticSceneInstances.add(ModelInstance(towerPole).apply { transform.setToTranslation(tc[0], 13f, tc[1]) })
            staticSceneInstances.add(ModelInstance(lampHead).apply {
                transform.setToTranslation(tc[0], 26.2f, tc[1]).rotate(Vector3.Y, tc[2]).rotate(Vector3.X, 18f)
            })
        }

        // 9. Articulated 3D Players (Royal Blue Defenders + Neon Lime Goalkeeper)
        defenderParts = createHumanModels(
            mb = mb,
            jerseyColor = Color(0.11f, 0.34f, 0.82f, 1f),
            shortsColor = Color(0.08f, 0.12f, 0.24f, 1f),
            sockColor = Color(0.11f, 0.34f, 0.82f, 1f),
            gloveColor = Color(0.86f, 0.68f, 0.56f, 1f),
        )
        goalieParts = createHumanModels(
            mb = mb,
            jerseyColor = Color(0.85f, 0.92f, 0.12f, 1f),
            shortsColor = Color(0.12f, 0.14f, 0.16f, 1f),
            sockColor = Color(0.85f, 0.92f, 0.12f, 1f),
            gloveColor = Color(0.98f, 0.98f, 0.98f, 1f),
        )
        repeat(6) { defenderInstances.add(ArticulatedHumanInstance(defenderParts)) }
        goalieInstance = ArticulatedHumanInstance(goalieParts)

        // 10. Glowing 3D Flight Trail Tracer Beads (pooled for deferred ModelBatch)
        val beadMat = Material(
            ColorAttribute.createDiffuse(0.15f, 0.95f, 1.0f, 1f),
            ColorAttribute.createEmissive(0.12f, 0.82f, 0.95f, 1f),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.85f),
        )
        trailBeadModel = mb.createSphere(0.11f, 0.11f, 0.11f, 8, 8, beadMat, posNorm)
        repeat(64) { trailBeadPool.add(ModelInstance(trailBeadModel)) }

        val ghostMat = Material(
            ColorAttribute.createDiffuse(1f, 1f, 1f, 0.38f),
            ColorAttribute.createEmissive(0.6f, 0.7f, 0.8f, 0.38f),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.38f),
        )
        ghostBeadModel = mb.createSphere(0.08f, 0.08f, 0.08f, 6, 6, ghostMat, posNorm)
        repeat(48) { ghostBeadPool.add(ModelInstance(ghostBeadModel)) }
    }

    private fun createHumanModels(
        mb: ModelBuilder,
        jerseyColor: Color,
        shortsColor: Color,
        sockColor: Color,
        gloveColor: Color,
    ): ArticulatedHumanModels {
        val attrs = (Usage.Position or Usage.Normal).toLong()
        val skinMat = Material(ColorAttribute.createDiffuse(0.84f, 0.66f, 0.54f, 1f))
        val hairMat = Material(ColorAttribute.createDiffuse(0.14f, 0.10f, 0.08f, 1f))
        val jerseyMat = Material(
            ColorAttribute.createDiffuse(jerseyColor),
            ColorAttribute.createSpecular(0.18f, 0.18f, 0.18f, 1f),
        )
        val shortsMat = Material(ColorAttribute.createDiffuse(shortsColor))
        val sockMat = Material(ColorAttribute.createDiffuse(sockColor))
        val cleatMat = Material(ColorAttribute.createDiffuse(0.10f, 0.10f, 0.12f, 1f))
        val gloveMat = Material(ColorAttribute.createDiffuse(gloveColor))

        return ArticulatedHumanModels(
            head = mb.createSphere(0.23f, 0.25f, 0.23f, 12, 12, skinMat, attrs),
            hair = mb.createSphere(0.24f, 0.15f, 0.24f, 10, 8, hairMat, attrs),
            torso = mb.createBox(0.42f, 0.56f, 0.24f, jerseyMat, attrs),
            shorts = mb.createBox(0.38f, 0.26f, 0.23f, shortsMat, attrs),
            leg = mb.createCylinder(0.13f, 0.42f, 0.13f, 8, skinMat, attrs),
            sock = mb.createCylinder(0.11f, 0.36f, 0.11f, 8, sockMat, attrs),
            cleat = mb.createBox(0.12f, 0.09f, 0.26f, cleatMat, attrs),
            arm = mb.createCylinder(0.10f, 0.54f, 0.10f, 8, jerseyMat, attrs),
            hand = mb.createSphere(0.13f, 0.13f, 0.13f, 8, 8, gloveMat, attrs),
        )
    }

    override fun render() {
        val dt = Gdx.graphics.deltaTime.coerceIn(0.001f, 0.05f)
        animTime += dt

        pendingLevelToLoad?.let { lvl ->
            pendingLevelToLoad = null
            loadLevelInternal(LevelRepository.getLevel(lvl))
        }
        if (pendingRetry) {
            pendingRetry = false
            physicsWorld.retryCurrentLevel()
            snapCameraToReadyPose()
            hudCallbacks.onLevelLoaded(physicsWorld.level, physicsWorld.attemptsOnCurrentLevel)
        }

        // 1. Step real Bullet physics
        physicsWorld.step(dt)

        // 2. Sync ball, articulated players, & smooth broadcast camera
        physicsWorld.getBallTransform(ballTransform)
        ballInstance.transform.set(ballTransform)
        physicsWorld.getBallPosition(ballPos)
        updateAllPlayerPoses()
        updateCamera(dt)

        // 3. Animate subtle goal net ripple on impact
        if (physicsWorld.netRippleStrength > 0.01f) {
            val wobble = sin(animTime * 28f) * 0.11f * physicsWorld.netRippleStrength
            netInstances[0].transform.idt().setToTranslation(0f, 0f, wobble)
        } else {
            netInstances[0].transform.idt()
        }

        // 4. Shadow map pass
        shadowLight.begin(Vector3(0f, 1f, physicsWorld.level.ballZ * 0.45f), camera.direction)
        shadowBatch.begin(shadowLight.camera)
        shadowBatch.render(ballInstance)
        renderAllPlayers(shadowBatch, null)
        for (i in 1..3) shadowBatch.render(staticSceneInstances[i])
        shadowBatch.end()
        shadowLight.end()

        // 5. Main 3D scene render pass
        Gdx.gl.glViewport(0, 0, Gdx.graphics.width, Gdx.graphics.height)
        Gdx.gl.glClearColor(0.09f, 0.15f, 0.28f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)

        modelBatch.begin(camera)
        modelBatch.render(skyDomeInstance)
        for (inst in staticSceneInstances) {
            modelBatch.render(inst, environment)
        }
        renderAllPlayers(modelBatch, environment)
        modelBatch.render(ballInstance, environment)
        renderTrailBeads3D(modelBatch)
        for (net in netInstances) {
            modelBatch.render(net, environment)
        }
        modelBatch.end()

        // 6. Visible 3D Flight Track Ribbon + Ground Shadow Dots + Aim Chevron
        render3DFlightTracksAndGuides()

        // 7. Live 2D Finger Swipe Ribbon overlay
        if (isSwiping && swipeSamples.size >= 2) {
            renderLiveSwipeRibbon()
        }
    }

    private fun updateAllPlayerPoses() {
        val count = physicsWorld.wallPlayers.size.coerceAtMost(defenderInstances.size)
        for (i in 0 until count) {
            val wp = physicsWorld.wallPlayers[i]
            tmpRootMatrix.idt()
                .setToTranslation(wp.baseX, wp.currentJumpY, wp.baseZ)
                .rotate(Vector3.Y, wp.facingYawDeg)
            val armFold = if (wp.currentJumpY > 0.05f) 18f else 0f
            poseHuman(defenderInstances[i], tmpRootMatrix, armRaiseAngle = armFold, isKeeper = false)
        }

        val g = physicsWorld.goalie
        val diveLift = g.y - abs(g.diveAngleDeg) / 72f * 0.25f
        tmpRootMatrix.idt()
            .setToTranslation(g.x, diveLift.coerceAtLeast(0.05f), g.z)
            .rotate(Vector3.Z, g.diveAngleDeg)
        val armAngle = 25f + g.armRaise * 125f
        poseHuman(goalieInstance, tmpRootMatrix, armRaiseAngle = armAngle, isKeeper = true)
    }

    private fun renderAllPlayers(batch: ModelBatch, env: Environment?) {
        val count = physicsWorld.wallPlayers.size.coerceAtMost(defenderInstances.size)
        for (i in 0 until count) {
            for (part in defenderInstances[i].allParts) {
                if (env != null) batch.render(part, env) else batch.render(part)
            }
        }
        for (part in goalieInstance.allParts) {
            if (env != null) batch.render(part, env) else batch.render(part)
        }
    }

    private fun poseHuman(
        human: ArticulatedHumanInstance,
        root: Matrix4,
        armRaiseAngle: Float,
        isKeeper: Boolean,
    ) {
        fun place(part: ModelInstance, x: Float, y: Float, z: Float) {
            part.transform.set(root).mul(tmpLocalMatrix.idt().setToTranslation(x, y, z))
        }

        val s = if (isKeeper) 1.07f else 1.0f
        place(human.leftCleat, -0.12f, 0.045f, 0.05f)
        place(human.rightCleat, 0.12f, 0.045f, 0.05f)
        place(human.leftSock, -0.12f, 0.26f * s, 0f)
        place(human.rightSock, 0.12f, 0.26f * s, 0f)
        place(human.leftLeg, -0.12f, 0.63f * s, 0f)
        place(human.rightLeg, 0.12f, 0.63f * s, 0f)
        place(human.shorts, 0f, 0.90f * s, 0f)
        place(human.torso, 0f, 1.29f * s, 0f)
        place(human.head, 0f, 1.69f * s, 0f)
        place(human.hair, 0f, 1.76f * s, -0.01f)

        val shoulderY = 1.50f * s
        val zForward = if (!isKeeper) 0.08f else 0f
        val leftSpread = -(if (isKeeper) 25f + armRaiseAngle else 14f + armRaiseAngle)
        val rightSpread = +(if (isKeeper) 25f + armRaiseAngle else 14f + armRaiseAngle)

        human.leftArm.transform.set(root).mul(
            tmpLocalMatrix.idt().setToTranslation(-0.27f, shoulderY, 0f)
                .rotate(Vector3.Z, leftSpread).translate(0f, -0.25f, zForward)
        )
        human.leftHand.transform.set(root).mul(
            tmpLocalMatrix.idt().setToTranslation(-0.27f, shoulderY, 0f)
                .rotate(Vector3.Z, leftSpread).translate(0f, -0.53f, zForward)
        )
        human.rightArm.transform.set(root).mul(
            tmpLocalMatrix.idt().setToTranslation(0.27f, shoulderY, 0f)
                .rotate(Vector3.Z, rightSpread).translate(0f, -0.25f, zForward)
        )
        human.rightHand.transform.set(root).mul(
            tmpLocalMatrix.idt().setToTranslation(0.27f, shoulderY, 0f)
                .rotate(Vector3.Z, rightSpread).translate(0f, -0.53f, zForward)
        )
    }

    private fun renderTrailBeads3D(batch: ModelBatch) {
        val ghost = physicsWorld.previousTrail
        if (ghost.size > 3) {
            val step = (ghost.size / ghostBeadPool.size).coerceAtLeast(3)
            var poolIdx = 0
            var idx = 0
            while (idx < ghost.size && poolIdx < ghostBeadPool.size) {
                val pt = ghost[idx]
                val inst = ghostBeadPool[poolIdx++]
                inst.transform.idt().setToTranslation(pt.x, pt.y, pt.z)
                batch.render(inst)
                idx += step
            }
        }

        val trail = physicsWorld.currentTrail
        if (trail.size > 1) {
            val step = (trail.size / trailBeadPool.size).coerceAtLeast(2)
            var poolIdx = 0
            var idx = 0
            while (idx < trail.size && poolIdx < trailBeadPool.size) {
                val pt = trail[idx]
                val scale = 0.72f + 0.48f * (idx.toFloat() / trail.size.toFloat())
                val inst = trailBeadPool[poolIdx++]
                inst.transform.idt().setToTranslation(pt.x, pt.y, pt.z).scale(scale, scale, scale)
                batch.render(inst)
                idx += step
            }
        }
    }

    private fun render3DFlightTracksAndGuides() {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        Gdx.gl.glLineWidth(5f)

        shapeRenderer.projectionMatrix = camera.combined
        shapeRenderer.begin(ShapeRenderer.ShapeType.Line)

        // 1. Subtle ghost flight track from previous try on this level
        drawTrailLines(physicsWorld.previousTrail, isGhost = true)

        // 2. Bright live 3D flight track + ground projection shadow track
        drawTrailLines(physicsWorld.currentTrail, isGhost = false)

        // 3. Pre-kick aim chevron on the pitch + optional wind arrow (Levels 25-30)
        if (physicsWorld.phase == ShotPhase.READY) {
            val bx = physicsWorld.level.ballX
            val bz = physicsWorld.level.ballZ
            val dist = hypot(bx.toDouble(), bz.toDouble()).toFloat().coerceAtLeast(1f)
            val fx = -bx / dist
            val fz = -bz / dist
            val rx = -fz
            val rz = fx

            val pulse = 0.55f + 0.35f * sin(animTime * 4.5f)
            shapeRenderer.color = Color(0.25f, 0.96f, 0.82f, pulse)
            val tipX = bx + fx * 2.2f
            val tipZ = bz + fz * 2.2f
            shapeRenderer.line(bx + fx * 0.45f, 0.04f, bz + fz * 0.45f, tipX, 0.04f, tipZ)
            shapeRenderer.line(tipX, 0.04f, tipZ, tipX - fx * 0.48f + rx * 0.35f, 0.04f, tipZ - fz * 0.48f + rz * 0.35f)
            shapeRenderer.line(tipX, 0.04f, tipZ, tipX - fx * 0.48f - rx * 0.35f, 0.04f, tipZ - fz * 0.48f - rz * 0.35f)
        }

        shapeRenderer.end()
        Gdx.gl.glLineWidth(1f)
    }

    private fun drawTrailLines(trail: List<TrailPoint>, isGhost: Boolean) {
        if (trail.size < 2) return
        val n = trail.size
        for (i in 1 until n) {
            val a = trail[i - 1]
            val b = trail[i]
            val frac = i.toFloat() / n.toFloat()
            if (isGhost) {
                shapeRenderer.color = Color(1f, 1f, 1f, 0.30f * frac)
                shapeRenderer.line(a.x, a.y, a.z, b.x, b.y, b.z)
            } else {
                // Vivid cyan -> gold flight ribbon (3 parallel offset lines for visual thickness!)
                val r = 0.15f + 0.85f * frac
                val g = 0.95f - 0.18f * frac
                val bl = 1.0f - 0.80f * frac
                shapeRenderer.color = Color(r, g, bl, 0.92f)
                shapeRenderer.line(a.x, a.y, a.z, b.x, b.y, b.z)
                shapeRenderer.line(a.x, a.y + 0.03f, a.z, b.x, b.y + 0.03f, b.z)
                shapeRenderer.line(a.x, a.y - 0.03f, a.z, b.x, b.y - 0.03f, b.z)

                // Ground shadow projection track on the turf for crystal-clear 3D depth perception
                shapeRenderer.color = Color(1f, 1f, 1f, 0.28f)
                shapeRenderer.line(a.x, 0.035f, a.z, b.x, 0.035f, b.z)
            }
        }
    }

    private fun renderLiveSwipeRibbon() {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        val w = Gdx.graphics.width.toFloat()
        val h = Gdx.graphics.height.toFloat()
        shapeRenderer.projectionMatrix.setToOrtho2D(0f, 0f, w, h)
        shapeRenderer.begin(ShapeRenderer.ShapeType.Filled)

        val count = swipeSamples.size
        for (i in 1 until count) {
            val a = swipeSamples[i - 1]
            val b = swipeSamples[i]
            val t = i.toFloat() / count.toFloat()
            val radius = (3.5f + 6.5f * t) * screenDensity
            shapeRenderer.color = Color(0.15f + 0.85f * t, 0.95f - 0.15f * t, 1.0f - 0.85f * t, 0.35f + 0.55f * t)
            shapeRenderer.rectLine(a.xPx, h - a.yPx, b.xPx, h - b.yPx, radius)
        }
        val tip = swipeSamples.last()
        shapeRenderer.color = Color(1f, 0.90f, 0.22f, 0.95f)
        shapeRenderer.circle(tip.xPx, h - tip.yPx, 10f * screenDensity)

        shapeRenderer.end()
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
    }

    private fun snapCameraToReadyPose() {
        computeReadyCamera(camPos, camLookAt)
        targetCamPos.set(camPos)
        targetCamLookAt.set(camLookAt)
        camera.position.set(camPos)
        camera.lookAt(camLookAt)
        camera.up.set(Vector3.Y)
        camera.update()
    }

    private fun computeReadyCamera(outPos: Vector3, outLook: Vector3) {
        val bx = physicsWorld.level.ballX
        val bz = physicsWorld.level.ballZ
        val dist = hypot(bx.toDouble(), bz.toDouble()).toFloat().coerceAtLeast(1f)
        val fx = -bx / dist
        val fz = -bz / dist

        // Stand 5.2m behind the ball, 2.05m high, looking through the ball at the goal
        outPos.set(bx - fx * 5.2f, 2.05f, bz - fz * 5.2f)
        outLook.set(bx * 0.16f, 1.45f, 0f)
    }

    private fun updateCamera(dt: Float) {
        when (physicsWorld.phase) {
            ShotPhase.READY -> {
                computeReadyCamera(targetCamPos, targetCamLookAt)
                // Gentle camera breathing for realism
                targetCamPos.y += sin(animTime * 1.4f) * 0.03f
            }
            ShotPhase.IN_FLIGHT, ShotPhase.RESOLVED -> {
                computeReadyCamera(targetCamPos, targetCamLookAt)
                // Smoothly glide forward & track the curving ball toward the goal
                val progress = ((physicsWorld.level.ballZ - ballPos.z) / physicsWorld.level.ballZ.coerceAtLeast(1f))
                    .coerceIn(0f, 1.15f)
                targetCamPos.lerp(Vector3(ballPos.x * 0.45f, 2.55f, (ballPos.z + 8.5f).coerceAtLeast(7.0f)), progress * 0.55f)
                targetCamLookAt.set(
                    ballPos.x.coerceIn(-4.8f, 4.8f) * 0.65f,
                    (ballPos.y * 0.55f + 1.0f).coerceIn(0.8f, 3.6f),
                    ballPos.z.coerceIn(-1.5f, physicsWorld.level.ballZ * 0.6f) * 0.45f,
                )
            }
        }

        val lerpFactor = (dt * 4.2f).coerceIn(0.02f, 0.35f)
        camPos.lerp(targetCamPos, lerpFactor)
        camLookAt.lerp(targetCamLookAt, lerpFactor * 1.3f)

        camera.position.set(camPos)
        camera.lookAt(camLookAt)
        camera.up.set(Vector3.Y)
        camera.update()
    }

    override fun resize(width: Int, height: Int) {
        camera.viewportWidth = width.toFloat()
        camera.viewportHeight = height.toFloat()
        camera.update()
    }

    // === PhysicsEventListener callbacks ===
    override fun onPostHit() = soundManager.playPostClang()
    override fun onWallHit() = soundManager.playWallHit()
    override fun onGoalieSave() = soundManager.playSave()

    override fun onNetImpact(impactX: Float, impactY: Float, impactZ: Float) {
        soundManager.playNetSwish()
    }

    override fun onShotResolved(outcome: ShotOutcome, starsEarned: Int, lastKick: KickParameters?) {
        val currentLevelNum = physicsWorld.level.levelNumber
        val prevUnlocked = saveManager.highestUnlockedLevel
        if (outcome.isGoal) {
            saveManager.recordGoal(currentLevelNum, starsEarned)
            soundManager.playGoalCheer()
        } else if (outcome == ShotOutcome.WIDE || outcome == ShotOutcome.OVER_BAR) {
            soundManager.playMiss()
        }
        val unlockedNext = saveManager.highestUnlockedLevel > prevUnlocked
        hudCallbacks.onShotResolved(outcome, starsEarned, lastKick, unlockedNext)
    }

    override fun dispose() {
        physicsWorld.dispose()
        modelBatch.dispose()
        shadowBatch.dispose()
        shapeRenderer.dispose()
        shadowLight.dispose()
        textures.dispose()
        defenderParts.dispose()
        goalieParts.dispose()
        trailBeadModel.dispose()
        ghostBeadModel.dispose()
        for (m in disposableModels) m.dispose()
    }
}
