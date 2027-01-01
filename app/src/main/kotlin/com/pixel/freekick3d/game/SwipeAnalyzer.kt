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

enum class ShotStyle(val label: String) {
    STRAIGHT("Driven Shot"),
    CURVE_LEFT("Left Curve"),
    CURVE_RIGHT("Right Curve"),
    ELEVATOR_KNUCKLE("⚡ Elevator Knuckle"),
}

data class SwipeSample(
    val xPx: Float,
    val yPx: Float,
    val timeMs: Long,
)

data class KickParameters(
    val velocityX: Float,
    val velocityY: Float,
    val velocityZ: Float,
    val spinX: Float, // Topspin (<0 dips down) in rad/s
    val spinY: Float, // Sidespin (>0 bends left -X, <0 bends right +X) in rad/s
    val spinZ: Float,
    val speedMetersPerSec: Float,
    val speedKmh: Float,
    val spinRpm: Float,
    val sideSpinRpm: Float,
    val curlNormalized: Float, // -1 (right curve) .. +1 (left curve)
    val curveWhipSpeedNorm: Float, // 0..1
    val powerNormalized: Float, // 0..1
    val shotStyle: ShotStyle,
    val knuckleIntensity: Float, // 0..1 (>0 for Cristiano Elevator Knuckleball!)
    val knuckleSeed: Float, // Phase seed for authentic vortex-shedding flutter
)

object SwipeAnalyzer {
    private const val MIN_UPWARD_DP = 38f
    private const val MIN_SWIPE_SPEED_DP_PER_SEC = 220f
    private const val MAX_SWIPE_SPEED_DP_PER_SEC = 2400f
    private const val ELEVATOR_POWER_THRESHOLD = 0.72f

    /**
     * Converts a player's screen swipe gesture into physical 3D ball launch velocity (m/s),
     * spin velocity (rad/s), and shot style:
     * - Gentle/medium straight swipe -> clean placed/driven shot (speed closely tracks swipe speed)
     * - Fast, dead-straight upward flick -> Cristiano-style Elevator Knuckleball (minimal spin,
     *   lateral vortex flutter, and sharp late vertical drop under the crossbar!)
     * - Curved 'C' / ')' swipe -> realistic football banana bend (~0.8m–2.3m), scaled by both
     *   arc curvature and how fast the curve was drawn.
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

        val dxPx = last.xPx - first.xPx
        val upPx = first.yPx - last.yPx
        val upDp = upPx / density
        if (upDp < MIN_UPWARD_DP) return null

        var pathPx = 0f
        for (i in 1 until samples.size) {
            pathPx += hypot(
                (samples[i].xPx - samples[i - 1].xPx).toDouble(),
                (samples[i].yPx - samples[i - 1].yPx).toDouble(),
            ).toFloat()
        }
        val pathDp = pathPx / density
        val chordPx = hypot(dxPx.toDouble(), upPx.toDouble()).toFloat().coerceAtLeast(1f)

        // Wide, responsive swipe speed mapping so slow vs fast swipes feel dramatically different!
        val dtSec = ((last.timeMs - first.timeMs) / 1000f).coerceIn(0.045f, 1.10f)
        val swipeSpeedDp = pathDp / dtSec
        val rawPower = ((swipeSpeedDp - MIN_SWIPE_SPEED_DP_PER_SEC) /
            (MAX_SWIPE_SPEED_DP_PER_SEC - MIN_SWIPE_SPEED_DP_PER_SEC)).coerceIn(0f, 1f)
        // Mild S-curve so subtle speed changes in the middle range are strongly felt
        val powerNorm = rawPower.toDouble().pow(0.92).toFloat().coerceIn(0f, 1f)

        val distanceMeters = hypot(ballX.toDouble(), ballZ.toDouble()).toFloat().coerceIn(12f, 35f)
        val distFactor = ((distanceMeters - 15f) / 16f).coerceIn(0f, 1f)

        // True wide real-world kick velocity range:
        // Soft slow swipe: ~13.5 m/s (49 km/h) -> Medium: ~23-26 m/s (85 km/h) -> Fast rocket: ~35.5 m/s (128 km/h)!
        val minSpeed = 13.5f + distFactor * 2.5f
        val maxSpeed = 33.5f + distFactor * 3.0f
        val launchSpeed = minSpeed + powerNorm * (maxSpeed - minSpeed)

        // Forward direction from ball to goal center (0, 0) in XZ plane
        val forwardX = -ballX / distanceMeters
        val forwardZ = -ballZ / distanceMeters
        val rightX = -forwardZ
        val rightZ = forwardX

        val horizontalRatio = (dxPx / upPx.coerceAtLeast(1f)).coerceIn(-0.95f, 0.95f)
        val aimYawOffset = atan(horizontalRatio * 0.56f)

        // === REALISTIC CURVATURE + CURVE-SPEED ANALYSIS ===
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
        val blendedDev = 0.60f * peakSignedDev + 0.40f * avgDev
        val bowRatio = (blendedDev / chordPx).coerceIn(-0.65f, 0.65f)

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
                var delta = startHeading - endHeading
                while (delta > PI) delta -= (2.0 * PI).toFloat()
                while (delta < -PI) delta += (2.0 * PI).toFloat()
                turnAngleRad = delta.coerceIn(-1.7f, 1.7f)
            }
        }

        // More natural, less twitchy scaling so drawing a C bends like a real soccer ball
        val bowScore = (bowRatio / 0.34f).coerceIn(-1.2f, 1.2f)
        val turnScore = (turnAngleRad / 1.35f).coerceIn(-1.2f, 1.2f)
        val rawGeoCurve = (0.62f * bowScore + 0.38f * turnScore).coerceIn(-1.1f, 1.1f)

        val lateralSpanDp = (abs(peakSignedDev) * 2f) / density
        val curveSegmentDtSec = run {
            val midSample = samples[peakDevIndex.coerceIn(0, samples.lastIndex)]
            val secondHalfDt = ((last.timeMs - midSample.timeMs) / 1000f).coerceAtLeast(0.03f)
            (0.55f * dtSec + 0.45f * (secondHalfDt * 2f)).coerceIn(0.05f, 1.0f)
        }
        val curveWhipDpPerSec = (lateralSpanDp / curveSegmentDtSec) + (abs(turnAngleRad) / dtSec) * 75f
        val curveWhipSpeedNorm = ((curveWhipDpPerSec - 160f) / 1600f).coerceIn(0f, 1f)

        // Clean straight deadzone (also makes firing straight Cristiano Elevator balls reliable!)
        val isStraight = abs(bowRatio) < 0.055f && abs(turnAngleRad) < 0.18f
        val curlNorm = if (isStraight) {
            0f
        } else {
            val sign = if (rawGeoCurve >= 0f) 1f else -1f
            val baseMag = ((abs(rawGeoCurve) - 0.14f) / 0.86f).coerceIn(0f, 1f)
            // Nonlinear ramp: gentle C -> subtle realistic curve; strong fast C -> pro banana bend
            val shapedMag = baseMag.toDouble().pow(1.22).toFloat()
            val speedMultiplier = 0.55f + 0.55f * curveWhipSpeedNorm
            sign * (shapedMag * speedMultiplier).coerceIn(0f, 1f)
        }

        // === CRISTIANO RONALDO ELEVATOR / KNUCKLEBALL DETECTION ===
        // Triggered by a FAST, DEAD-STRAIGHT upward flick!
        val isElevatorKnuckle = isStraight && powerNorm >= ELEVATOR_POWER_THRESHOLD
        val knuckleIntensity = if (isElevatorKnuckle) {
            ((powerNorm - ELEVATOR_POWER_THRESHOLD) / (1f - ELEVATOR_POWER_THRESHOLD)).coerceIn(0.35f, 1f)
        } else {
            0f
        }

        // Launch elevation (pitch)
        val swipeHeightFrac = (upPx / (screenHeightPx * 0.55f)).coerceIn(0.18f, 1.0f)
        val basePitchDeg = 12.0f + distFactor * 4.2f
        val loftDeltaDeg = (swipeHeightFrac - 0.45f) * 13.5f + (1f - powerNorm) * 2.5f
        // Elevator ball launches slightly higher over the wall so its sudden late plunge dives under the bar!
        val elevatorLiftBoost = if (isElevatorKnuckle) 2.8f + knuckleIntensity * 1.4f else 0f
        val pitchDeg = (basePitchDeg + loftDeltaDeg + elevatorLiftBoost).coerceIn(9.0f, 28.5f)
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        // Modest realistic outward launch lead on curved shots (matches authentic ~1.0–2.2m bend)
        val curveOutwardLeadRad = curlNorm * (0.095f + 0.045f * distFactor)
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

        // Spin angular velocities (rad/s)
        // - Curved shots: realistic 200–580 RPM sidespin + mild topspin
        // - Elevator Knuckleball: signature NEAR-ZERO spin (~40-90 RPM) just like Cristiano!
        val spinY = if (isElevatorKnuckle) {
            0f
        } else {
            curlNorm * (30f + curveWhipSpeedNorm * 18f + powerNorm * 12f)
        }
        val topspinMag = if (isElevatorKnuckle) {
            -4.5f // Very low spin so ball floats/wobbles before plummeting!
        } else {
            -(6f + powerNorm * 14f + abs(curlNorm) * 4f)
        }
        val spinX = rightX * topspinMag
        val spinZ = rightZ * topspinMag

        val totalOmega = sqrt(spinX * spinX + spinY * spinY + spinZ * spinZ)
        val spinRpm = totalOmega * 60f / (2f * PI.toFloat())
        val sideSpinRpm = abs(spinY) * 60f / (2f * PI.toFloat())

        val style = when {
            isElevatorKnuckle -> ShotStyle.ELEVATOR_KNUCKLE
            curlNorm > 0.06f -> ShotStyle.CURVE_LEFT
            curlNorm < -0.06f -> ShotStyle.CURVE_RIGHT
            else -> ShotStyle.STRAIGHT
        }

        val seed = ((first.xPx * 0.017f + last.timeMs % 1000L * 0.01f) % (2f * PI.toFloat()))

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
            shotStyle = style,
            knuckleIntensity = knuckleIntensity,
            knuckleSeed = seed,
        )
    }

    /**
     * Computes realistic FIFA match-ball aerodynamic forces (Newtons):
     * 1. Quadratic drag (including lower supercritical drag early on fast Elevator Knuckleballs)
     * 2. Wind-tunnel Magnus lift force C_L(S) capped at authentic 0.45 so curved balls bend
     *    realistically (~0.8m–2.2m), never like an unrealistic boomerang.
     * 3. Cristiano Ronaldo Elevator Knuckleball aerodynamics: when knuckleIntensity > 0,
     *    adds authentic Karman vortex-shedding lateral flutter + sharp post-apex drag-crisis
     *    vertical plunge ("elevator drop")!
     */
    fun computeAerodynamicForce(
        vx: Float, vy: Float, vz: Float,
        wx: Float, wy: Float, wz: Float,
        windX: Float = 0f,
        knuckleIntensity: Float = 0f,
        flightTimeSec: Float = 0f,
        flightProgress01: Float = 0f,
        knuckleSeed: Float = 0f,
    ): FloatArray {
        val airDensity = 1.225f
        val ballRadius = 0.11f
        val area = (PI * ballRadius * ballRadius).toFloat()

        val rvx = vx - windX
        val rvy = vy
        val rvz = vz
        val speed = sqrt(rvx * rvx + rvy * rvy + rvz * rvz)
        if (speed < 0.08f) return floatArrayOf(0f, 0f, 0f)

        // Drag coefficient: authentic drag crisis on fast Elevator Knuckleball (low early, spikes past midpoint!)
        val cd = if (knuckleIntensity > 0.01f) {
            if (flightProgress01 < 0.48f) 0.16f else 0.34f
        } else {
            0.22f
        }

        // 1. Quadratic aerodynamic drag
        val dragFactor = -0.5f * airDensity * cd * area * speed
        val dragX = dragFactor * rvx
        val dragY = dragFactor * rvy
        val dragZ = dragFactor * rvz

        // 2. Realistic soccer Magnus lift force (capped at wind-tunnel C_L <= 0.45!)
        var magX = 0f
        var magY = 0f
        var magZ = 0f
        val qArea = 0.5f * airDensity * area * speed * speed

        val absWy = abs(wy)
        if (absWy > 0.5f) {
            val spinRatioLat = (ballRadius * absWy / speed).coerceIn(0f, 0.85f)
            val clLat = (0.94f * spinRatioLat.toDouble().pow(0.70).toFloat()).coerceAtMost(0.45f)
            val cx = wy * rvz
            val cz = -wy * rvx
            val cLen = sqrt(cx * cx + cz * cz)
            if (cLen > 1e-4f) {
                val forceLat = qArea * clLat
                magX += forceLat * (cx / cLen)
                magZ += forceLat * (cz / cLen)
            }
        }

        val topSpinMag = sqrt(wx * wx + wz * wz)
        if (topSpinMag > 0.5f) {
            val spinRatioVert = (ballRadius * topSpinMag / speed).coerceIn(0f, 0.7f)
            val clVert = (0.58f * spinRatioVert.toDouble().pow(0.72).toFloat()).coerceAtMost(0.26f)
            val cy = wz * rvx - wx * rvz
            val cLen = abs(cy)
            if (cLen > 1e-4f) {
                val forceVert = qArea * clVert * (cy / cLen)
                magY += forceVert
            }
        }

        // 3. Cristiano Elevator Knuckleball force:
        //    - Subtle lateral vortex-shedding flutter mid-flight
        //    - Dramatic late vertical plunge ("elevator drop") after passing the wall (~48%..95% flight)!
        var knuckX = 0f
        var knuckY = 0f
        if (knuckleIntensity > 0.01f && flightTimeSec > 0.10f) {
            // Multi-harmonic unpredictable lateral flutter (~2.2 N peak -> ~0.35m late swerve wobble)
            val wobbleWave = sin(flightTimeSec * 15.5f + knuckleSeed) +
                0.55f * sin(flightTimeSec * 25.0f + knuckleSeed * 1.7f)
            val flutterEnvelope = sin((flightProgress01.coerceIn(0f, 1f)) * PI).toFloat()
            knuckX = wobbleWave * flutterEnvelope * 1.85f * knuckleIntensity

            // Sharp late "elevator" plunge once ball climbs over the wall!
            if (flightProgress01 > 0.44f) {
                val dropRamp = ((flightProgress01 - 0.44f) / 0.30f).coerceIn(0f, 1f)
                // ~4.6 N extra downward aerodynamic drop (~10.7 m/s^2 extra plunge!)
                knuckY = -4.6f * dropRamp * knuckleIntensity
            }
        }

        return floatArrayOf(dragX + magX + knuckX, dragY + magY + knuckY, dragZ + magZ)
    }

    fun yawTowardGoal(ballX: Float, ballZ: Float): Float =
        atan2((-ballX).toDouble(), (-ballZ).toDouble()).toFloat()
}
