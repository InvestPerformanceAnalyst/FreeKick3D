package com.pixel.freekick3d.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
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
    val sideSpinRpm: Float,
    val curlNormalized: Float, // -1 (strong right) .. +1 (strong left)
    val curveWhipSpeedNorm: Float, // 0..1 how fast the curve was drawn
    val powerNormalized: Float, // 0..1
)

object SwipeAnalyzer {
    private const val MIN_UPWARD_DP = 40f
    private const val MIN_SWIPE_SPEED_DP_PER_SEC = 320f
    private const val MAX_SWIPE_SPEED_DP_PER_SEC = 2500f

    /**
     * Converts a player's screen swipe gesture into physical 3D ball launch velocity (m/s)
     * and angular spin velocity (rad/s) aligned to the ball-to-goal direction.
     *
     * Handles both straight driven swipes (zero sidespin) and curved "C" / ")" / "J" swipes:
     * - Measures BOTH geometric curvature (bow deviation + tangent turn angle from start to finish)
     *   AND how fast the curve itself was whipped across the screen.
     * - Launches the ball slightly outward along the initial part of the "C" so the Magnus
     *   spin bends it dramatically back inward around the wall into the goal.
     *
     * Coordinate system (FIFA meters, Y-up):
     * - Goal mouth at Z = 0, X in [-3.66, +3.66], Y in [0, 2.44]
     * - Ball starts at (ballX, 0.11, ballZ) with ballZ > 0
     * - Forward toward goal is roughly -Z
     * - Right-hand rule Magnus force: F ~ omega x v
     *   -> omegaY > 0 curves ball LEFT (-X)   [drawn as ')' curving left]
     *   -> omegaY < 0 curves ball RIGHT (+X)  [drawn as 'C' curving right]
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

        // Screen Y increases downward -> upward swipe has positive upPx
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

        val dtSec = ((last.timeMs - first.timeMs) / 1000f).coerceIn(0.055f, 0.85f)
        val swipeSpeedDp = pathDp / dtSec
        val powerNorm = ((swipeSpeedDp - MIN_SWIPE_SPEED_DP_PER_SEC) /
            (MAX_SWIPE_SPEED_DP_PER_SEC - MIN_SWIPE_SPEED_DP_PER_SEC)).coerceIn(0f, 1f)

        // Scale launch speed naturally with both swipe speed and distance
        val distanceMeters = hypot(ballX.toDouble(), ballZ.toDouble()).toFloat().coerceIn(12f, 35f)
        val distFactor = ((distanceMeters - 15f) / 16f).coerceIn(0f, 1f)
        val minSpeed = 17.5f + distFactor * 4.5f
        val maxSpeed = 29.0f + distFactor * 5.8f
        val launchSpeed = minSpeed + powerNorm * (maxSpeed - minSpeed)

        // Forward direction from ball to goal center (0, 0) in XZ plane
        val forwardX = -ballX / distanceMeters
        val forwardZ = -ballZ / distanceMeters
        // Right vector in XZ plane facing goal: (-forwardZ, forwardX)
        val rightX = -forwardZ
        val rightZ = forwardX

        // Horizontal aim from overall chord direction
        val horizontalRatio = (dxPx / upPx.coerceAtLeast(1f)).coerceIn(-0.95f, 0.95f)
        val aimYawOffset = atan(horizontalRatio * 0.56f)

        // === ENHANCED CURVATURE + CURVE-SPEED ANALYSIS ===
        // 1. Signed perpendicular bow from the start->end chord
        //    Chord C = (dxPx, upPx) in upward-positive coords; Right normal R = (upPx, -dxPx) / chordPx
        //    - Drawing a 'C' (bulges LEFT, hooks RIGHT): midpoint has signedDev < 0 -> curves RIGHT (spinY < 0)
        //    - Drawing a ')' (bulges RIGHT, hooks LEFT): midpoint has signedDev > 0 -> curves LEFT (spinY > 0)
        val rx = upPx / chordPx
        val ry = -dxPx / chordPx

        var peakSignedDev = 0f
        var peakDevIndex = samples.size / 2
        var weightedSumDev = 0f
        var weightTotal = 0f

        for (i in 1 until samples.size - 1) {
            val px = samples[i].xPx - first.xPx
            val py = first.yPx - samples[i].yPx
            val t = i.toFloat() / (samples.size - 1).toFloat()
            val weight = sin(t * PI).toFloat().coerceAtLeast(0.08f)
            val signedDev = px * rx + py * ry
            weightedSumDev += signedDev * weight
            weightTotal += weight
            if (abs(signedDev) > abs(peakSignedDev)) {
                peakSignedDev = signedDev
                peakDevIndex = i
            }
        }
        val avgDev = if (weightTotal > 0f) weightedSumDev / weightTotal else 0f
        val blendedDev = 0.65f * peakSignedDev + 0.35f * avgDev
        val bowRatio = (blendedDev / chordPx).coerceIn(-0.65f, 0.65f)

        // 2. Tangent turn angle: compares initial third direction vs final third direction
        //    Captures both full 'C' arcs and late 'J' hooks!
        var turnAngleRad = 0f
        if (samples.size >= 3) {
            val p1Idx = (samples.size / 3).coerceIn(1, samples.size - 2)
            val p2Idx = ((samples.size * 2) / 3).coerceIn(p1Idx, samples.size - 2)
            val startDx = samples[p1Idx].xPx - first.xPx
            val startUp = first.yPx - samples[p1Idx].yPx
            val endDx = last.xPx - samples[p2Idx].xPx
            val endUp = samples[p2Idx].yPx - last.yPx
            if (hypot(startDx.toDouble(), startUp.toDouble()) > 6.0 &&
                hypot(endDx.toDouble(), endUp.toDouble()) > 6.0
            ) {
                val startHeading = atan2(startDx.toDouble(), startUp.toDouble()).toFloat()
                val endHeading = atan2(endDx.toDouble(), endUp.toDouble()).toFloat()
                // Turning LEFT (counter-clockwise on screen: endHeading < startHeading) -> positive left curve
                // Turning RIGHT (clockwise on screen: endHeading > startHeading) -> negative right curve
                var delta = startHeading - endHeading
                while (delta > PI) delta -= (2.0 * PI).toFloat()
                while (delta < -PI) delta += (2.0 * PI).toFloat()
                turnAngleRad = delta.coerceIn(-1.7f, 1.7f)
            }
        }

        // Combine bow ratio and turn angle into unified geometric curve (-1..+1)
        val bowScore = (bowRatio / 0.24f).coerceIn(-1.2f, 1.2f)
        val turnScore = (turnAngleRad / 0.95f).coerceIn(-1.2f, 1.2f)
        val rawGeoCurve = (0.60f * bowScore + 0.40f * turnScore).coerceIn(-1.15f, 1.15f)

        // 3. Measure HOW FAST the user drew the curve (lateral whip speed around the apex of the C!)
        val lateralSpanDp = (abs(peakSignedDev) * 2f) / density
        val curveSegmentDtSec = run {
            val midSample = samples[peakDevIndex.coerceIn(0, samples.lastIndex)]
            val secondHalfDt = ((last.timeMs - midSample.timeMs) / 1000f).coerceAtLeast(0.03f)
            (0.55f * dtSec + 0.45f * (secondHalfDt * 2f)).coerceIn(0.055f, 0.85f)
        }
        val curveWhipDpPerSec = (lateralSpanDp / curveSegmentDtSec) + (abs(turnAngleRad) / dtSec) * 90f
        val curveWhipSpeedNorm = ((curveWhipDpPerSec - 140f) / 1450f).coerceIn(0f, 1f)

        // Deadzone ensures straight swipes fly cleanly straight with ZERO unintended curve!
        val isStraight = abs(bowRatio) < 0.042f && abs(turnAngleRad) < 0.14f
        val curlNorm = if (isStraight) {
            0f
        } else {
            val sign = if (rawGeoCurve >= 0f) 1f else -1f
            val mag = ((abs(rawGeoCurve) - 0.12f) / 0.85f).coerceIn(0f, 1f)
            // Curve intensity scales with BOTH arc shape AND how fast the curve was drawn!
            val speedMultiplier = 0.58f + 0.62f * curveWhipSpeedNorm
            sign * (mag * speedMultiplier).coerceIn(0f, 1f)
        }

        // Launch elevation (pitch) based on upward swipe reach & distance
        val swipeHeightFrac = (upPx / (screenHeightPx * 0.55f)).coerceIn(0.18f, 1.0f)
        val basePitchDeg = 12.2f + distFactor * 4.4f
        val loftDeltaDeg = (swipeHeightFrac - 0.45f) * 14.0f + (1f - powerNorm) * 2.2f
        val pitchDeg = (basePitchDeg + loftDeltaDeg).coerceIn(9.5f, 27.5f)
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        // Launch outward along the initial direction of the "C" so the Magnus spin visibly bends it
        // dramatically back inward around the wall into the corner!
        // curlNorm > 0 (curves LEFT) -> start slightly RIGHT (+yaw)
        // curlNorm < 0 (curves RIGHT) -> start slightly LEFT (-yaw)
        val curveOutwardLeadRad = curlNorm * (0.16f + 0.07f * distFactor)
        val effectiveYaw = aimYawOffset + curveOutwardLeadRad

        val cosPitch = cos(pitchRad)
        val sinPitch = sin(pitchRad)
        val cosYaw = cos(effectiveYaw)
        val sinYaw = sin(effectiveYaw)

        val horizDirX = forwardX * cosYaw + rightX * sinYaw
        val horizDirZ = forwardZ * cosYaw + rightZ * sinYaw

        val vx = horizDirX * cosPitch * launchSpeed
        val vy = sinPitch * launchSpeed
        val vz = horizDirZ * cosPitch * launchSpeed

        // Sidespin up to 78 rad/s (~745 RPM) on a fast whipping 'C' swipe, 0 on straight swipes!
        val spinY = curlNorm * (44f + curveWhipSpeedNorm * 22f + powerNorm * 14f)

        // Realistic topspin dip on faster strikes
        val topspinMag = -(8f + powerNorm * 18f + abs(curlNorm) * 6f)
        val spinX = rightX * topspinMag
        val spinZ = rightZ * topspinMag

        val totalOmega = sqrt(spinX * spinX + spinY * spinY + spinZ * spinZ)
        val spinRpm = totalOmega * 60f / (2f * PI.toFloat())
        val sideSpinRpm = abs(spinY) * 60f / (2f * PI.toFloat())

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
            sideSpinRpm = sideSpinRpm,
            curlNormalized = curlNorm,
            curveWhipSpeedNorm = curveWhipSpeedNorm,
            powerNormalized = powerNorm,
        )
    }

    /**
     * Computes realistic aerodynamic drag + wind-tunnel Magnus lift force (Newtons) on a FIFA size-5 ball.
     * Uses the real sublinear lift coefficient C_L(S) where spin ratio S = (r * |omega|) / |v|,
     * producing dramatic, authentic Roberto Carlos / Beckham banana curves on C-swipes while keeping
     * zero-sidespin straight swipes flying dead straight.
     */
    fun computeAerodynamicForce(
        vx: Float, vy: Float, vz: Float,
        wx: Float, wy: Float, wz: Float,
        windX: Float = 0f,
    ): FloatArray {
        val airDensity = 1.225f
        val ballRadius = 0.11f
        val area = (PI * ballRadius * ballRadius).toFloat()
        val cd = 0.22f

        val rvx = vx - windX
        val rvy = vy
        val rvz = vz
        val speed = sqrt(rvx * rvx + rvy * rvy + rvz * rvz)
        if (speed < 0.08f) return floatArrayOf(0f, 0f, 0f)

        // 1. Quadratic aerodynamic drag: F_drag = -0.5 * rho * Cd * A * |v| * v
        val dragFactor = -0.5f * airDensity * cd * area * speed
        val dragX = dragFactor * rvx
        val dragY = dragFactor * rvy
        val dragZ = dragFactor * rvz

        // 2. Real soccer Magnus lift force: F_magnus = 0.5 * rho * A * C_L * |v|^2 * normalize(omega x v)
        //    Split sidespin (wy) and topspin (wx, wz) so curved banana shots have strong lateral bend
        //    without over-dipping into the ground!
        var magX = 0f
        var magY = 0f
        var magZ = 0f

        val qArea = 0.5f * airDensity * area * speed * speed

        // Lateral curve from sidespin (wy)
        val absWy = abs(wy)
        if (absWy > 0.5f) {
            val spinRatioLat = (ballRadius * absWy / speed).coerceIn(0f, 0.9f)
            // Tuned FIFA banana-kick lift curve (up to ~0.78 C_L at 700 RPM -> ~3.2-4.4m bend!)
            val clLat = (1.68f * spinRatioLat.toDouble().pow(0.64).toFloat()).coerceAtMost(0.82f)
            val cx = wy * rvz
            val cz = -wy * rvx
            val cLen = sqrt(cx * cx + cz * cz)
            if (cLen > 1e-4f) {
                val forceLat = qArea * clLat
                magX += forceLat * (cx / cLen)
                magZ += forceLat * (cz / cLen)
            }
        }

        // Vertical topspin dip from (wx, wz)
        val topSpinMag = sqrt(wx * wx + wz * wz)
        if (topSpinMag > 0.5f) {
            val spinRatioVert = (ballRadius * topSpinMag / speed).coerceIn(0f, 0.7f)
            val clVert = (0.72f * spinRatioVert.toDouble().pow(0.70).toFloat()).coerceAtMost(0.32f)
            val cy = wz * rvx - wx * rvz
            val cLen = abs(cy)
            if (cLen > 1e-4f) {
                val forceVert = qArea * clVert * (cy / cLen)
                magY += forceVert
            }
        }

        return floatArrayOf(dragX + magX, dragY + magY, dragZ + magZ)
    }

    fun yawTowardGoal(ballX: Float, ballZ: Float): Float =
        atan2((-ballX).toDouble(), (-ballZ).toDouble()).toFloat()
}
