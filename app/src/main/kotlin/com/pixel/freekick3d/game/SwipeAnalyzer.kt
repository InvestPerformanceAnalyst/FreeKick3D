package com.pixel.freekick3d.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class SwipeSample(
    val xPx: Float,
    val yPx: Float,
    val timeMs: Long,
)

data class KickParameters(
    val velocityX: Float,
    val velocityY: Float,
    val velocityZ: Float,
    val spinX: Float, // Topspin (<0 dips down) / backspin (>0 lifts) in rad/s
    val spinY: Float, // Sidespin (>0 bends left -X, <0 bends right +X) in rad/s
    val spinZ: Float, // Slight rifle spin
    val speedMetersPerSec: Float,
    val speedKmh: Float,
    val spinRpm: Float,
    val curlNormalized: Float, // -1 (strong right) .. +1 (strong left)
    val powerNormalized: Float, // 0..1
)

object SwipeAnalyzer {
    private const val MIN_UPWARD_DP = 42f
    private const val MIN_SWIPE_SPEED_DP_PER_SEC = 350f
    private const val MAX_SWIPE_SPEED_DP_PER_SEC = 2600f

    /**
     * Converts a player's screen swipe gesture into physical 3D ball launch velocity (m/s)
     * and angular spin velocity (rad/s) aligned to the ball-to-goal direction.
     *
     * Coordinate system (FIFA meters, Y-up):
     * - Goal mouth is at Z = 0, X in [-3.66, +3.66], Y in [0, 2.44]
     * - Ball starts at (ballX, 0.11, ballZ) with ballZ > 0
     * - Forward toward goal is roughly -Z
     * - Right-hand rule Magnus force: F ~ omega x v
     *   -> omegaY > 0 curves ball LEFT (-X)
     *   -> omegaY < 0 curves ball RIGHT (+X)
     *   -> omegaX < 0 creates TOPSPIN (dips downward -Y)
     */
    fun analyze(
        samples: List<SwipeSample>,
        screenWidthPx: Float,
        screenHeightPx: Float,
        density: Float,
        ballX: Float,
        ballZ: Float,
    ): KickParameters? {
        if (samples.size < 2 || density <= 0f || screenHeightPx <= 0f) return null

        val first = samples.first()
        val last = samples.last()

        // Screen Y increases downward, so upward swipe has positive upPx
        val dxPx = last.xPx - first.xPx
        val upPx = first.yPx - last.yPx
        val upDp = upPx / density
        if (upDp < MIN_UPWARD_DP) return null

        // Total arc path length in dp
        var pathPx = 0f
        for (i in 1 until samples.size) {
            pathPx += hypot(
                (samples[i].xPx - samples[i - 1].xPx).toDouble(),
                (samples[i].yPx - samples[i - 1].yPx).toDouble(),
            ).toFloat()
        }
        val pathDp = pathPx / density
        val chordPx = hypot(dxPx.toDouble(), upPx.toDouble()).toFloat().coerceAtLeast(1f)

        val dtSec = ((last.timeMs - first.timeMs) / 1000f).coerceIn(0.055f, 0.70f)
        val swipeSpeedDp = pathDp / dtSec
        val powerNorm = ((swipeSpeedDp - MIN_SWIPE_SPEED_DP_PER_SEC) /
            (MAX_SWIPE_SPEED_DP_PER_SEC - MIN_SWIPE_SPEED_DP_PER_SEC)).coerceIn(0f, 1f)

        // Scale launch speed naturally with both swipe speed and distance so 15m..31m shots feel crisp
        val distanceMeters = hypot(ballX.toDouble(), ballZ.toDouble()).toFloat().coerceIn(12f, 35f)
        val distFactor = ((distanceMeters - 15f) / 16f).coerceIn(0f, 1f)
        val minSpeed = 17.5f + distFactor * 4.5f
        val maxSpeed = 29.0f + distFactor * 5.8f
        val launchSpeed = minSpeed + powerNorm * (maxSpeed - minSpeed)

        // Compute horizontal aim angle relative to the ball-to-goal center vector
        // Forward direction from ball to goal center (0, 0) in XZ plane
        val forwardX = -ballX / distanceMeters
        val forwardZ = -ballZ / distanceMeters
        // Right vector in XZ plane (perpendicular to forward, facing goal): ( -forwardZ, forwardX )
        val rightX = -forwardZ
        val rightZ = forwardX

        // Horizontal aim ratio from swipe direction + subtle screen offset
        val horizontalRatio = (dxPx / upPx.coerceAtLeast(1f)).coerceIn(-0.95f, 0.95f)
        val aimYawOffset = atan(horizontalRatio * 0.56f)

        // Curvature analysis: measure signed perpendicular deviation of intermediate points from chord
        // Chord vector in screen-up coordinates: C = (dxPx, upPx)
        // Perpendicular to the RIGHT of C is R = (upPx, -dxPx) / chordPx
        // If finger bows to the right (')' arc) before hooking left, signedDev > 0 -> curves LEFT (omegaY > 0)
        // If finger bows to the left ('(' arc) before hooking right, signedDev < 0 -> curves RIGHT (omegaY < 0)
        var peakSignedDev = 0f
        var weightedSumDev = 0f
        var weightTotal = 0f
        val rx = upPx / chordPx
        val ry = -dxPx / chordPx

        for (i in 1 until samples.size - 1) {
            val px = samples[i].xPx - first.xPx
            val py = first.yPx - samples[i].yPx // upward-positive
            val t = (i.toFloat() / (samples.size - 1).toFloat())
            val weight = sin(t * PI).toFloat().coerceAtLeast(0.05f)
            val signedDev = px * rx + py * ry
            weightedSumDev += signedDev * weight
            weightTotal += weight
            if (abs(signedDev) > abs(peakSignedDev)) {
                peakSignedDev = signedDev
            }
        }
        val avgDev = if (weightTotal > 0f) weightedSumDev / weightTotal else 0f
        val blendedDev = 0.6f * peakSignedDev + 0.4f * avgDev
        val rawCurve = (blendedDev / chordPx).coerceIn(-0.42f, 0.42f)
        // Small deadzone so straight swipes fly cleanly straight
        val curlNorm = when {
            abs(rawCurve) < 0.035f -> 0f
            rawCurve > 0f -> ((rawCurve - 0.035f) / 0.30f).coerceIn(0f, 1f)
            else -> ((rawCurve + 0.035f) / 0.30f).coerceIn(-1f, 0f)
        }

        // Launch elevation (pitch) based on upward swipe reach & distance
        val swipeHeightFrac = (upPx / (screenHeightPx * 0.55f)).coerceIn(0.18f, 1.0f)
        val basePitchDeg = 12.2f + distFactor * 4.4f
        val loftDeltaDeg = (swipeHeightFrac - 0.45f) * 14.5f + (1f - powerNorm) * 2.5f
        val pitchDeg = (basePitchDeg + loftDeltaDeg).coerceIn(9.5f, 27.5f)
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        // Slight start-aim compensation when curving heavily so a natural curved swipe bends nicely
        val effectiveYaw = aimYawOffset - curlNorm * 0.055f

        val cosPitch = cos(pitchRad)
        val sinPitch = sin(pitchRad)
        val cosYaw = cos(effectiveYaw)
        val sinYaw = sin(effectiveYaw)

        // Direction in world XZ rotated by effectiveYaw around Y from (forwardX, forwardZ)
        val horizDirX = forwardX * cosYaw + rightX * sinYaw
        val horizDirZ = forwardZ * cosYaw + rightZ * sinYaw

        val vx = horizDirX * cosPitch * launchSpeed
        val vy = sinPitch * launchSpeed
        val vz = horizDirZ * cosPitch * launchSpeed

        // Spin angular velocities (rad/s)
        // Sidespin up to 62 rad/s (~590 RPM) for dramatic realistic free-kick bend!
        val spinY = curlNorm * (40f + powerNorm * 24f)

        // Topspin increases with swipe speed so fast drives dip over the wall and under the bar
        // Topspin axis is perpendicular to horizontal flight direction (right axis)
        val topspinMag = -(10f + powerNorm * 22f + abs(curlNorm) * 8f)
        // Transform local topspin (around right vector) into world angular velocity X/Z
        val spinX = rightX * topspinMag
        val spinZ = rightZ * topspinMag

        val totalOmega = sqrt(spinX * spinX + spinY * spinY + spinZ * spinZ)
        val spinRpm = (totalOmega * 60f / (2f * PI.toFloat()))

        return KickParameters(
            velocityX = vx,
            velocityY = vy,
            velocityZ = vz,
            spinX = spinX,
            spinY = spinY,
            spinZ = spinZ,
            speedMetersPerSec = launchSpeed,
            speedKmh = launchSpeed * 3.6f,
            spinRpm = spinRpm,
            curlNormalized = curlNorm,
            powerNormalized = powerNorm,
        )
    }

    /**
     * Computes aerodynamic drag + Magnus acceleration (m/s^2) on a FIFA size-5 soccer ball.
     * Shared by Bullet physics stepping and trajectory tests.
     */
    fun computeAerodynamicForce(
        vx: Float, vy: Float, vz: Float,
        wx: Float, wy: Float, wz: Float,
        windX: Float = 0f,
    ): FloatArray {
        val airDensity = 1.225f
        val ballRadius = 0.11f
        val area = (PI * ballRadius * ballRadius).toFloat()
        val cd = 0.23f
        val magnusCoeff = 0.92f // Tuned for authentic football curve & topspin dip

        // Relative velocity of ball through air (accounting for stadium crosswind)
        val rvx = vx - windX
        val rvy = vy
        val rvz = vz
        val speed = sqrt(rvx * rvx + rvy * rvy + rvz * rvz)
        if (speed < 0.05f) return floatArrayOf(0f, 0f, 0f)

        // Quadratic drag: F_drag = -0.5 * rho * Cd * A * |v| * v
        val dragFactor = -0.5f * airDensity * cd * area * speed
        val dragX = dragFactor * rvx
        val dragY = dragFactor * rvy
        val dragZ = dragFactor * rvz

        // Magnus force: F_magnus = Cm * 0.5 * rho * A * r * (omega x v_rel)
        val crossX = wy * rvz - wz * rvy
        val crossY = wz * rvx - wx * rvz
        val crossZ = wx * rvy - wy * rvx
        val magnusFactor = magnusCoeff * 0.5f * airDensity * area * ballRadius
        val magX = magnusFactor * crossX
        val magY = magnusFactor * crossY
        val magZ = magnusFactor * crossZ

        return floatArrayOf(dragX + magX, dragY + magY, dragZ + magZ)
    }

    fun yawTowardGoal(ballX: Float, ballZ: Float): Float =
        atan2((-ballX).toDouble(), (-ballZ).toDouble()).toFloat()
}
