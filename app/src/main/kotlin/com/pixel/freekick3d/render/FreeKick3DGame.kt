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
import com.badlogic.gdx.math.Quaternion
import com.badlogic.gdx.math.Vector3
import com.pixel.freekick3d.audio.SoundEffectsManager
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.KickParameters
import com.pixel.freekick3d.game.LevelConfig
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.ShotStyle
import com.pixel.freekick3d.game.SwipeAnalyzer
import com.pixel.freekick3d.game.SwipeSample
import com.pixel.freekick3d.physics.BulletFreeKickWorld
import com.pixel.freekick3d.physics.GoalieReaction
import com.pixel.freekick3d.physics.PhysicsEventListener
import com.pixel.freekick3d.physics.ReplayFrame
import com.pixel.freekick3d.physics.ShotDetails
import com.pixel.freekick3d.physics.ShotOutcome
import com.pixel.freekick3d.physics.ShotPhase
import com.pixel.freekick3d.physics.TrailPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

interface GameHudCallbacks {
    fun onLevelLoaded(level: LevelConfig, attempts: Int)
    fun onKickLaunched(kick: KickParameters, attempts: Int)
    fun onShotResolved(
        outcome: ShotOutcome,
        starsEarned: Int,
        kick: KickParameters?,
        details: ShotDetails?,
        unlockedNext: Boolean,
    )
    fun onSlowMoStateChanged(isPlayingSlowMo: Boolean)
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

    // 3D particle pools (turf grass burst, spin golden sparks, post/goal celebration sparks)
    private data class Particle3D(
        var active: Boolean = false,
        var x: Float = 0f, var y: Float = 0f, var z: Float = 0f,
        var vx: Float = 0f, var vy: Float = 0f, var vz: Float = 0f,
        var age: Float = 0f, var lifetime: Float = 0.6f,
        var baseScale: Float = 1f,
        var isGold: Boolean = false,
    )
    private lateinit var turfParticleModel: Model
    private lateinit var goldParticleModel: Model
    private val particles = Array(56) { Particle3D() }
    private val turfParticlePool = mutableListOf<ModelInstance>()
    private val goldParticlePool = mutableListOf<ModelInstance>()
    private val rng = Random(777)
    private var spinSparkAccum = 0f

    // Articulated human character parts (knees, elbows, torso, head, gloves)
    private lateinit var defenderParts: ArticulatedHumanModels
    private lateinit var goalieParts: ArticulatedHumanModels
    private val defenderInstances = mutableListOf<ArticulatedHumanInstance>()
    private lateinit var goalieInstance: ArticulatedHumanInstance

    private val swipeSamples = mutableListOf<SwipeSample>()
    private var isSwiping = false
    private var animTime = 0f

    // Slow-motion goal replay state
    private var pendingSlowMoCountdown = -1f
    private var isPlayingSlowMo = false
    private var slowMoTimeSec = 0f
    private var slowMoTotalDurationSec = 0f
    private var slowMoTrailCount = 0
    private var slowMoNetRipple = 0f
    private var slowMoCamSide = 1f
    private val slowMoRate = 0.28f

    private val camPos = Vector3()
    private val camLookAt = Vector3()
    private val targetCamPos = Vector3()
    private val targetCamLookAt = Vector3()
    private val ballPos = Vector3()
    private val ballTransform = Matrix4()
    private val tmpRootMatrix = Matrix4()
    private val tmpLocalMatrix = Matrix4()
    private val tmpQuatA = Quaternion()
    private val tmpQuatB = Quaternion()

    @Volatile
    private var pendingLevelToLoad: Int? = null

    @Volatile
    private var pendingRetry = false

    @Volatile
    private var pendingStartSlowMoReplay = false

    @Volatile
    var inputLockedByOverlay: Boolean = false

    private data class ArticulatedHumanModels(
        val head: Model,
        val hair: Model,
        val torso: Model,
        val shorts: Model,
        val thigh: Model,
        val shinSock: Model,
        val cleat: Model,
        val upperArm: Model,
        val forearm: Model,
        val hand: Model,
    ) {
        fun dispose() {
            head.dispose(); hair.dispose(); torso.dispose(); shorts.dispose()
            thigh.dispose(); shinSock.dispose(); cleat.dispose()
            upperArm.dispose(); forearm.dispose(); hand.dispose()
        }
    }

    private class ArticulatedHumanInstance(parts: ArticulatedHumanModels) {
        val head = ModelInstance(parts.head)
        val hair = ModelInstance(parts.hair)
        val torso = ModelInstance(parts.torso)
        val shorts = ModelInstance(parts.shorts)
        val leftThigh = ModelInstance(parts.thigh)
        val rightThigh = ModelInstance(parts.thigh)
        val leftShin = ModelInstance(parts.shinSock)
        val rightShin = ModelInstance(parts.shinSock)
        val leftCleat = ModelInstance(parts.cleat)
        val rightCleat = ModelInstance(parts.cleat)
        val leftUpperArm = ModelInstance(parts.upperArm)
        val rightUpperArm = ModelInstance(parts.upperArm)
        val leftForearm = ModelInstance(parts.forearm)
        val rightForearm = ModelInstance(parts.forearm)
        val leftHand = ModelInstance(parts.hand)
        val rightHand = ModelInstance(parts.hand)

        val allParts = listOf(
            head, hair, torso, shorts,
            leftThigh, rightThigh, leftShin, rightShin, leftCleat, rightCleat,
            leftUpperArm, rightUpperArm, leftForearm, rightForearm, leftHand, rightHand,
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

        shadowLight = DirectionalShadowLight(2048, 2048, 44f, 44f, 1f, 95f)
        shadowLight.set(0.95f, 0.93f, 0.88f, -0.35f, -0.82f, -0.45f)

        environment = Environment().apply {
            set(ColorAttribute(ColorAttribute.AmbientLight, 0.43f, 0.46f, 0.52f, 1f))
            set(ColorAttribute(ColorAttribute.Fog, 0.16f, 0.24f, 0.36f, 1f))
            add(shadowLight)
            add(DirectionalLight().set(0.32f, 0.38f, 0.52f, 0.45f, -0.5f, 0.7f))
            shadowMap = shadowLight
        }

        build3DScene()

        val startLevel = LevelRepository.getLevel(saveManager.currentLevel)
        loadLevelInternal(startLevel)

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer != 0 || inputLockedByOverlay || isPlayingSlowMo) return false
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
                if (last == null || hypot((screenX - last.xPx).toDouble(), (screenY - last.yPx).toDouble()) >= 3.5) {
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
                    if (abs(kick.curlNormalized) > 0.25f || kick.powerNormalized > 0.65f) {
                        soundManager.playSpinWhoosh(abs(kick.curlNormalized).coerceAtLeast(kick.powerNormalized * 0.6f))
                    }
                    spawnTurfKickBurst(physicsWorld.level.ballX, physicsWorld.level.ballZ, kick)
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

    fun requestReplaySlowMo() {
        pendingStartSlowMoReplay = true
    }

    private fun stopSlowMo() {
        pendingSlowMoCountdown = -1f
        if (isPlayingSlowMo) {
            isPlayingSlowMo = false
            hudCallbacks.onSlowMoStateChanged(false)
        }
    }

    private fun startSlowMoReplay() {
        val frames = physicsWorld.replayFrames
        if (frames.size < 4) return
        pendingSlowMoCountdown = -1f
        isPlayingSlowMo = true
        slowMoTimeSec = 0f
        slowMoTotalDurationSec = frames.last().timeSec.coerceAtLeast(0.5f)
        slowMoTrailCount = 1
        slowMoNetRipple = 0f
        // Place broadcast replay camera on the outside of the curve for maximum banana-kick drama!
        val curl = physicsWorld.lastKick?.curlNormalized ?: 0f
        slowMoCamSide = when {
            curl > 0.1f -> 1f
            curl < -0.1f -> -1f
            physicsWorld.level.ballX >= 0f -> 1f
            else -> -1f
        }
        hudCallbacks.onSlowMoStateChanged(true)
    }

    private fun loadLevelInternal(config: LevelConfig) {
        stopSlowMo()
        clearParticles()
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

        // 2. Stadium Pitch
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
            pitchMat, posNormTex,
        )
        disposableModels.add(pitchModel)
        staticSceneInstances.add(ModelInstance(pitchModel))

        // 3. Soccer Ball
        val ballMat = Material(
            TextureAttribute.createDiffuse(textures.ballTexture),
            ColorAttribute.createSpecular(0.55f, 0.55f, 0.55f, 1f),
            FloatAttribute.createShininess(32f),
        )
        val d = BulletFreeKickWorld.BALL_RADIUS * 2f
        val ballModel = mb.createSphere(d, d, d, 26, 26, ballMat, posNormTex)
        disposableModels.add(ballModel)
        ballInstance = ModelInstance(ballModel)

        // 4. Goal Frame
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
        staticSceneInstances.add(ModelInstance(backSupportModel).apply {
            transform.setToTranslation(-gw, gh, -gd * 0.5f).rotate(Vector3.X, 90f)
        })
        staticSceneInstances.add(ModelInstance(backSupportModel).apply {
            transform.setToTranslation(gw, gh, -gd * 0.5f).rotate(Vector3.X, 90f)
        })
        staticSceneInstances.add(ModelInstance(postModel).apply { transform.setToTranslation(-gw, gh * 0.5f, -gd) })
        staticSceneInstances.add(ModelInstance(postModel).apply { transform.setToTranslation(gw, gh * 0.5f, -gd) })
        staticSceneInstances.add(ModelInstance(backBarModel).apply {
            transform.setToTranslation(0f, gh, -gd).rotate(Vector3.Z, 90f)
        })
        staticSceneInstances.add(ModelInstance(backBarModel).apply {
            transform.setToTranslation(0f, 0.03f, -gd).rotate(Vector3.Z, 90f)
        })

        // 5. Semi-transparent 3D Goal Net
        val netMat = Material(
            TextureAttribute.createDiffuse(textures.netTexture),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.85f),
            IntAttribute.createCullFace(GL20.GL_NONE),
        )
        val backNet = mb.createRect(-gw, 0f, -gd, gw, 0f, -gd, gw, gh, -gd, -gw, gh, -gd, 0f, 0f, 1f, netMat, posNormTex)
        val leftNet = mb.createRect(-gw, 0f, 0f, -gw, 0f, -gd, -gw, gh, -gd, -gw, gh, 0f, 1f, 0f, 0f, netMat, posNormTex)
        val rightNet = mb.createRect(gw, 0f, -gd, gw, 0f, 0f, gw, gh, 0f, gw, gh, -gd, -1f, 0f, 0f, netMat, posNormTex)
        val topNet = mb.createRect(-gw, gh, -gd, gw, gh, -gd, gw, gh, 0f, -gw, gh, 0f, 0f, -1f, 0f, netMat, posNormTex)
        disposableModels.addAll(listOf(backNet, leftNet, rightNet, topNet))
        netInstances.addAll(listOf(ModelInstance(backNet), ModelInstance(leftNet), ModelInstance(rightNet), ModelInstance(topNet)))

        // 6. Stadium Perimeter LED Boards
        val adMat = Material(TextureAttribute.createDiffuse(textures.adBoardTexture))
        val adBack = mb.createBox(64f, 1.15f, 0.3f, adMat, posNormTex)
        val adSide = mb.createBox(0.3f, 1.15f, 52f, adMat, posNormTex)
        disposableModels.addAll(listOf(adBack, adSide))
        staticSceneInstances.add(ModelInstance(adBack).apply { transform.setToTranslation(0f, 0.58f, -6.5f) })
        staticSceneInstances.add(ModelInstance(adSide).apply { transform.setToTranslation(-32f, 0.58f, 16f) })
        staticSceneInstances.add(ModelInstance(adSide).apply { transform.setToTranslation(32f, 0.58f, 16f) })

        // 7. Tiered Stadium Grandstands + Roof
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
        staticSceneInstances.add(ModelInstance(roofBack).apply { transform.setToTranslation(0f, 15.2f, -14.2f) })
        staticSceneInstances.add(ModelInstance(standSide).apply {
            transform.setToTranslation(-39f, 5.8f, 15f).rotate(Vector3.Z, -22f)
        })
        staticSceneInstances.add(ModelInstance(roofSide).apply { transform.setToTranslation(-37.5f, 14.5f, 15f) })
        staticSceneInstances.add(ModelInstance(standSide).apply {
            transform.setToTranslation(39f, 5.8f, 15f).rotate(Vector3.Z, 22f)
        })
        staticSceneInstances.add(ModelInstance(roofSide).apply { transform.setToTranslation(37.5f, 14.5f, 15f) })

        // 8. Four Stadium Floodlight Towers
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

        // 9. Articulated 3D Players with Knees & Elbows
        defenderParts = createHumanModels(
            mb = mb,
            jerseyColor = Color(0.11f, 0.34f, 0.84f, 1f),
            shortsColor = Color(0.08f, 0.12f, 0.24f, 1f),
            sockColor = Color(0.11f, 0.34f, 0.84f, 1f),
            gloveColor = Color(0.84f, 0.66f, 0.54f, 1f),
            longSleeves = false,
        )
        goalieParts = createHumanModels(
            mb = mb,
            jerseyColor = Color(0.88f, 0.95f, 0.14f, 1f),
            shortsColor = Color(0.12f, 0.14f, 0.16f, 1f),
            sockColor = Color(0.88f, 0.95f, 0.14f, 1f),
            gloveColor = Color(0.98f, 0.98f, 0.98f, 1f),
            longSleeves = true,
        )
        repeat(6) { defenderInstances.add(ArticulatedHumanInstance(defenderParts)) }
        goalieInstance = ArticulatedHumanInstance(goalieParts)

        // 10. Glowing 3D Flight Trail Tracer Beads
        val beadMat = Material(
            ColorAttribute.createDiffuse(0.18f, 0.95f, 1.0f, 1f),
            ColorAttribute.createEmissive(0.14f, 0.85f, 0.98f, 1f),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.88f),
        )
        trailBeadModel = mb.createSphere(0.11f, 0.11f, 0.11f, 8, 8, beadMat, posNorm)
        repeat(72) { trailBeadPool.add(ModelInstance(trailBeadModel)) }

        val ghostMat = Material(
            ColorAttribute.createDiffuse(1f, 1f, 1f, 0.35f),
            ColorAttribute.createEmissive(0.6f, 0.7f, 0.8f, 0.35f),
            BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.35f),
        )
        ghostBeadModel = mb.createSphere(0.08f, 0.08f, 0.08f, 6, 6, ghostMat, posNorm)
        repeat(48) { ghostBeadPool.add(ModelInstance(ghostBeadModel)) }

        // 11. 3D Particles (Turf Grass/Chalk + Golden Spin/Goal Sparks)
        val turfMat = Material(ColorAttribute.createDiffuse(0.32f, 0.76f, 0.28f, 1f))
        val goldMat = Material(
            ColorAttribute.createDiffuse(1.0f, 0.86f, 0.22f, 1f),
            ColorAttribute.createEmissive(1.0f, 0.74f, 0.14f, 1f),
        )
        turfParticleModel = mb.createBox(0.055f, 0.035f, 0.055f, turfMat, posNorm)
        goldParticleModel = mb.createSphere(0.07f, 0.07f, 0.07f, 6, 6, goldMat, posNorm)
        repeat(particles.size) {
            turfParticlePool.add(ModelInstance(turfParticleModel))
            goldParticlePool.add(ModelInstance(goldParticleModel))
        }
    }

    private fun createHumanModels(
        mb: ModelBuilder,
        jerseyColor: Color,
        shortsColor: Color,
        sockColor: Color,
        gloveColor: Color,
        longSleeves: Boolean,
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
        val forearmMat = if (longSleeves) jerseyMat else skinMat

        return ArticulatedHumanModels(
            head = mb.createSphere(0.22f, 0.25f, 0.22f, 12, 12, skinMat, attrs),
            hair = mb.createSphere(0.23f, 0.14f, 0.23f, 10, 8, hairMat, attrs),
            torso = mb.createBox(0.42f, 0.54f, 0.23f, jerseyMat, attrs),
            shorts = mb.createBox(0.38f, 0.24f, 0.22f, shortsMat, attrs),
            thigh = mb.createCylinder(0.125f, 0.40f, 0.125f, 8, skinMat, attrs),
            shinSock = mb.createCylinder(0.105f, 0.39f, 0.105f, 8, sockMat, attrs),
            cleat = mb.createBox(0.12f, 0.09f, 0.26f, cleatMat, attrs),
            upperArm = mb.createCylinder(0.10f, 0.28f, 0.10f, 8, jerseyMat, attrs),
            forearm = mb.createCylinder(0.085f, 0.27f, 0.085f, 8, forearmMat, attrs),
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
            stopSlowMo()
            clearParticles()
            physicsWorld.retryCurrentLevel()
            snapCameraToReadyPose()
            hudCallbacks.onLevelLoaded(physicsWorld.level, physicsWorld.attemptsOnCurrentLevel)
        }
        if (pendingStartSlowMoReplay) {
            pendingStartSlowMoReplay = false
            startSlowMoReplay()
        }

        // Countdown from goal celebration into automatic slow-mo recap
        if (pendingSlowMoCountdown > 0f) {
            pendingSlowMoCountdown -= dt
            if (pendingSlowMoCountdown <= 0f) {
                startSlowMoReplay()
            }
        }

        if (isPlayingSlowMo) {
            stepSlowMoReplay(dt)
        } else {
            physicsWorld.step(dt)
            physicsWorld.getBallTransform(ballTransform)
            ballInstance.transform.set(ballTransform)
            physicsWorld.getBallPosition(ballPos)

            // Emit golden spin sparks in flight when ball has strong curve!
            if (physicsWorld.phase == ShotPhase.IN_FLIGHT) {
                val curlMag = abs(physicsWorld.lastKick?.curlNormalized ?: 0f)
                if (curlMag > 0.22f) {
                    spinSparkAccum += dt
                    if (spinSparkAccum >= 0.025f) {
                        spinSparkAccum = 0f
                        spawnSpinSpark(ballPos.x, ballPos.y, ballPos.z, curlMag)
                    }
                }
            }
            updateLivePlayerPoses()
            updateCamera(dt)
            updateNetRippleVisual(physicsWorld.netRippleStrength)
        }

        updateParticles(if (isPlayingSlowMo) dt * slowMoRate else dt)

        // Shadow map pass
        shadowLight.begin(Vector3(0f, 1f, physicsWorld.level.ballZ * 0.45f), camera.direction)
        shadowBatch.begin(shadowLight.camera)
        shadowBatch.render(ballInstance)
        renderAllPlayers(shadowBatch, null)
        for (i in 1..3) shadowBatch.render(staticSceneInstances[i])
        shadowBatch.end()
        shadowLight.end()

        // Main 3D scene pass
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
        renderParticles3D(modelBatch)
        for (net in netInstances) {
            modelBatch.render(net, environment)
        }
        modelBatch.end()

        // Visible 3D Flight Track Ribbon + Ground Shadow Track + Pre-kick Aim Chevron
        render3DFlightTracksAndGuides()

        // Live 2D Swipe Ribbon with real-time curve color feedback!
        if (isSwiping && swipeSamples.size >= 2) {
            renderLiveSwipeRibbon()
        }
    }

    private fun stepSlowMoReplay(dt: Float) {
        val frames = physicsWorld.replayFrames
        if (frames.size < 2) {
            stopSlowMo()
            return
        }

        slowMoTimeSec += dt * slowMoRate
        if (slowMoTimeSec >= slowMoTotalDurationSec) {
            // Smoothly hold final frame briefly, then exit slow-mo mode while keeping result & Replay button visible
            slowMoTimeSec = slowMoTotalDurationSec
            applyInterpolatedReplayFrame(frames.last(), frames.last(), 0f)
            isPlayingSlowMo = false
            hudCallbacks.onSlowMoStateChanged(false)
            return
        }

        // Locate surrounding recorded keyframes
        var idx = 0
        while (idx < frames.size - 2 && frames[idx + 1].timeSec < slowMoTimeSec) {
            idx++
        }
        val f0 = frames[idx]
        val f1 = frames[(idx + 1).coerceAtMost(frames.lastIndex)]
        val span = (f1.timeSec - f0.timeSec).coerceAtLeast(0.0001f)
        val alpha = ((slowMoTimeSec - f0.timeSec) / span).coerceIn(0f, 1f)

        applyInterpolatedReplayFrame(f0, f1, alpha)
        updateSlowMoBroadcastCamera(dt, (slowMoTimeSec / slowMoTotalDurationSec).coerceIn(0f, 1f))
    }

    private fun applyInterpolatedReplayFrame(f0: ReplayFrame, f1: ReplayFrame, a: Float) {
        fun lerp(v0: Float, v1: Float) = v0 + (v1 - v0) * a

        val bx = lerp(f0.ballX, f1.ballX)
        val by = lerp(f0.ballY, f1.ballY)
        val bz = lerp(f0.ballZ, f1.ballZ)
        ballPos.set(bx, by, bz)

        tmpQuatA.set(f0.ballQx, f0.ballQy, f0.ballQz, f0.ballQw)
        tmpQuatB.set(f1.ballQx, f1.ballQy, f1.ballQz, f1.ballQw)
        tmpQuatA.slerp(tmpQuatB, a)
        ballInstance.transform.set(ballPos, tmpQuatA)

        slowMoTrailCount = (lerp(f0.trailCount.toFloat(), f1.trailCount.toFloat()).toInt())
            .coerceIn(1, physicsWorld.currentTrail.size.coerceAtLeast(1))
        slowMoNetRipple = lerp(f0.netRipple, f1.netRipple)
        updateNetRippleVisual(slowMoNetRipple)

        // Pose wall defenders from replay keyframes
        val wc = physicsWorld.wallPlayers.size.coerceAtMost(defenderInstances.size)
            .coerceAtMost(f0.wallJumpY.size).coerceAtMost(f1.wallJumpY.size)
        for (i in 0 until wc) {
            val wp = physicsWorld.wallPlayers[i]
            val jy = lerp(f0.wallJumpY[i], f1.wallJumpY[i])
            val crouch = lerp(f0.wallCrouch[i], f1.wallCrouch[i])
            val recoil = lerp(f0.wallRecoil[i], f1.wallRecoil[i])
            val turn = lerp(f0.wallTurnDeg[i], f1.wallTurnDeg[i])
            poseDefender(defenderInstances[i], wp.baseX, wp.baseZ, wp.facingYawDeg + turn, wp.heightScale, jy, crouch, recoil)
        }

        // Pose goalkeeper from replay keyframes
        poseGoalie(
            human = goalieInstance,
            gx = lerp(f0.goalieX, f1.goalieX),
            gy = lerp(f0.goalieY, f1.goalieY),
            gz = physicsWorld.goalie.z,
            diveAngleDeg = lerp(f0.goalieDiveAngleDeg, f1.goalieDiveAngleDeg),
            armRaise = lerp(f0.goalieArmRaise, f1.goalieArmRaise),
            kneeBend = lerp(f0.goalieKneeBend, f1.goalieKneeBend),
            stridePhase = lerp(f0.goalieStridePhase, f1.goalieStridePhase),
            reaction = f1.goalieReaction,
        )
    }

    private fun updateSlowMoBroadcastCamera(dt: Float, progress01: Float) {
        // Dramatic sweeping TV slow-motion camera: starts side-behind the wall, sweeps low near goal post!
        val startPos = Vector3(
            physicsWorld.level.ballX + slowMoCamSide * 6.8f,
            2.3f,
            physicsWorld.level.ballZ * 0.78f,
        )
        val endPos = Vector3(
            slowMoCamSide * 5.6f,
            1.65f,
            4.6f,
        )
        targetCamPos.set(startPos).lerp(endPos, progress01)
        targetCamLookAt.set(
            ballPos.x * 0.78f,
            (ballPos.y * 0.65f + 0.75f).coerceIn(0.6f, 3.2f),
            ballPos.z * 0.78f,
        )
        val smooth = (dt * 6.5f).coerceIn(0.05f, 0.35f)
        camPos.lerp(targetCamPos, smooth)
        camLookAt.lerp(targetCamLookAt, smooth * 1.4f)
        camera.position.set(camPos)
        camera.lookAt(camLookAt)
        camera.up.set(Vector3.Y)
        camera.update()
    }

    private fun updateNetRippleVisual(strength: Float) {
        if (strength > 0.01f) {
            val wobble = sin(animTime * 26f) * 0.14f * strength
            netInstances[0].transform.idt().setToTranslation(0f, 0f, wobble)
            netInstances[3].transform.idt().setToTranslation(0f, wobble * 0.45f, 0f)
        } else {
            netInstances[0].transform.idt()
            netInstances[3].transform.idt()
        }
    }

    private fun updateLivePlayerPoses() {
        val count = physicsWorld.wallPlayers.size.coerceAtMost(defenderInstances.size)
        for (i in 0 until count) {
            val wp = physicsWorld.wallPlayers[i]
            poseDefender(
                human = defenderInstances[i],
                x = wp.baseX,
                z = wp.baseZ,
                yawDeg = wp.facingYawDeg + wp.turnToWatchDeg,
                heightScale = wp.heightScale,
                jumpY = wp.currentJumpY,
                crouch = wp.crouchFactor,
                recoil = wp.recoilFactor,
            )
        }

        val g = physicsWorld.goalie
        poseGoalie(
            human = goalieInstance,
            gx = g.x,
            gy = g.y,
            gz = g.z,
            diveAngleDeg = g.diveAngleDeg,
            armRaise = g.armRaise,
            kneeBend = g.kneeBend,
            stridePhase = g.stridePhase,
            reaction = g.reaction,
        )
    }

    private fun poseDefender(
        human: ArticulatedHumanInstance,
        x: Float,
        z: Float,
        yawDeg: Float,
        heightScale: Float,
        jumpY: Float,
        crouch: Float,
        recoil: Float,
    ) {
        val s = heightScale
        val crouchDrop = crouch * 0.14f
        val recoilLean = -recoil * 26f // Lean backward when struck by ball!
        val rootY = (jumpY - crouchDrop).coerceAtLeast(-0.08f)

        tmpRootMatrix.idt()
            .setToTranslation(x, rootY, z)
            .rotate(Vector3.Y, yawDeg)
            .rotate(Vector3.X, recoilLean)

        val kneeFlexDeg = crouch * 34f
        val shinFlexDeg = -kneeFlexDeg * 1.15f

        // Legs with genuine knee bend!
        for (side in listOf(-1f, 1f)) {
            val lx = side * 0.12f
            val thigh = if (side < 0f) human.leftThigh else human.rightThigh
            val shin = if (side < 0f) human.leftShin else human.rightShin
            val cleat = if (side < 0f) human.leftCleat else human.rightCleat

            val hipY = 0.84f * s
            thigh.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.X, kneeFlexDeg).translate(0f, -0.20f * s, 0f)
            )
            shin.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.X, kneeFlexDeg).translate(0f, -0.39f * s, 0f)
                    .rotate(Vector3.X, shinFlexDeg).translate(0f, -0.19f * s, 0f)
            )
            cleat.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.X, kneeFlexDeg).translate(0f, -0.39f * s, 0f)
                    .rotate(Vector3.X, shinFlexDeg).translate(0f, -0.39f * s, 0.05f)
            )
        }

        // Shorts, Torso, Head
        human.shorts.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 0.90f * s, 0f))
        human.torso.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.28f * s, 0f))
        human.head.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.67f * s, 0f))
        human.hair.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.74f * s, -0.01f))

        // Protective free-kick wall arms (elbows bent across front of torso, flare slightly on recoil/jump)
        val shoulderY = 1.48f * s
        val jumpFlare = if (jumpY > 0.05f) 14f else 0f
        val recoilFlare = recoil * 35f
        for (side in listOf(-1f, 1f)) {
            val upper = if (side < 0f) human.leftUpperArm else human.rightUpperArm
            val fore = if (side < 0f) human.leftForearm else human.rightForearm
            val hand = if (side < 0f) human.leftHand else human.rightHand

            val sx = side * 0.26f
            val upperSpread = side * (12f + jumpFlare + recoilFlare)
            val elbowInward = -side * (42f - recoilFlare * 0.6f)

            upper.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, upperSpread).rotate(Vector3.X, -18f).translate(0f, -0.14f, 0f)
            )
            fore.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, upperSpread).rotate(Vector3.X, -18f).translate(0f, -0.27f, 0f)
                    .rotate(Vector3.Z, elbowInward).rotate(Vector3.X, -28f).translate(0f, -0.13f, 0.04f)
            )
            hand.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, upperSpread).rotate(Vector3.X, -18f).translate(0f, -0.27f, 0f)
                    .rotate(Vector3.Z, elbowInward).rotate(Vector3.X, -28f).translate(0f, -0.27f, 0.06f)
            )
        }
    }

    private fun poseGoalie(
        human: ArticulatedHumanInstance,
        gx: Float,
        gy: Float,
        gz: Float,
        diveAngleDeg: Float,
        armRaise: Float,
        kneeBend: Float,
        stridePhase: Float,
        reaction: GoalieReaction,
    ) {
        val s = 1.07f
        val diveFrac = (abs(diveAngleDeg) / 78f).coerceIn(0f, 1f)
        val diveLift = (gy - diveFrac * 0.34f - kneeBend * 0.14f * (1f - diveFrac)).coerceAtLeast(0.05f)
        val defeatSlump = if (reaction == GoalieReaction.DEFEATED_GOAL && diveFrac < 0.25f) 18f else 0f

        tmpRootMatrix.idt()
            .setToTranslation(gx, diveLift, gz)
            .rotate(Vector3.Z, diveAngleDeg)
            .rotate(Vector3.X, defeatSlump)

        // Athletic legs: stride cycle when sprinting, dynamic bent trailing knee when diving!
        for (side in listOf(-1f, 1f)) {
            val lx = side * 0.14f
            val thigh = if (side < 0f) human.leftThigh else human.rightThigh
            val shin = if (side < 0f) human.leftShin else human.rightShin
            val cleat = if (side < 0f) human.leftCleat else human.rightCleat

            val strideSwing = if (diveFrac < 0.15f) sin(stridePhase + (if (side > 0) PI.toFloat() else 0f)) * 22f else 0f
            val isTrailingLeg = (diveAngleDeg > 5f && side < 0f) || (diveAngleDeg < -5f && side > 0f)
            val kneeFlex = if (diveFrac > 0.2f) {
                if (isTrailingLeg) 42f * diveFrac else 10f * diveFrac
            } else {
                kneeBend * 46f + strideSwing
            }
            val shinFlex = -abs(kneeFlex) * 0.95f
            val hipY = 0.86f * s

            thigh.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.Z, side * (8f * (1f - diveFrac)))
                    .rotate(Vector3.X, kneeFlex).translate(0f, -0.20f * s, 0f)
            )
            shin.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.Z, side * (8f * (1f - diveFrac)))
                    .rotate(Vector3.X, kneeFlex).translate(0f, -0.39f * s, 0f)
                    .rotate(Vector3.X, shinFlex).translate(0f, -0.19f * s, 0f)
            )
            cleat.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(lx, hipY, 0f)
                    .rotate(Vector3.Z, side * (8f * (1f - diveFrac)))
                    .rotate(Vector3.X, kneeFlex).translate(0f, -0.39f * s, 0f)
                    .rotate(Vector3.X, shinFlex).translate(0f, -0.39f * s, 0.05f)
            )
        }

        // Shorts, Torso, Head
        human.shorts.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 0.90f * s, 0f))
        human.torso.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.29f * s, 0f))
        human.head.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.69f * s, 0f))
        human.hair.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.76f * s, -0.01f))

        // Outstretched gloved diving arms OR ready crouching hands OR save fist-pump!
        val shoulderY = 1.50f * s
        val celebrateBoost = if (reaction == GoalieReaction.CELEBRATE_SAVE) 40f else 0f
        for (side in listOf(-1f, 1f)) {
            val upper = if (side < 0f) human.leftUpperArm else human.rightUpperArm
            val fore = if (side < 0f) human.leftForearm else human.rightForearm
            val hand = if (side < 0f) human.leftHand else human.rightHand

            val sx = side * 0.27f
            // Full overhead reach during dive (~162 deg), ready stance (~38 deg + elbows bent forward)
            val armSpread = side * (36f + armRaise * 128f + celebrateBoost).coerceAtMost(168f)
            val elbowForward = if (diveFrac > 0.25f) -10f else -42f

            upper.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, armSpread).rotate(Vector3.X, elbowForward * 0.4f).translate(0f, -0.14f, 0f)
            )
            fore.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, armSpread).rotate(Vector3.X, elbowForward * 0.4f).translate(0f, -0.27f, 0f)
                    .rotate(Vector3.X, elbowForward).translate(0f, -0.13f, 0.03f)
            )
            hand.transform.set(tmpRootMatrix).mul(
                tmpLocalMatrix.idt().setToTranslation(sx, shoulderY, 0.03f)
                    .rotate(Vector3.Z, armSpread).rotate(Vector3.X, elbowForward * 0.4f).translate(0f, -0.27f, 0f)
                    .rotate(Vector3.X, elbowForward).translate(0f, -0.28f, 0.04f)
            )
        }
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

    // === 3D Particle System ===
    private fun clearParticles() {
        for (p in particles) p.active = false
    }

    private fun spawnParticle(
        x: Float, y: Float, z: Float,
        vx: Float, vy: Float, vz: Float,
        lifetime: Float, scale: Float, isGold: Boolean,
    ) {
        val slot = particles.firstOrNull { !it.active } ?: return
        slot.active = true
        slot.x = x; slot.y = y; slot.z = z
        slot.vx = vx; slot.vy = vy; slot.vz = vz
        slot.age = 0f; slot.lifetime = lifetime
        slot.baseScale = scale; slot.isGold = isGold
    }

    private fun spawnTurfKickBurst(bx: Float, bz: Float, kick: KickParameters) {
        val power = 0.6f + kick.powerNormalized * 0.9f
        repeat(16) {
            val angle = rng.nextFloat() * 2f * PI.toFloat()
            val spd = (0.8f + rng.nextFloat() * 2.4f) * power
            spawnParticle(
                x = bx + (rng.nextFloat() - 0.5f) * 0.16f,
                y = 0.05f,
                z = bz + (rng.nextFloat() - 0.5f) * 0.16f,
                vx = cos(angle) * spd + kick.velocityX * 0.05f,
                vy = (1.6f + rng.nextFloat() * 2.6f) * power,
                vz = sin(angle) * spd + kick.velocityZ * 0.05f,
                lifetime = 0.45f + rng.nextFloat() * 0.35f,
                scale = 0.8f + rng.nextFloat() * 0.7f,
                isGold = false,
            )
        }
    }

    private fun spawnSpinSpark(bx: Float, by: Float, bz: Float, curlMag: Float) {
        val angle = animTime * 18f
        spawnParticle(
            x = bx + cos(angle) * 0.14f,
            y = by + sin(angle) * 0.14f,
            z = bz,
            vx = (rng.nextFloat() - 0.5f) * 0.9f,
            vy = 0.4f + rng.nextFloat() * 0.7f,
            vz = (rng.nextFloat() - 0.5f) * 0.9f,
            lifetime = 0.28f + curlMag * 0.18f,
            scale = 0.75f + curlMag * 0.5f,
            isGold = true,
        )
    }

    private fun spawnImpactBurst(x: Float, y: Float, z: Float, count: Int, isGold: Boolean) {
        repeat(count) {
            val theta = rng.nextFloat() * 2f * PI.toFloat()
            val up = 1.2f + rng.nextFloat() * 3.8f
            val horiz = 1.0f + rng.nextFloat() * 3.2f
            spawnParticle(
                x = x, y = y, z = z,
                vx = cos(theta) * horiz,
                vy = up,
                vz = sin(theta) * horiz,
                lifetime = 0.45f + rng.nextFloat() * 0.45f,
                scale = 0.85f + rng.nextFloat() * 0.8f,
                isGold = isGold,
            )
        }
    }

    private fun updateParticles(dt: Float) {
        for (p in particles) {
            if (!p.active) continue
            p.age += dt
            if (p.age >= p.lifetime) {
                p.active = false
                continue
            }
            p.vy -= 9.81f * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
            if (p.y < 0.02f) {
                p.y = 0.02f
                p.vy = -p.vy * 0.25f
                p.vx *= 0.6f
                p.vz *= 0.6f
            }
        }
    }

    private fun renderParticles3D(batch: ModelBatch) {
        for (i in particles.indices) {
            val p = particles[i]
            if (!p.active) continue
            val lifeFrac = (1f - p.age / p.lifetime).coerceIn(0.05f, 1f)
            val s = p.baseScale * lifeFrac
            val inst = if (p.isGold) goldParticlePool[i] else turfParticlePool[i]
            inst.transform.idt().setToTranslation(p.x, p.y, p.z).rotate(Vector3.Y, p.age * 240f).scale(s, s, s)
            batch.render(inst)
        }
    }

    private fun renderTrailBeads3D(batch: ModelBatch) {
        if (!isPlayingSlowMo) {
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
        }

        val fullTrail = physicsWorld.currentTrail
        val visibleLimit = if (isPlayingSlowMo) slowMoTrailCount.coerceAtMost(fullTrail.size) else fullTrail.size
        if (visibleLimit > 1) {
            val step = (visibleLimit / trailBeadPool.size).coerceAtLeast(2)
            var poolIdx = 0
            var idx = 0
            while (idx < visibleLimit && poolIdx < trailBeadPool.size) {
                val pt = fullTrail[idx]
                val scale = 0.72f + 0.50f * (idx.toFloat() / visibleLimit.toFloat())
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

        if (!isPlayingSlowMo) {
            drawTrailLines(physicsWorld.previousTrail, physicsWorld.previousTrail.size, isGhost = true)
        }
        val activeCount = if (isPlayingSlowMo) {
            slowMoTrailCount.coerceAtMost(physicsWorld.currentTrail.size)
        } else {
            physicsWorld.currentTrail.size
        }
        drawTrailLines(physicsWorld.currentTrail, activeCount, isGhost = false)

        if (physicsWorld.phase == ShotPhase.READY && !isPlayingSlowMo) {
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

    private fun drawTrailLines(trail: List<TrailPoint>, limit: Int, isGhost: Boolean) {
        if (limit < 2) return
        for (i in 1 until limit) {
            val a = trail[i - 1]
            val b = trail[i]
            val frac = i.toFloat() / limit.toFloat()
            if (isGhost) {
                shapeRenderer.color = Color(1f, 1f, 1f, 0.28f * frac)
                shapeRenderer.line(a.x, a.y, a.z, b.x, b.y, b.z)
            } else {
                if (b.isKnuckle) {
                    // Electric violet -> crimson-gold trail for Cristiano Elevator Knuckleball!
                    val r = 0.78f + 0.22f * frac
                    val g = 0.22f + 0.35f * (1f - frac)
                    val bl = 1.0f - 0.55f * frac
                    shapeRenderer.color = Color(r, g, bl, 0.96f)
                } else {
                    // Curved shots glow bright gold-orange; straight drives glow crisp electric cyan!
                    val curlGlow = b.curlIntensity.coerceIn(0f, 1f)
                    val r = (0.12f + 0.88f * frac).coerceAtLeast(curlGlow * 0.95f)
                    val g = 0.94f - 0.22f * frac * (0.4f + 0.6f * curlGlow)
                    val bl = (1.0f - 0.82f * frac) * (1f - 0.55f * curlGlow)
                    shapeRenderer.color = Color(r, g, bl, 0.94f)
                }
                shapeRenderer.line(a.x, a.y, a.z, b.x, b.y, b.z)
                shapeRenderer.line(a.x, a.y + 0.032f, a.z, b.x, b.y + 0.032f, b.z)
                shapeRenderer.line(a.x, a.y - 0.032f, a.z, b.x, b.y - 0.032f, b.z)

                // Ground projection shadow line on grass
                shapeRenderer.color = Color(1f, 1f, 1f, 0.30f)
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

        val previewKick = SwipeAnalyzer.analyze(
            samples = swipeSamples,
            screenWidthPx = w,
            screenHeightPx = h,
            density = screenDensity,
            ballX = physicsWorld.level.ballX,
            ballZ = physicsWorld.level.ballZ,
        )
        val curlStrength = abs(previewKick?.curlNormalized ?: 0f)
        val isKnucklePreview = previewKick?.shotStyle == ShotStyle.ELEVATOR_KNUCKLE

        val count = swipeSamples.size
        for (i in 1 until count) {
            val a = swipeSamples[i - 1]
            val b = swipeSamples[i]
            val t = i.toFloat() / count.toFloat()
            val radius = (3.5f + 7.0f * t) * screenDensity
            if (isKnucklePreview) {
                shapeRenderer.color = Color(0.86f, 0.28f + 0.25f * (1f - t), 1.0f - 0.35f * t, 0.40f + 0.56f * t)
            } else {
                val r = (0.15f + 0.85f * t).coerceAtLeast(curlStrength)
                val g = 0.95f - 0.30f * t * curlStrength
                val bl = (1.0f - 0.70f * t) * (1f - 0.65f * curlStrength)
                shapeRenderer.color = Color(r, g, bl, 0.35f + 0.58f * t)
            }
            shapeRenderer.rectLine(a.xPx, h - a.yPx, b.xPx, h - b.yPx, radius)
        }
        val tip = swipeSamples.last()
        shapeRenderer.color = when {
            isKnucklePreview -> Color(0.92f, 0.32f, 1.0f, 0.98f)
            curlStrength > 0.22f -> Color(1f, 0.72f, 0.12f, 0.98f)
            else -> Color(0.25f, 0.96f, 1f, 0.95f)
        }
        shapeRenderer.circle(tip.xPx, h - tip.yPx, 10.5f * screenDensity)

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
        outPos.set(bx - fx * 5.2f, 2.05f, bz - fz * 5.2f)
        outLook.set(bx * 0.16f, 1.45f, 0f)
    }

    private fun updateCamera(dt: Float) {
        when (physicsWorld.phase) {
            ShotPhase.READY -> {
                computeReadyCamera(targetCamPos, targetCamLookAt)
                targetCamPos.y += sin(animTime * 1.4f) * 0.03f
            }
            ShotPhase.IN_FLIGHT, ShotPhase.RESOLVED -> {
                computeReadyCamera(targetCamPos, targetCamLookAt)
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

    // === PhysicsEventListener ===
    override fun onPostHit(impactX: Float, impactY: Float, impactZ: Float) {
        soundManager.playPostClang()
        spawnImpactBurst(impactX, impactY, impactZ, count = 14, isGold = true)
    }

    override fun onWallHit(defenderIndex: Int, impactX: Float, impactY: Float, impactZ: Float) {
        soundManager.playWallHit()
        spawnImpactBurst(impactX, impactY, impactZ, count = 10, isGold = false)
    }

    override fun onGoalieSave(impactX: Float, impactY: Float, impactZ: Float) {
        soundManager.playSave()
        spawnImpactBurst(impactX, impactY, impactZ, count = 12, isGold = true)
    }

    override fun onNetImpact(impactX: Float, impactY: Float, impactZ: Float) {
        soundManager.playNetSwish()
        spawnImpactBurst(impactX, impactY, impactZ, count = 18, isGold = true)
    }

    override fun onShotResolved(
        outcome: ShotOutcome,
        starsEarned: Int,
        lastKick: KickParameters?,
        details: ShotDetails?,
    ) {
        val currentLevelNum = physicsWorld.level.levelNumber
        val prevUnlocked = saveManager.highestUnlockedLevel
        if (outcome.isGoal) {
            saveManager.recordGoal(currentLevelNum, starsEarned)
            soundManager.playGoalCheer()
            // Wait 0.60s so ball hits net & crowd roars, then auto-launch 0.28x slow-motion 3D replay!
            pendingSlowMoCountdown = 0.60f
        } else if (outcome == ShotOutcome.WIDE || outcome == ShotOutcome.OVER_BAR) {
            soundManager.playMiss()
        }
        val unlockedNext = saveManager.highestUnlockedLevel > prevUnlocked
        hudCallbacks.onShotResolved(outcome, starsEarned, lastKick, details, unlockedNext)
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
        turfParticleModel.dispose()
        goldParticleModel.dispose()
        for (m in disposableModels) m.dispose()
    }
}
