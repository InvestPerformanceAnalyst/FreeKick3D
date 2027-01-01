package com.pixel.freekick3d.physics

import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Quaternion
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.physics.bullet.Bullet
import com.badlogic.gdx.physics.bullet.collision.Collision
import com.badlogic.gdx.physics.bullet.collision.ContactListener
import com.badlogic.gdx.physics.bullet.collision.btBroadphaseInterface
import com.badlogic.gdx.physics.bullet.collision.btCapsuleShape
import com.badlogic.gdx.physics.bullet.collision.btCollisionConfiguration
import com.badlogic.gdx.physics.bullet.collision.btCollisionDispatcher
import com.badlogic.gdx.physics.bullet.collision.btCollisionObject
import com.badlogic.gdx.physics.bullet.collision.btCollisionShape
import com.badlogic.gdx.physics.bullet.collision.btCylinderShape
import com.badlogic.gdx.physics.bullet.collision.btCylinderShapeX
import com.badlogic.gdx.physics.bullet.collision.btDbvtBroadphase
import com.badlogic.gdx.physics.bullet.collision.btDefaultCollisionConfiguration
import com.badlogic.gdx.physics.bullet.collision.btSphereShape
import com.badlogic.gdx.physics.bullet.collision.btStaticPlaneShape
import com.badlogic.gdx.physics.bullet.dynamics.btConstraintSolver
import com.badlogic.gdx.physics.bullet.dynamics.btDiscreteDynamicsWorld
import com.badlogic.gdx.physics.bullet.dynamics.btRigidBody
import com.badlogic.gdx.physics.bullet.dynamics.btSequentialImpulseConstraintSolver
import com.badlogic.gdx.physics.bullet.linearmath.btDefaultMotionState
import com.badlogic.gdx.utils.Disposable
import com.pixel.freekick3d.game.KickParameters
import com.pixel.freekick3d.game.LevelConfig
import com.pixel.freekick3d.game.SwipeAnalyzer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin

enum class ShotOutcome(val headline: String, val isGoal: Boolean) {
    NONE("", false),
    GOAL("GOAL!", true),
    TOP_CORNER_GOAL("TOP CORNER!", true),
    SAVED("SAVED!", false),
    WALL_BLOCKED("BLOCKED BY WALL!", false),
    POST_OUT("OFF THE WOODWORK!", false),
    WIDE("WIDE!", false),
    OVER_BAR("OVER THE BAR!", false),
}

enum class ShotPhase {
    READY,
    IN_FLIGHT,
    RESOLVED,
}

data class TrailPoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val speedNorm: Float,
)

data class WallPlayerState(
    val baseX: Float,
    val baseZ: Float,
    val facingYawDeg: Float,
    val jumpPhaseOffset: Float,
    var currentJumpY: Float = 0f,
    var body: btRigidBody? = null,
    var motionState: btDefaultMotionState? = null,
)

data class GoalieState(
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = -0.35f,
    var diveAngleDeg: Float = 0f, // + dives left (-X), - dives right (+X)
    var diveDir: Float = 0f,
    var armRaise: Float = 0f,
    var targetX: Float = 0f,
    var hasCommittedDive: Boolean = false,
    var diveProgress: Float = 0f,
    var patrolPhase: Float = 0f,
    var baseX: Float = 0f,
)

interface PhysicsEventListener {
    fun onPostHit()
    fun onWallHit()
    fun onGoalieSave()
    fun onNetImpact(impactX: Float, impactY: Float, impactZ: Float)
    fun onShotResolved(outcome: ShotOutcome, starsEarned: Int, lastKick: KickParameters?)
}

class BulletFreeKickWorld(
    private val eventListener: PhysicsEventListener,
) : Disposable {

    companion object {
        const val BALL_RADIUS = 0.11f
        const val BALL_MASS = 0.43f
        const val GOAL_HALF_WIDTH = 3.66f
        const val GOAL_HEIGHT = 2.44f
        const val GOAL_DEPTH = 2.25f
        const val POST_RADIUS = 0.06f
        const val WALL_PLAYER_HALF_HEIGHT = 0.87f
        const val GOALIE_HALF_HEIGHT = 0.94f

        private const val TAG_GROUND = 0
        private const val TAG_BALL = 1
        private const val TAG_POST = 2
        private const val TAG_WALL = 3
        private const val TAG_GOALIE = 4

        @Volatile
        private var bulletInitialized = false

        fun ensureBulletInit() {
            if (!bulletInitialized) {
                Bullet.init()
                bulletInitialized = true
            }
        }
    }

    private val collisionConfig: btCollisionConfiguration
    private val dispatcher: btCollisionDispatcher
    private val broadphase: btBroadphaseInterface
    private val solver: btConstraintSolver
    private val dynamicsWorld: btDiscreteDynamicsWorld
    private val contactListener: ContactListener

    private val staticShapes = mutableListOf<btCollisionShape>()
    private val staticBodies = mutableListOf<btRigidBody>()
    private val staticMotionStates = mutableListOf<btDefaultMotionState>()

    private val ballShape: btSphereShape
    private val ballMotionState: btDefaultMotionState
    private val ballBody: btRigidBody

    private val wallShape: btCapsuleShape
    private val goalieShape: btCapsuleShape
    private val goalieMotionState: btDefaultMotionState
    private val goalieBody: btRigidBody

    val wallPlayers = mutableListOf<WallPlayerState>()
    val goalie = GoalieState()

    val currentTrail = mutableListOf<TrailPoint>()
    var previousTrail: List<TrailPoint> = emptyList()
        private set

    var phase: ShotPhase = ShotPhase.READY
        private set
    var outcome: ShotOutcome = ShotOutcome.NONE
        private set
    var lastKick: KickParameters? = null
        private set
    var level: LevelConfig = com.pixel.freekick3d.game.LevelRepository.getLevel(1)
        private set
    var attemptsOnCurrentLevel: Int = 0
        private set

    var netRippleStrength: Float = 0f
        private set
    val netImpactPoint = Vector3(0f, 1.2f, -1.8f)

    private var flightTimeSec = 0f
    private var resolveHoldSec = 0f
    private var trailSampleAccum = 0f
    private var idleTimeSec = 0f
    private var hitPostThisShot = false
    private var hitWallThisShot = false
    private var hitGoalieThisShot = false
    private var netSwishedThisShot = false

    private val tmpTransform = Matrix4()
    private val tmpPos = Vector3()
    private val tmpVel = Vector3()
    private val tmpAngVel = Vector3()
    private val tmpForce = Vector3()
    private val tmpQuat = Quaternion()

    init {
        ensureBulletInit()

        collisionConfig = btDefaultCollisionConfiguration()
        dispatcher = btCollisionDispatcher(collisionConfig)
        broadphase = btDbvtBroadphase()
        solver = btSequentialImpulseConstraintSolver()
        dynamicsWorld = btDiscreteDynamicsWorld(dispatcher, broadphase, solver, collisionConfig)
        dynamicsWorld.gravity = Vector3(0f, -9.81f, 0f)

        // 1. Pitch ground plane
        val groundShape = btStaticPlaneShape(Vector3(0f, 1f, 0f), 0f)
        staticShapes.add(groundShape)
        addStaticBody(groundShape, Matrix4(), 0.54f, 0.75f, TAG_GROUND)

        // 2. Goal posts & crossbar (real cylindrical Bullet bodies)
        val postShape = btCylinderShape(Vector3(POST_RADIUS, GOAL_HEIGHT * 0.5f, POST_RADIUS))
        staticShapes.add(postShape)
        addStaticBody(
            postShape,
            Matrix4().setToTranslation(-GOAL_HALF_WIDTH, GOAL_HEIGHT * 0.5f, 0f),
            0.80f,
            0.35f,
            TAG_POST,
        )
        addStaticBody(
            postShape,
            Matrix4().setToTranslation(GOAL_HALF_WIDTH, GOAL_HEIGHT * 0.5f, 0f),
            0.80f,
            0.35f,
            TAG_POST,
        )

        val crossbarShape = btCylinderShapeX(Vector3(GOAL_HALF_WIDTH + POST_RADIUS, POST_RADIUS, POST_RADIUS))
        staticShapes.add(crossbarShape)
        addStaticBody(
            crossbarShape,
            Matrix4().setToTranslation(0f, GOAL_HEIGHT, 0f),
            0.80f,
            0.35f,
            TAG_POST,
        )

        // 3. Soccer ball rigid body
        ballShape = btSphereShape(BALL_RADIUS)
        val ballInertia = Vector3()
        ballShape.calculateLocalInertia(BALL_MASS, ballInertia)
        ballMotionState = btDefaultMotionState(Matrix4().setToTranslation(0f, BALL_RADIUS, 16f))
        val ballInfo = btRigidBody.btRigidBodyConstructionInfo(BALL_MASS, ballMotionState, ballShape, ballInertia)
        ballBody = btRigidBody(ballInfo)
        ballInfo.dispose()
        ballBody.restitution = 0.62f
        ballBody.friction = 0.58f
        ballBody.rollingFriction = 0.06f
        ballBody.setDamping(0.02f, 0.16f)
        ballBody.ccdMotionThreshold = 0.04f
        ballBody.ccdSweptSphereRadius = 0.09f
        ballBody.userValue = TAG_BALL
        ballBody.collisionFlags = ballBody.collisionFlags or btCollisionObject.CollisionFlags.CF_CUSTOM_MATERIAL_CALLBACK
        dynamicsWorld.addRigidBody(ballBody)

        // 4. Shared wall defender shape + Goalkeeper kinematic body
        wallShape = btCapsuleShape(0.24f, 1.26f)
        goalieShape = btCapsuleShape(0.32f, 1.24f)
        goalieMotionState = btDefaultMotionState(Matrix4().setToTranslation(0f, GOALIE_HALF_HEIGHT, -0.35f))
        val goalieInfo = btRigidBody.btRigidBodyConstructionInfo(0f, goalieMotionState, goalieShape, Vector3.Zero)
        goalieBody = btRigidBody(goalieInfo)
        goalieInfo.dispose()
        goalieBody.collisionFlags = goalieBody.collisionFlags or
            btCollisionObject.CollisionFlags.CF_KINEMATIC_OBJECT or
            btCollisionObject.CollisionFlags.CF_CUSTOM_MATERIAL_CALLBACK
        goalieBody.activationState = Collision.DISABLE_DEACTIVATION
        goalieBody.restitution = 0.55f
        goalieBody.userValue = TAG_GOALIE
        dynamicsWorld.addRigidBody(goalieBody)

        // 5. Bullet ContactListener for real collision events
        contactListener = object : ContactListener() {
            override fun onContactStarted(userValue0: Int, userValue1: Int) {
                val other = when {
                    userValue0 == TAG_BALL -> userValue1
                    userValue1 == TAG_BALL -> userValue0
                    else -> return
                }
                if (phase != ShotPhase.IN_FLIGHT) return
                when (other) {
                    TAG_POST -> {
                        if (!hitPostThisShot) {
                            hitPostThisShot = true
                            eventListener.onPostHit()
                        }
                    }
                    TAG_WALL -> {
                        if (!hitWallThisShot) {
                            hitWallThisShot = true
                            eventListener.onWallHit()
                        }
                    }
                    TAG_GOALIE -> {
                        if (!hitGoalieThisShot) {
                            hitGoalieThisShot = true
                            eventListener.onGoalieSave()
                        }
                    }
                }
            }
        }
    }

    private fun addStaticBody(
        shape: btCollisionShape,
        transform: Matrix4,
        restitution: Float,
        friction: Float,
        tag: Int,
    ) {
        val motionState = btDefaultMotionState(transform)
        val info = btRigidBody.btRigidBodyConstructionInfo(0f, motionState, shape, Vector3.Zero)
        val body = btRigidBody(info)
        info.dispose()
        body.restitution = restitution
        body.friction = friction
        body.userValue = tag
        dynamicsWorld.addRigidBody(body)
        staticMotionStates.add(motionState)
        staticBodies.add(body)
    }

    fun loadLevel(config: LevelConfig, preserveAttempts: Boolean = false) {
        val sameLevel = (config.levelNumber == level.levelNumber) && preserveAttempts
        if (sameLevel && currentTrail.size > 4) {
            previousTrail = currentTrail.toList()
        } else if (!sameLevel) {
            previousTrail = emptyList()
            attemptsOnCurrentLevel = 0
        }
        level = config
        rebuildWallForLevel(config)
        resetForNextAttempt()
    }

    fun retryCurrentLevel() {
        if (currentTrail.size > 4) {
            previousTrail = currentTrail.toList()
        }
        resetForNextAttempt()
    }

    private fun resetForNextAttempt() {
        phase = ShotPhase.READY
        outcome = ShotOutcome.NONE
        flightTimeSec = 0f
        resolveHoldSec = 0f
        trailSampleAccum = 0f
        hitPostThisShot = false
        hitWallThisShot = false
        hitGoalieThisShot = false
        netSwishedThisShot = false
        netRippleStrength = 0f
        currentTrail.clear()

        // Reset ball to free-kick spot
        tmpTransform.idt().setToTranslation(level.ballX, BALL_RADIUS, level.ballZ)
        ballBody.worldTransform = tmpTransform
        ballMotionState.setWorldTransform(tmpTransform)
        ballBody.linearVelocity = Vector3.Zero
        ballBody.angularVelocity = Vector3.Zero
        ballBody.clearForces()
        ballBody.activationState = Collision.DISABLE_DEACTIVATION

        // Reset wall players to standing position
        for (wp in wallPlayers) {
            wp.currentJumpY = 0f
            updateWallPlayerTransform(wp)
        }

        // Position goalkeeper slightly shaded toward the open side away from the wall
        val goalieBase = when {
            level.wallCount == 0 -> 0f
            level.ballX > 1.2f -> -0.65f
            level.ballX < -1.2f -> 0.65f
            else -> 0.45f
        }
        goalie.x = goalieBase
        goalie.baseX = goalieBase
        goalie.y = 0f
        goalie.z = -0.35f
        goalie.diveAngleDeg = 0f
        goalie.diveDir = 0f
        goalie.armRaise = 0f
        goalie.targetX = goalieBase
        goalie.hasCommittedDive = false
        goalie.diveProgress = 0f
        updateGoalieBodyTransform()
    }

    private fun rebuildWallForLevel(config: LevelConfig) {
        // Dispose old wall bodies
        for (wp in wallPlayers) {
            wp.body?.let {
                dynamicsWorld.removeRigidBody(it)
                it.dispose()
            }
            wp.motionState?.dispose()
        }
        wallPlayers.clear()

        if (config.wallCount <= 0) return

        // Place wall at authentic FIFA 9.15m from ball toward near post
        val nearPostX = when {
            config.ballX > 1.0f -> 2.1f
            config.ballX < -1.0f -> -2.1f
            else -> -1.1f
        }
        val dx = nearPostX - config.ballX
        val dz = 0f - config.ballZ
        val len = hypot(dx.toDouble(), dz.toDouble()).toFloat().coerceAtLeast(1f)
        val dirX = dx / len
        val dirZ = dz / len
        val perpX = -dirZ
        val perpZ = dirX

        val wallDist = 9.15f.coerceAtMost(len * 0.56f)
        val centerX = config.ballX + dirX * wallDist
        val centerZ = config.ballZ + dirZ * wallDist
        val spacing = 0.56f
        val facingYawDeg = Math.toDegrees(atan2((-dirX).toDouble(), (-dirZ).toDouble())).toFloat()

        for (i in 0 until config.wallCount) {
            val offset = (i - (config.wallCount - 1) * 0.5f) * spacing
            val px = centerX + perpX * offset
            val pz = centerZ + perpZ * offset

            val ms = btDefaultMotionState(Matrix4().setToTranslation(px, WALL_PLAYER_HALF_HEIGHT, pz))
            val info = btRigidBody.btRigidBodyConstructionInfo(0f, ms, wallShape, Vector3.Zero)
            val body = btRigidBody(info)
            info.dispose()
            body.collisionFlags = body.collisionFlags or
                btCollisionObject.CollisionFlags.CF_KINEMATIC_OBJECT or
                btCollisionObject.CollisionFlags.CF_CUSTOM_MATERIAL_CALLBACK
            body.activationState = Collision.DISABLE_DEACTIVATION
            body.restitution = 0.42f
            body.userValue = TAG_WALL
            dynamicsWorld.addRigidBody(body)

            wallPlayers.add(
                WallPlayerState(
                    baseX = px,
                    baseZ = pz,
                    facingYawDeg = facingYawDeg,
                    jumpPhaseOffset = (i % 3) * 0.025f,
                    currentJumpY = 0f,
                    body = body,
                    motionState = ms,
                )
            )
        }
    }

    fun launchBall(params: KickParameters) {
        if (phase != ShotPhase.READY) return
        lastKick = params
        attemptsOnCurrentLevel++
        phase = ShotPhase.IN_FLIGHT
        outcome = ShotOutcome.NONE
        flightTimeSec = 0f
        resolveHoldSec = 0f
        trailSampleAccum = 0f
        currentTrail.clear()

        ballBody.activationState = Collision.DISABLE_DEACTIVATION
        ballBody.linearVelocity = Vector3(params.velocityX, params.velocityY, params.velocityZ)
        ballBody.angularVelocity = Vector3(params.spinX, params.spinY, params.spinZ)

        currentTrail.add(TrailPoint(level.ballX, BALL_RADIUS, level.ballZ, params.powerNormalized))
    }

    fun step(deltaSec: Float) {
        val clampedDt = deltaSec.coerceIn(0f, 0.05f)
        idleTimeSec += clampedDt
        if (netRippleStrength > 0f) {
            netRippleStrength = (netRippleStrength - clampedDt * 1.4f).coerceAtLeast(0f)
        }

        when (phase) {
            ShotPhase.READY -> {
                updateGoaliePreKick(clampedDt)
            }
            ShotPhase.IN_FLIGHT, ShotPhase.RESOLVED -> {
                flightTimeSec += clampedDt
                updateWallJump(flightTimeSec)
                updateGoalieDuringFlight(clampedDt)

                // Substep Bullet physics at 120Hz with continuous Magnus + Drag force!
                val subStep = 1f / 120f
                var remaining = clampedDt
                while (remaining > 1e-5f) {
                    val dt = remaining.coerceAtMost(subStep)
                    applyAerodynamicsToBall()
                    dynamicsWorld.stepSimulation(dt, 1, subStep)
                    applyGoalNetDamping()
                    remaining -= dt
                }

                // Sample 3D flight trajectory for visible glowing track
                if (phase == ShotPhase.IN_FLIGHT) {
                    trailSampleAccum += clampedDt
                    if (trailSampleAccum >= 0.013f && currentTrail.size < 220) {
                        trailSampleAccum = 0f
                        getBallPosition(tmpPos)
                        val spd = ballBody.linearVelocity.len()
                        val spdNorm = ((spd - 10f) / 24f).coerceIn(0f, 1f)
                        currentTrail.add(TrailPoint(tmpPos.x, tmpPos.y, tmpPos.z, spdNorm))
                    }
                    evaluateShotOutcome()
                } else {
                    resolveHoldSec += clampedDt
                }
            }
        }
    }

    private fun applyAerodynamicsToBall() {
        getBallPosition(tmpPos)
        // Apply aerodynamic drag & Magnus spin while airborne
        if (tmpPos.y > BALL_RADIUS + 0.02f) {
            tmpVel.set(ballBody.linearVelocity)
            tmpAngVel.set(ballBody.angularVelocity)
            val force = SwipeAnalyzer.computeAerodynamicForce(
                vx = tmpVel.x, vy = tmpVel.y, vz = tmpVel.z,
                wx = tmpAngVel.x, wy = tmpAngVel.y, wz = tmpAngVel.z,
                windX = level.windX,
            )
            tmpForce.set(force[0], force[1], force[2])
            ballBody.applyCentralForce(tmpForce)
        }
    }

    private fun applyGoalNetDamping() {
        getBallPosition(tmpPos)
        if (tmpPos.z < -0.05f && abs(tmpPos.x) <= GOAL_HALF_WIDTH + 0.25f && tmpPos.y <= GOAL_HEIGHT + 0.25f) {
            val hitBack = tmpPos.z <= -GOAL_DEPTH + BALL_RADIUS
            val hitSide = abs(tmpPos.x) >= GOAL_HALF_WIDTH - BALL_RADIUS
            val hitTop = tmpPos.y >= GOAL_HEIGHT - BALL_RADIUS
            if (hitBack || hitSide || hitTop) {
                tmpVel.set(ballBody.linearVelocity)
                if (hitBack && tmpVel.z < 0f) {
                    tmpPos.z = -GOAL_DEPTH + BALL_RADIUS
                    tmpVel.z = -tmpVel.z * 0.14f
                    tmpVel.x *= 0.35f
                    tmpVel.y *= 0.35f
                }
                if (hitSide) {
                    val sign = if (tmpPos.x > 0f) 1f else -1f
                    tmpPos.x = sign * (GOAL_HALF_WIDTH - BALL_RADIUS)
                    tmpVel.x = -tmpVel.x * 0.18f
                    tmpVel.z *= 0.45f
                }
                if (hitTop && tmpVel.y > 0f) {
                    tmpPos.y = GOAL_HEIGHT - BALL_RADIUS
                    tmpVel.y = -tmpVel.y * 0.15f
                }
                ballBody.worldTransform.getRotation(tmpQuat)
                tmpTransform.set(tmpPos, tmpQuat)
                ballBody.worldTransform = tmpTransform
                ballBody.linearVelocity = tmpVel
                ballBody.angularVelocity = ballBody.angularVelocity.scl(0.55f)

                if (!netSwishedThisShot) {
                    netSwishedThisShot = true
                    netRippleStrength = 1.0f
                    netImpactPoint.set(tmpPos)
                    eventListener.onNetImpact(tmpPos.x, tmpPos.y, tmpPos.z)
                }
            }
        }
    }

    private fun updateWallJump(t: Float) {
        if (level.wallJumpHeight <= 0.01f) return
        val jumpDuration = 0.54f
        for (wp in wallPlayers) {
            val localT = t - (level.wallJumpDelaySec + wp.jumpPhaseOffset)
            wp.currentJumpY = if (localT in 0f..jumpDuration) {
                val u = localT / jumpDuration
                sin(u * Math.PI).toFloat() * level.wallJumpHeight
            } else {
                0f
            }
            updateWallPlayerTransform(wp)
        }
    }

    private fun updateWallPlayerTransform(wp: WallPlayerState) {
        val body = wp.body ?: return
        tmpTransform.idt()
            .setToTranslation(wp.baseX, WALL_PLAYER_HALF_HEIGHT + wp.currentJumpY, wp.baseZ)
            .rotate(Vector3.Y, wp.facingYawDeg)
        body.worldTransform = tmpTransform
        wp.motionState?.setWorldTransform(tmpTransform)
    }

    private fun updateGoaliePreKick(dt: Float) {
        if (level.goaliePatrolSpeed > 0.01f) {
            goalie.patrolPhase += dt * level.goaliePatrolSpeed
            val amp = (0.45f + (level.levelNumber / 30f) * 0.55f).coerceAtMost(1.05f)
            goalie.x = (goalie.baseX + sin(goalie.patrolPhase.toDouble()).toFloat() * amp)
                .coerceIn(-GOAL_HALF_WIDTH + 0.9f, GOAL_HALF_WIDTH - 0.9f)
        }
        goalie.diveAngleDeg = 0f
        goalie.armRaise = 0.15f + 0.05f * sin(idleTimeSec * 4.5f)
        updateGoalieBodyTransform()
    }

    private fun updateGoalieDuringFlight(dt: Float) {
        getBallPosition(tmpPos)
        tmpVel.set(ballBody.linearVelocity)

        if (flightTimeSec < level.goalieReactionSec) {
            updateGoaliePreKick(dt)
            return
        }

        // Predict where ball crosses goal line (z = -0.35) using current velocity (does NOT cheat on late spin!)
        if (tmpVel.z < -1.5f && tmpPos.z > -0.35f) {
            val timeToGoal = ((tmpPos.z - (-0.35f)) / (-tmpVel.z)).coerceIn(0.05f, 1.8f)
            val predictedX = (tmpPos.x + tmpVel.x * timeToGoal)
                .coerceIn(-GOAL_HALF_WIDTH + 0.35f, GOAL_HALF_WIDTH - 0.35f)
            goalie.targetX = predictedX

            // Commit to athletic dive when ball is close enough and offset from keeper
            val lateralGap = predictedX - goalie.x
            if (!goalie.hasCommittedDive && timeToGoal < 0.52f && abs(lateralGap) > 0.55f) {
                goalie.hasCommittedDive = true
                goalie.diveDir = if (lateralGap > 0f) 1f else -1f
            }
        }

        val maxStep = level.goalieSpeed * dt
        val diff = goalie.targetX - goalie.x
        val stepX = diff.coerceIn(-maxStep, maxStep)
        goalie.x = (goalie.x + stepX).coerceIn(-GOAL_HALF_WIDTH + 0.35f, GOAL_HALF_WIDTH - 0.35f)

        if (goalie.hasCommittedDive) {
            goalie.diveProgress = (goalie.diveProgress + dt * 3.4f).coerceAtMost(1f)
            val diveReachBonus = goalie.diveDir * level.goalieDiveReach * dt * 1.1f * (1f - goalie.diveProgress * 0.5f)
            goalie.x = (goalie.x + diveReachBonus).coerceIn(-GOAL_HALF_WIDTH + 0.30f, GOAL_HALF_WIDTH - 0.30f)
            // Lean body horizontally into the dive
            goalie.diveAngleDeg = -goalie.diveDir * 72f * goalie.diveProgress
            goalie.y = sin(goalie.diveProgress * Math.PI).toFloat() * 0.42f
            goalie.armRaise = 0.85f * goalie.diveProgress
        } else {
            goalie.armRaise = 0.4f
        }

        updateGoalieBodyTransform()
    }

    private fun updateGoalieBodyTransform() {
        val centerY = GOALIE_HALF_HEIGHT + goalie.y - abs(goalie.diveAngleDeg) / 72f * 0.36f
        tmpTransform.idt()
            .setToTranslation(goalie.x, centerY.coerceAtLeast(0.42f), goalie.z)
            .rotate(Vector3.Z, goalie.diveAngleDeg)
        goalieBody.worldTransform = tmpTransform
        goalieMotionState.setWorldTransform(tmpTransform)
    }

    private fun evaluateShotOutcome() {
        getBallPosition(tmpPos)
        tmpVel.set(ballBody.linearVelocity)

        // 1. Check GOAL: ball completely crossed goal line inside posts and under crossbar
        if (tmpPos.z < -BALL_RADIUS &&
            abs(tmpPos.x) < GOAL_HALF_WIDTH - POST_RADIUS &&
            tmpPos.y < GOAL_HEIGHT - POST_RADIUS &&
            tmpPos.y >= 0f
        ) {
            val isTopCorner = abs(tmpPos.x) >= 1.95f && tmpPos.y >= 1.32f
            val finalOutcome = if (isTopCorner) ShotOutcome.TOP_CORNER_GOAL else ShotOutcome.GOAL
            val stars = computeStars(tmpPos.x, tmpPos.y, isTopCorner)
            resolveShot(finalOutcome, stars)
            return
        }

        // 2. Check ball passed behind the goal line outside the goal frame
        if (tmpPos.z < -0.45f) {
            val finalOutcome = when {
                hitGoalieThisShot -> ShotOutcome.SAVED
                hitPostThisShot -> ShotOutcome.POST_OUT
                tmpPos.y >= GOAL_HEIGHT - 0.05f && abs(tmpPos.x) <= GOAL_HALF_WIDTH + 0.6f -> ShotOutcome.OVER_BAR
                else -> ShotOutcome.WIDE
            }
            resolveShot(finalOutcome, 0)
            return
        }

        // 3. Deflected backwards or stopped short
        val speed = tmpVel.len()
        if (hitGoalieThisShot && (tmpVel.z > 0.5f || flightTimeSec > 2.2f)) {
            resolveShot(ShotOutcome.SAVED, 0)
            return
        }
        if (hitWallThisShot && (tmpVel.z > 0.4f || flightTimeSec > 1.7f || speed < 2.5f)) {
            resolveShot(ShotOutcome.WALL_BLOCKED, 0)
            return
        }
        if (hitPostThisShot && (tmpVel.z > 0.5f || flightTimeSec > 2.0f)) {
            resolveShot(ShotOutcome.POST_OUT, 0)
            return
        }

        // 4. Out of stadium bounds or timed out
        if (abs(tmpPos.x) > 16f || tmpPos.y > 16f || flightTimeSec > 3.6f || (flightTimeSec > 1.0f && speed < 1.2f)) {
            val finalOutcome = when {
                hitGoalieThisShot -> ShotOutcome.SAVED
                hitWallThisShot -> ShotOutcome.WALL_BLOCKED
                hitPostThisShot -> ShotOutcome.POST_OUT
                else -> ShotOutcome.WIDE
            }
            resolveShot(finalOutcome, 0)
        }
    }

    private fun computeStars(goalX: Float, goalY: Float, isTopCorner: Boolean): Int {
        val kick = lastKick
        val highCurve = (kick != null && abs(kick.curlNormalized) > 0.45f)
        val fastShot = (kick != null && kick.speedKmh >= 92f)
        return when {
            isTopCorner || (attemptsOnCurrentLevel == 1 && (abs(goalX) > 1.6f || highCurve || fastShot)) -> 3
            abs(goalX) > 1.35f || goalY > 1.2f || attemptsOnCurrentLevel <= 2 -> 2
            else -> 1
        }
    }

    private fun resolveShot(finalOutcome: ShotOutcome, stars: Int) {
        if (phase == ShotPhase.RESOLVED) return
        phase = ShotPhase.RESOLVED
        outcome = finalOutcome
        resolveHoldSec = 0f
        eventListener.onShotResolved(finalOutcome, stars, lastKick)
    }

    fun getBallPosition(out: Vector3): Vector3 {
        ballBody.worldTransform.getTranslation(out)
        return out
    }

    fun getBallTransform(out: Matrix4): Matrix4 {
        out.set(ballBody.worldTransform)
        return out
    }

    fun getBallSpeedKmh(): Float = ballBody.linearVelocity.len() * 3.6f

    override fun dispose() {
        contactListener.dispose()
        for (wp in wallPlayers) {
            wp.body?.let {
                dynamicsWorld.removeRigidBody(it)
                it.dispose()
            }
            wp.motionState?.dispose()
        }
        wallPlayers.clear()

        dynamicsWorld.removeRigidBody(goalieBody)
        goalieBody.dispose()
        goalieMotionState.dispose()
        goalieShape.dispose()
        wallShape.dispose()

        dynamicsWorld.removeRigidBody(ballBody)
        ballBody.dispose()
        ballMotionState.dispose()
        ballShape.dispose()

        for (body in staticBodies) {
            dynamicsWorld.removeRigidBody(body)
            body.dispose()
        }
        for (ms in staticMotionStates) ms.dispose()
        for (shape in staticShapes) shape.dispose()

        dynamicsWorld.dispose()
        solver.dispose()
        broadphase.dispose()
        dispatcher.dispose()
        collisionConfig.dispose()
    }
}
