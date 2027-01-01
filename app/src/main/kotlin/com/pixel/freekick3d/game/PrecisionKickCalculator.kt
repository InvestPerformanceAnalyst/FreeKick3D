package com.pixel.freekick3d.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class FootPart(
    val shortName: String,
    val subtitle: String,
    val powerMultiplier: Float,
    val spinMultiplier: Float,
    val loftOffsetDeg: Float,
    val approachAngleDeg: Float, // Striker run-up angle offset from ball-to-goal line
    val footContactTwistDeg: Float, // Foot twist at moment of impact
    val runUpDistMeters: Float,
) {
    INSIDE(
        shortName = "Inside",
        subtitle = "Finesse Curl",
        powerMultiplier = 0.88f,
        spinMultiplier = 1.32f,
        loftOffsetDeg = 1.5f,
        approachAngleDeg = -32f,
        footContactTwistDeg = 38f,
        runUpDistMeters = 3.0f,
    ),
    LACES(
        shortName = "Laces",
        subtitle = "Power / Knuckle",
        powerMultiplier = 1.08f,
        spinMultiplier = 0.82f,
        loftOffsetDeg = 0f,
        approachAngleDeg = -10f,
        footContactTwistDeg = 0f,
        runUpDistMeters = 3.6f,
    ),
    OUTSIDE(
        shortName = "Outside",
        subtitle = "Trivela Whip",
        powerMultiplier = 1.00f,
        spinMultiplier = 1.24f,
        loftOffsetDeg = 0.5f,
        approachAngleDeg = 34f,
        footContactTwistDeg = -36f,
        runUpDistMeters = 3.4f,
    ),
    CHIP(
        shortName = "Toe / Chip",
        subtitle = "High Loft Dip",
        powerMultiplier = 0.78f,
        spinMultiplier = 0.72f,
        loftOffsetDeg = 7.2f,
        approachAngleDeg = -16f,
        footContactTwistDeg = 8f,
        runUpDistMeters = 2.3f,
    ),
}

data class PrecisionShotInput(
    val hitX: Float = 0f, // -1 (far left of ball) .. +1 (far right of ball)
    val hitY: Float = -0.15f, // -1 (bottom of ball -> high loft) .. +1 (top -> low topspin drive)
    val aimDeg: Float = 0f, // -22 deg (aim left) .. +22 deg (aim right) relative to ball->goal line
    val power01: Float = 0.72f, // 0..1 strike force
    val footPart: FootPart = FootPart.INSIDE,
)

object PrecisionKickCalculator {

    /**
     * Converts Precision Mode parameters (exact ball contact point [hitX, hitY], aim angle,
     * strike power, and boot contact part) into realistic physical 3D launch velocity & spin.
     *
     * Real rigid-body torque physics (tau = r x F):
     * - Hitting RIGHT of ball center (hitX > 0) imparts counter-clockwise spin (spinY > 0) -> curves LEFT (-X)
     * - Hitting LEFT of ball center (hitX < 0) imparts clockwise spin (spinY < 0) -> curves RIGHT (+X)
     * - Hitting BELOW ball center (hitY < 0) increases launch elevation loft (lifts cleanly over wall)
     * - Hitting ABOVE ball center (hitY > 0) lowers launch angle & adds forward topspin dip
     * - Hitting DEAD CENTER with Laces at high power (>= 0.72) produces a Cristiano Elevator Knuckleball!
     */
    fun compute(
        input: PrecisionShotInput,
        ballX: Float,
        ballZ: Float,
    ): KickParameters {
        val hitX = input.hitX.coerceIn(-1f, 1f)
        val hitY = input.hitY.coerceIn(-1f, 1f)
        val power = input.power01.coerceIn(0.05f, 1f)
        val foot = input.footPart

        val distanceMeters = hypot(ballX.toDouble(), ballZ.toDouble()).toFloat().coerceIn(12f, 40f)
        val distFactor = ((distanceMeters - 15f) / 21f).coerceIn(0f, 1f)

        // Off-center hits transfer slightly more energy into spin rotation and slightly less into linear speed
        val radialOffset = hypot(hitX.toDouble(), hitY.toDouble()).toFloat().coerceAtMost(1f)
        val energyTransfer = 1f - radialOffset * radialOffset * 0.13f

        val baseMinSpeed = 14.0f + distFactor * 3.0f
        val baseMaxSpeed = 33.0f + distFactor * 4.2f
        val rawSpeed = baseMinSpeed + power * (baseMaxSpeed - baseMinSpeed)
        val launchSpeed = (rawSpeed * foot.powerMultiplier * energyTransfer).coerceIn(12.5f, 38.5f)

        // Detect Cristiano Elevator Knuckleball: Laces + near-center valve hit + high power!
        val isDeadCenter = abs(hitX) <= 0.18f && hitY in -0.28f..0.12f
        val isElevatorKnuckle = (foot == FootPart.LACES) && isDeadCenter && power >= 0.72f
        val knuckleIntensity = if (isElevatorKnuckle) {
            ((power - 0.72f) / 0.28f).coerceIn(0.42f, 1f)
        } else {
            0f
        }

        // Launch loft elevation from hitY (-1 bottom -> high lift, +1 top -> low driven) + foot loft
        val basePitchDeg = 13.0f + distFactor * 4.5f
        val hitYLoftDeg = -hitY * 10.5f // hitting bottom (-0.8) adds +8.4 deg loft; hitting top (+0.6) lowers -6.3 deg
        val elevatorLift = if (isElevatorKnuckle) 2.5f + knuckleIntensity * 1.2f else 0f
        val pitchDeg = (basePitchDeg + hitYLoftDeg + foot.loftOffsetDeg + elevatorLift).coerceIn(6.5f, 32.0f)
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()

        // Forward & right vectors in XZ plane toward goal center (0, 0)
        val forwardX = -ballX / distanceMeters
        val forwardZ = -ballZ / distanceMeters
        val rightX = -forwardZ
        val rightZ = forwardX

        // Exact user-chosen aim direction in radians
        val aimRad = Math.toRadians(input.aimDeg.coerceIn(-25f, 25f).toDouble()).toFloat()

        val cosPitch = cos(pitchRad)
        val sinPitch = sin(pitchRad)
        val cosYaw = cos(aimRad)
        val sinYaw = sin(aimRad)

        val horizDirX = forwardX * cosYaw + rightX * sinYaw
        val horizDirZ = forwardZ * cosYaw + rightZ * sinYaw

        val vx = horizDirX * cosPitch * launchSpeed
        val vy = sinPitch * launchSpeed
        val vz = horizDirZ * cosPitch * launchSpeed

        // Spin calculation from exact off-center contact point & foot part!
        // Natural directional bias: Outside foot naturally adds slight right-curve torque; Inside adds slight left-curve when hitting right side
        val effectiveHitX = if (abs(hitX) < 0.07f) 0f else hitX
        val curlSign = if (effectiveHitX >= 0f) 1f else -1f
        val shapedHitX = curlSign * abs(effectiveHitX).toDouble().pow(1.10).toFloat()

        val spinY = if (isElevatorKnuckle) {
            0f
        } else {
            // Up to ~58 rad/s (~555 RPM) on extreme edge inside-foot strike -> authentic ~1.8–2.4m bend!
            (shapedHitX * foot.spinMultiplier * (28f + power * 24f)).coerceIn(-62f, 62f)
        }
        val curlNorm = (spinY / 56f).coerceIn(-1f, 1f)

        // Vertical spin (topspin < 0 dips down; backspin > 0 floats gently)
        val topspinMag = if (isElevatorKnuckle) {
            -4.2f // Ultra-low knuckle spin
        } else {
            // Hitting above center (hitY > 0) produces strong topspin; hitting way below center produces mild backspin!
            val baseTop = -(4f + power * 10f)
            val fromHitY = -hitY * (14f + power * 10f) * foot.spinMultiplier
            (baseTop + fromHitY).coerceIn(-36f, 16f)
        }
        val spinX = rightX * topspinMag
        val spinZ = rightZ * topspinMag

        val totalOmega = sqrt(spinX * spinX + spinY * spinY + spinZ * spinZ)
        val spinRpm = totalOmega * 60f / (2f * PI.toFloat())
        val sideSpinRpm = abs(spinY) * 60f / (2f * PI.toFloat())

        val style = when {
            isElevatorKnuckle -> ShotStyle.ELEVATOR_KNUCKLE
            curlNorm > 0.08f -> ShotStyle.CURVE_LEFT
            curlNorm < -0.08f -> ShotStyle.CURVE_RIGHT
            else -> ShotStyle.STRAIGHT
        }

        val seed = ((hitX * 3.1f + hitY * 5.7f + input.aimDeg * 0.2f) % (2f * PI.toFloat()))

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
            curveWhipSpeedNorm = power,
            powerNormalized = power,
            shotStyle = style,
            knuckleIntensity = knuckleIntensity,
            knuckleSeed = seed,
        )
    }

    /**
     * Human-readable summary of what the current Precision Mode contact point & foot part will do.
     */
    fun describeShotPreview(input: PrecisionShotInput): String {
        val hitX = input.hitX
        val hitY = input.hitY
        if (input.footPart == FootPart.LACES && abs(hitX) <= 0.18f && hitY in -0.28f..0.12f && input.power01 >= 0.72f) {
            return "⚡ Dead-Center Laces · Elevator Knuckleball!"
        }
        val vDesc = when {
            hitY < -0.35f -> "Low Contact (High Loft)"
            hitY > 0.30f -> "High Contact (Topspin Dip)"
            else -> "Mid Height"
        }
        val hDesc = when {
            hitX > 0.22f -> "Left Curve ↶"
            hitX < -0.22f -> "Right Curve ↷"
            else -> "Straight"
        }
        return "${input.footPart.shortName} · $vDesc · $hDesc"
    }
}
