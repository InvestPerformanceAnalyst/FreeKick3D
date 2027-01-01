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
import com.pixel.freekick3d.game.FootPart
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.KickParameters
import com.pixel.freekick3d.game.LevelConfig
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.PrecisionKickCalculator
import com.pixel.freekick3d.game.PrecisionShotInput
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

enum class ControlMode {
    SWIPE,
    PRECISION,
}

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
    fun onPrecisionAimDragged(newAimDeg: Float)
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

    // Articulated human character parts (wall defenders, goalkeeper, and Precision Mode striker!)
    private lateinit var defenderParts: ArticulatedHumanModels
    private lateinit var goalieParts: ArticulatedHumanModels
    private lateinit var kickerParts: ArticulatedHumanModels
    private val defenderInstances = mutableListOf<ArticulatedHumanInstance>()
    private lateinit var goalieInstance: ArticulatedHumanInstance
    private lateinit var kickerInstance: ArticulatedHumanInstance

    // Precision Mode & 3D Striker kick simulation state
    @Volatile
    var controlMode: ControlMode = ControlMode.SWIPE
        private set

    @Volatile
    var precisionInput: PrecisionShotInput = PrecisionShotInput()
        private set

    private var kickerRunning = false
    private var kickerRunTimeSec = 0f
    private var kickerStrikeTriggered = false
    private var kickerFollowThroughSec = 0f
    private var activeKickSnapshot: PrecisionShotInput = PrecisionShotInput()
    private var pendingPrecisionKickParams: KickParameters? = null
    private var aimDragLastX = 0f
    private var isDraggingAim = false

    private val kickerContactTimeSec = 0.60f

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
    private var pendingLaunchPrecisionKick = false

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
                if (pointer != 0 || inputLockedByOverlay || isPlayingSlowMo || kickerRunning) return false
                if (physicsWorld.phase != ShotPhase.READY) return false

                if (controlMode == ControlMode.PRECISION) {
                    isDraggingAim = true
                    aimDragLastX = screenX.toFloat()
                    return true
                }

                swipeSamples.clear()
                swipeSamples.add(SwipeSample(screenX.toFloat(), screenY.toFloat(), System.currentTimeMillis()))
                isSwiping = true
                return true
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (pointer != 0 || inputLockedByOverlay) return false

                if (controlMode == ControlMode.PRECISION && isDraggingAim) {
                    val dx = screenX.toFloat() - aimDragLastX
                    aimDragLastX = screenX.toFloat()
                    val deltaDeg = (dx / screenDensity) * 0.12f
                    val nextAim = (precisionInput.aimDeg + deltaDeg).coerceIn(-22f, 22f)
                    precisionInput = precisionInput.copy(aimDeg = nextAim)
                    hudCallbacks.onPrecisionAimDragged(nextAim)
                    return true
                }

                if (!isSwiping) return false
                val now = System.currentTimeMillis()
                val last = swipeSamples.lastOrNull()
                if (last == null || hypot((screenX - last.xPx).toDouble(), (screenY - last.yPx).toDouble()) >= 3.5) {
                    swipeSamples.add(SwipeSample(screenX.toFloat(), screenY.toFloat(), now))
                }
                return true
            }

            override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer != 0) return false
                if (isDraggingAim) {
                    isDraggingAim = false
                    return true
                }
                if (!isSwiping) return false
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
                    executeBallLaunch(kick)
                }
                return true
            }
        }
    }

    private fun executeBallLaunch(kick: KickParameters) {
        physicsWorld.launchBall(kick)
        saveManager.recordAttempt()
        soundManager.playKick(kick.powerNormalized)
        if (abs(kick.curlNormalized) > 0.22f || kick.powerNormalized > 0.65f || kick.shotStyle == ShotStyle.ELEVATOR_KNUCKLE) {
            soundManager.playSpinWhoosh(
                maxOf(abs(kick.curlNormalized), kick.knuckleIntensity, kick.powerNormalized * 0.6f),
            )
        }
        spawnTurfKickBurst(physicsWorld.level.ballX, physicsWorld.level.ballZ, kick)
        hudCallbacks.onKickLaunched(kick, physicsWorld.attemptsOnCurrentLevel)
    }

    fun setControlMode(mode: ControlMode) {
        controlMode = mode
    }

    fun updatePrecisionInput(input: PrecisionShotInput) {
        precisionInput = input
    }

    fun requestPrecisionKick() {
        pendingLaunchPrecisionKick = true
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

    private fun resetKickerState() {
        kickerRunning = false
        kickerRunTimeSec = 0f
        kickerStrikeTriggered = false
        kickerFollowThroughSec = 0f
        pendingPrecisionKickParams = null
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
        resetKickerState()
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
        kickerParts = createHumanModels(
            mb = mb,
            jerseyColor = Color(0.86f, 0.12f, 0.18f, 1f),
            shortsColor = Color(0.96f, 0.96f, 0.98f, 1f),
            sockColor = Color(0.86f, 0.12f, 0.18f, 1f),
            gloveColor = Color(0.84f, 0.66f, 0.54f, 1f),
            longSleeves = false,
            cleatColor = Color(1.0f, 0.42f, 0.08f, 1f),
        )
        repeat(6) { defenderInstances.add(ArticulatedHumanInstance(defenderParts)) }
        goalieInstance = ArticulatedHumanInstance(goalieParts)
        kickerInstance = ArticulatedHumanInstance(kickerParts)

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
        cleatColor: Color = Color(0.10f, 0.10f, 0.12f, 1f),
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
        val cleatMat = Material(ColorAttribute.createDiffuse(cleatColor))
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
            resetKickerState()
            clearParticles()
            physicsWorld.retryCurrentLevel()
            snapCameraToReadyPose()
            hudCallbacks.onLevelLoaded(physicsWorld.level, physicsWorld.attemptsOnCurrentLevel)
        }
        if (pendingLaunchPrecisionKick) {
            pendingLaunchPrecisionKick = false
            if (physicsWorld.phase == ShotPhase.READY && !kickerRunning && !isPlayingSlowMo) {
                activeKickSnapshot = precisionInput
                pendingPrecisionKickParams = PrecisionKickCalculator.compute(
                    input = activeKickSnapshot,
                    ballX = physicsWorld.level.ballX,
                    ballZ = physicsWorld.level.ballZ,
                )
                kickerRunning = true
                kickerRunTimeSec = 0f
                kickerStrikeTriggered = false
                kickerFollowThroughSec = 0f
            }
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
            stepKickerAnimation(dt)
            physicsWorld.step(dt)
            physicsWorld.getBallTransform(ballTransform)
            ballInstance.transform.set(ballTransform)
            physicsWorld.getBallPosition(ballPos)

            // Emit golden spin sparks in flight when ball has strong curve or elevator knuckle!
            if (physicsWorld.phase == ShotPhase.IN_FLIGHT) {
                val kick = physicsWorld.lastKick
                val curlMag = abs(kick?.curlNormalized ?: 0f)
                val knuckMag = kick?.knuckleIntensity ?: 0f
                val sparkLevel = maxOf(curlMag, knuckMag)
                if (sparkLevel > 0.22f) {
                    spinSparkAccum += dt
                    if (spinSparkAccum >= 0.025f) {
                        spinSparkAccum = 0f
                        spawnSpinSpark(ballPos.x, ballPos.y, ballPos.z, sparkLevel)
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

        // Visible 3D Flight Track Ribbon + Ground Shadow Track + Aim Guide / Precision Preview
        render3DFlightTracksAndGuides()

        // Live 2D Swipe Ribbon with real-time curve color feedback!
        if (controlMode == ControlMode.SWIPE && isSwiping && swipeSamples.size >= 2) {
            renderLiveSwipeRibbon()
        }
    }

    private fun stepKickerAnimation(dt: Float) {
        if (!kickerRunning && !kickerStrikeTriggered) return
        if (kickerRunning) {
            kickerRunTimeSec += dt
            if (!kickerStrikeTriggered && kickerRunTimeSec >= kickerContactTimeSec) {
                kickerStrikeTriggered = true
                kickerRunning = false
                kickerFollowThroughSec = 0f
                val kick = pendingPrecisionKickParams
                pendingPrecisionKickParams = null
                if (kick != null) {
                    executeBallLaunch(kick)
                }
            }
        } else if (kickerStrikeTriggered) {
            kickerFollowThroughSec += dt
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
            slowMoTimeSec = slowMoTotalDurationSec
            applyInterpolatedReplayFrame(frames.last(), frames.last(), 0f)
            isPlayingSlowMo = false
            hudCallbacks.onSlowMoStateChanged(false)
            return
        }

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

        if (shouldShowKicker()) {
            val ft = lerp(f0.kickerFollowThroughSec, f1.kickerFollowThroughSec)
            poseKicker(activeKickSnapshot, runTimeSec = kickerContactTimeSec, followThroughSec = ft, isRunning = false, hasStruck = true)
        }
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

    private fun shouldShowKicker(): Boolean =
        controlMode == ControlMode.PRECISION || kickerRunning || kickerStrikeTriggered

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

        if (shouldShowKicker()) {
            val snap = if (kickerRunning || kickerStrikeTriggered) activeKickSnapshot else precisionInput
            poseKicker(
                input = snap,
                runTimeSec = kickerRunTimeSec,
                followThroughSec = kickerFollowThroughSec,
                isRunning = kickerRunning,
                hasStruck = kickerStrikeTriggered,
            )
        }
    }

    /**
     * Simulates the 3D free-kick taker's authentic stance, run-up, plant foot, power-scaled backswing,
     * boot-part strike twist (Inside/Laces/Outside/Chip), and follow-through!
     */
    private fun poseKicker(
        input: PrecisionShotInput,
        runTimeSec: Float,
        followThroughSec: Float,
        isRunning: Boolean,
        hasStruck: Boolean,
    ) {
        val bx = physicsWorld.level.ballX
        val bz = physicsWorld.level.ballZ
        val dist = hypot(bx.toDouble(), bz.toDouble()).toFloat().coerceAtLeast(1f)
        val baseForwardX = -bx / dist
        val baseForwardZ = -bz / dist
        val baseRightX = -baseForwardZ
        val baseRightZ = baseForwardX

        val aimRad = Math.toRadians(input.aimDeg.toDouble()).toFloat()
        val shotDirX = baseForwardX * cos(aimRad) + baseRightX * sin(aimRad)
        val shotDirZ = baseForwardZ * cos(aimRad) + baseRightZ * sin(aimRad)
        val shotRightX = -shotDirZ
        val shotRightZ = shotDirX

        val foot = input.footPart
        val approachRad = Math.toRadians(foot.approachAngleDeg.toDouble()).toFloat()
        // Vector pointing backward along the run-up approach path from the ball
        val backDirX = -(shotDirX * cos(approachRad) + shotRightX * sin(approachRad))
        val backDirZ = -(shotDirZ * cos(approachRad) + shotRightZ * sin(approachRad))

        // Plant spot sits ~0.34m left of ball (or slightly right for outside-foot) & ~0.30m behind ball
        val lateralPlant = if (foot == FootPart.OUTSIDE) -0.44f else -0.34f
        val plantX = bx + shotRightX * lateralPlant - shotDirX * 0.28f
        val plantZ = bz + shotRightZ * lateralPlant - shotDirZ * 0.28f

        val startX = plantX + backDirX * foot.runUpDistMeters
        val startZ = plantZ + backDirZ * foot.runUpDistMeters

        val runPhase01 = when {
            hasStruck -> 1f
            isRunning -> (runTimeSec / (kickerContactTimeSec * 0.78f)).coerceIn(0f, 1f)
            else -> 0f
        }
        // Smooth ease-in sprint toward the ball
        val easeRun = runPhase01 * runPhase01 * (3f - 2f * runPhase01)
        val curX = startX + (plantX - startX) * easeRun
        val curZ = startZ + (plantZ - startZ) * easeRun

        // Facing yaw: faces ball/goal along approach during run-up, then turns through shot direction on follow-through
        val approachYawDeg = Math.toDegrees(atan2((-backDirX).toDouble(), (-backDirZ).toDouble())).toFloat()
        val shotYawDeg = Math.toDegrees(atan2(shotDirX.toDouble(), shotDirZ.toDouble())).toFloat()
        val followFrac = (followThroughSec / 0.36f).coerceIn(0f, 1f)
        val torsoTwist = when {
            hasStruck -> {
                val swingTurn = if (foot == FootPart.OUTSIDE) -26f else 28f
                swingTurn * sin(followFrac * PI * 0.5).toFloat()
            }
            isRunning && runTimeSec > kickerContactTimeSec * 0.74f -> {
                val wind = ((runTimeSec - kickerContactTimeSec * 0.74f) / (kickerContactTimeSec * 0.26f)).coerceIn(0f, 1f)
                val openHip = if (foot == FootPart.OUTSIDE) 18f else -22f
                openHip * wind
            }
            else -> 0f
        }
        val curYawDeg = approachYawDeg + (shotYawDeg - approachYawDeg) * easeRun + torsoTwist

        // Compute kicking leg (Right) and plant leg (Left) angles & body lean!
        var leftHipDeg = 0f
        var leftKneeDeg = 0f
        var rightHipDeg = 0f
        var rightKneeDeg = 0f
        var rightFootTwistDeg = 0f
        var bodyLeanX = 0f
        var bodyLeanZ = 0f
        var bobY = 0f
        var leftArmSpread = -20f
        var rightArmSpread = 20f
        var leftArmSwingX = 0f
        var rightArmSwingX = 0f

        when {
            !isRunning && !hasStruck -> {
                // Iconic ready stance (Laces = wide Ronaldo stance; Inside/Outside = poised lean)
                val breath = sin(animTime * 3.0f)
                bodyLeanX = 4f + breath * 1.5f
                if (foot == FootPart.LACES) {
                    leftArmSpread = -32f
                    rightArmSpread = 32f
                    leftKneeDeg = 8f
                    rightKneeDeg = 8f
                } else {
                    leftArmSpread = -18f
                    rightArmSpread = 18f
                    leftKneeDeg = 12f
                    rightKneeDeg = 10f
                }
            }
            isRunning -> {
                val strideT = runTimeSec * 14.5f
                if (runTimeSec < kickerContactTimeSec * 0.74f) {
                    // Sprint run-up strides!
                    val sWave = sin(strideT)
                    leftHipDeg = sWave * 42f
                    rightHipDeg = -sWave * 42f
                    leftKneeDeg = (-sWave).coerceAtLeast(0f) * 52f
                    rightKneeDeg = sWave.coerceAtLeast(0f) * 52f
                    bodyLeanX = 14f
                    bobY = abs(sin(strideT)) * 0.08f
                    leftArmSwingX = -sWave * 36f
                    rightArmSwingX = sWave * 36f
                    leftArmSpread = -24f
                    rightArmSpread = 24f
                } else {
                    // Plant & explosive power-scaled backswing!
                    val swingU = ((runTimeSec - kickerContactTimeSec * 0.74f) / (kickerContactTimeSec * 0.26f)).coerceIn(0f, 1f)
                    val maxBackswing = 44f + input.power01 * 44f // 44° soft chip -> 88° thunderbolt!
                    // Cock back (0..0.62), then whip rapidly forward to meet ball at swingU = 1.0!
                    val kickLegAngle = if (swingU < 0.58f) {
                        val u = swingU / 0.58f
                        -maxBackswing * sin(u * PI * 0.5).toFloat()
                    } else {
                        val u = (swingU - 0.58f) / 0.42f
                        -maxBackswing * (1f - u * 1.18f)
                    }
                    rightHipDeg = kickLegAngle
                    rightKneeDeg = if (kickLegAngle < 0f) (-kickLegAngle) * 0.78f else 10f
                    rightFootTwistDeg = foot.footContactTwistDeg
                    leftHipDeg = 14f
                    leftKneeDeg = 22f
                    bodyLeanX = 12f
                    // Lean away from ball for Inside curl / Outside trivela!
                    bodyLeanZ = when (foot) {
                        FootPart.INSIDE -> 18f * swingU
                        FootPart.OUTSIDE -> -16f * swingU
                        FootPart.LACES -> 6f * swingU
                        FootPart.CHIP -> 4f * swingU
                    }
                    leftArmSpread = -68f * swingU - 18f
                    rightArmSpread = 28f
                    leftArmSwingX = 24f * swingU
                    rightArmSwingX = -32f * swingU
                }
            }
            hasStruck -> {
                // High dramatic follow-through, then settle into watch stance!
                val powerBoost = 0.65f + input.power01 * 0.55f
                val settle = ((followThroughSec - 0.35f) / 0.55f).coerceIn(0f, 1f)
                val peakSwing = sin(followFrac * PI * 0.5).toFloat() * (1f - settle * 0.85f)
                rightHipDeg = 76f * powerBoost * peakSwing
                rightKneeDeg = 14f + 22f * settle
                rightFootTwistDeg = foot.footContactTwistDeg * (1f - settle)
                leftHipDeg = -8f * peakSwing
                leftKneeDeg = 16f
                bodyLeanX = -10f * peakSwing
                bodyLeanZ = (if (foot == FootPart.OUTSIDE) -14f else 16f) * peakSwing
                leftArmSpread = -20f - 58f * peakSwing
                rightArmSpread = 20f + 42f * peakSwing
                leftArmSwingX = -26f * peakSwing
                rightArmSwingX = 36f * peakSwing
                bobY = 0.06f * sin(followFrac * PI).toFloat()
            }
        }

        val s = 1.02f
        tmpRootMatrix.idt()
            .setToTranslation(curX, bobY, curZ)
            .rotate(Vector3.Y, curYawDeg)
            .rotate(Vector3.X, bodyLeanX)
            .rotate(Vector3.Z, bodyLeanZ)

        val hipY = 0.85f * s
        val stanceSpread = if (foot == FootPart.LACES && !isRunning && !hasStruck) 0.19f else 0.13f

        // Left (Plant) Leg
        kickerInstance.leftThigh.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -leftHipDeg).translate(0f, -0.20f * s, 0f)
        )
        kickerInstance.leftShin.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -leftHipDeg).translate(0f, -0.39f * s, 0f)
                .rotate(Vector3.X, leftKneeDeg).translate(0f, -0.19f * s, 0f)
        )
        kickerInstance.leftCleat.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -leftHipDeg).translate(0f, -0.39f * s, 0f)
                .rotate(Vector3.X, leftKneeDeg).translate(0f, -0.39f * s, 0.05f)
        )

        // Right (Kicking) Leg — pivots powerfully & twists ankle for Inside/Laces/Outside/Chip!
        kickerInstance.rightThigh.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -rightHipDeg).translate(0f, -0.20f * s, 0f)
        )
        kickerInstance.rightShin.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -rightHipDeg).translate(0f, -0.39f * s, 0f)
                .rotate(Vector3.X, rightKneeDeg).translate(0f, -0.19f * s, 0f)
        )
        kickerInstance.rightCleat.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(stanceSpread, hipY, 0f)
                .rotate(Vector3.X, -rightHipDeg).translate(0f, -0.39f * s, 0f)
                .rotate(Vector3.X, rightKneeDeg).translate(0f, -0.39f * s, 0.05f)
                .rotate(Vector3.Y, rightFootTwistDeg)
        )

        // Shorts, Torso, Head
        kickerInstance.shorts.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 0.90f * s, 0f))
        kickerInstance.torso.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.28f * s, 0f))
        kickerInstance.head.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.67f * s, 0f))
        kickerInstance.hair.transform.set(tmpRootMatrix).mul(tmpLocalMatrix.idt().setToTranslation(0f, 1.74f * s, -0.01f))

        // Arms for athletic balance
        val shoulderY = 1.48f * s
        kickerInstance.leftUpperArm.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, leftArmSpread).rotate(Vector3.X, leftArmSwingX).translate(0f, -0.14f, 0f)
        )
        kickerInstance.leftForearm.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, leftArmSpread).rotate(Vector3.X, leftArmSwingX).translate(0f, -0.27f, 0f)
                .rotate(Vector3.X, -28f).translate(0f, -0.13f, 0.03f)
        )
        kickerInstance.leftHand.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(-0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, leftArmSpread).rotate(Vector3.X, leftArmSwingX).translate(0f, -0.27f, 0f)
                .rotate(Vector3.X, -28f).translate(0f, -0.27f, 0.04f)
        )

        kickerInstance.rightUpperArm.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, rightArmSpread).rotate(Vector3.X, rightArmSwingX).translate(0f, -0.14f, 0f)
        )
        kickerInstance.rightForearm.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, rightArmSpread).rotate(Vector3.X, rightArmSwingX).translate(0f, -0.27f, 0f)
                .rotate(Vector3.X, -28f).translate(0f, -0.13f, 0.03f)
        )
        kickerInstance.rightHand.transform.set(tmpRootMatrix).mul(
            tmpLocalMatrix.idt().setToTranslation(0.26f, shoulderY, 0f)
                .rotate(Vector3.Z, rightArmSpread).rotate(Vector3.X, rightArmSwingX).translate(0f, -0.27f, 0f)
                .rotate(Vector3.X, -28f).translate(0f, -0.27f, 0.04f)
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
        if (shouldShowKicker()) {
            for (part in kickerInstance.allParts) {
                if (env != null) batch.render(part, env) else batch.render(part)
            }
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

        if (physicsWorld.phase == ShotPhase.READY && !isPlayingSlowMo && !kickerRunning) {
            val bx = physicsWorld.level.ballX
            val bz = physicsWorld.level.ballZ
            if (controlMode == ControlMode.PRECISION) {
                // Live 7.5m 3D launch preview arc from PrecisionKickCalculator (shows exact aim, loft & curl direction!)
                val preview = PrecisionKickCalculator.compute(precisionInput, bx, bz)
                var px = bx
                var py = BulletFreeKickWorld.BALL_RADIUS
                var pz = bz
                var vx = preview.velocityX
                var vy = preview.velocityY
                var vz = preview.velocityZ
                val dtStep = 0.024f
                val steps = 15 // First ~7-9m of flight so you clearly see aim & loft while preserving challenge!

                for (s in 0 until steps) {
                    val aero = SwipeAnalyzer.computeAerodynamicForce(
                        vx, vy, vz, preview.spinX, preview.spinY, preview.spinZ,
                        windX = physicsWorld.level.windX,
                        knuckleIntensity = preview.knuckleIntensity,
                        flightTimeSec = s * dtStep,
                        flightProgress01 = (s * dtStep * 0.6f).coerceIn(0f, 0.5f),
                        knuckleSeed = preview.knuckleSeed,
                    )
                    val ax = aero[0] / BulletFreeKickWorld.BALL_MASS
                    val ay = -9.81f + aero[1] / BulletFreeKickWorld.BALL_MASS
                    val az = aero[2] / BulletFreeKickWorld.BALL_MASS
                    val nx = px + vx * dtStep
                    val ny = (py + vy * dtStep).coerceAtLeast(0.05f)
                    val nz = pz + vz * dtStep
                    vx += ax * dtStep
                    vy += ay * dtStep
                    vz += az * dtStep

                    val fade = 1f - (s.toFloat() / steps.toFloat()) * 0.72f
                    if (s % 2 == 0) {
                        when (preview.shotStyle) {
                            ShotStyle.ELEVATOR_KNUCKLE -> shapeRenderer.color = Color(0.90f, 0.34f, 1.0f, 0.90f * fade)
                            ShotStyle.CURVE_LEFT, ShotStyle.CURVE_RIGHT -> shapeRenderer.color = Color(1.0f, 0.78f, 0.16f, 0.90f * fade)
                            ShotStyle.STRAIGHT -> shapeRenderer.color = Color(0.22f, 0.96f, 0.88f, 0.90f * fade)
                        }
                        shapeRenderer.line(px, py, pz, nx, ny, nz)
                        shapeRenderer.line(px, py + 0.025f, pz, nx, ny + 0.025f, nz)
                        // Ground aim shadow
                        shapeRenderer.color = Color(1f, 1f, 1f, 0.30f * fade)
                        shapeRenderer.line(px, 0.035f, pz, nx, 0.035f, nz)
                    }
                    px = nx; py = ny; pz = nz
                }
            } else {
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
        if (controlMode == ControlMode.PRECISION) {
            // Pull back slightly higher & behind so the entire 3D striker, ball, preview arc & goal stay cleanly framed above the Precision panel!
            outPos.set(bx - fx * 6.9f, 2.55f, bz - fz * 6.9f)
            outLook.set(bx * 0.18f, 0.85f, 0f)
        } else {
            outPos.set(bx - fx * 5.2f, 2.05f, bz - fz * 5.2f)
            outLook.set(bx * 0.16f, 1.45f, 0f)
        }
    }

    private fun updateCamera(dt: Float) {
        when (physicsWorld.phase) {
            ShotPhase.READY -> {
                computeReadyCamera(targetCamPos, targetCamLookAt)
                if (kickerRunning) {
                    // Subtle dynamic zoom-in as the striker sprints up to strike!
                    val runU = (kickerRunTimeSec / kickerContactTimeSec).coerceIn(0f, 1f)
                    val bx = physicsWorld.level.ballX
                    val bz = physicsWorld.level.ballZ
                    val dist = hypot(bx.toDouble(), bz.toDouble()).toFloat().coerceAtLeast(1f)
                    val fx = -bx / dist
                    val fz = -bz / dist
                    targetCamPos.lerp(Vector3(bx - fx * 4.8f, 2.05f, bz - fz * 4.8f), runU * 0.65f)
                    targetCamLookAt.lerp(Vector3(bx * 0.25f, 1.25f, 0f), runU * 0.65f)
                } else {
                    targetCamPos.y += sin(animTime * 1.4f) * 0.03f
                }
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
        kickerParts.dispose()
        trailBeadModel.dispose()
        ghostBeadModel.dispose()
        turfParticleModel.dispose()
        goldParticleModel.dispose()
        for (m in disposableModels) m.dispose()
    }
}
