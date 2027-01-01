package com.pixel.freekick3d.game

import kotlin.math.hypot

enum class DifficultyTier(val label: String) {
    EASY("Beginner"),
    MEDIUM("Pro"),
    HARD("Legend"),
    WORLD_CLASS("World Class"),
    ICON("Icon"),
}

data class LevelConfig(
    val levelNumber: Int,
    val title: String,
    val tier: DifficultyTier,
    val ballX: Float,
    val ballZ: Float,
    val wallCount: Int,
    val wallJumpHeight: Float,
    val wallJumpDelaySec: Float,
    val goalieSpeed: Float,
    val goalieReactionSec: Float,
    val goalieDiveReach: Float,
    val goaliePatrolSpeed: Float,
    val windX: Float,
    val tip: String,
) {
    val distanceMeters: Float
        get() = hypot(ballX.toDouble(), ballZ.toDouble()).toFloat()
}

object LevelRepository {
    const val TOTAL_LEVELS = 50

    val levels: List<LevelConfig> = listOf(
        // === LEVELS 1–10: EASY (Beginner — approachable, forgiving goalie, 0–3 defenders) ===
        LevelConfig(
            levelNumber = 1, title = "Open Target", tier = DifficultyTier.EASY,
            ballX = 0f, ballZ = 15.0f, wallCount = 0, wallJumpHeight = 0f, wallJumpDelaySec = 0.25f,
            goalieSpeed = 1.6f, goalieReactionSec = 0.58f, goalieDiveReach = 0.70f, goaliePatrolSpeed = 0f, windX = 0f,
            tip = "Swipe up or switch to Precision Mode to strike any corner!",
        ),
        LevelConfig(
            levelNumber = 2, title = "Near Post Practice", tier = DifficultyTier.EASY,
            ballX = 2.2f, ballZ = 15.8f, wallCount = 0, wallJumpHeight = 0f, wallJumpDelaySec = 0.25f,
            goalieSpeed = 1.8f, goalieReactionSec = 0.54f, goalieDiveReach = 0.75f, goaliePatrolSpeed = 0f, windX = 0f,
            tip = "Faster swipes launch harder shots.",
        ),
        LevelConfig(
            levelNumber = 3, title = "First Blocker", tier = DifficultyTier.EASY,
            ballX = -2.4f, ballZ = 16.5f, wallCount = 1, wallJumpHeight = 0f, wallJumpDelaySec = 0.25f,
            goalieSpeed = 2.0f, goalieReactionSec = 0.50f, goalieDiveReach = 0.80f, goaliePatrolSpeed = 0f, windX = 0f,
            tip = "Aim past the lone defender or curve your shot.",
        ),
        LevelConfig(
            levelNumber = 4, title = "Edge of the Box", tier = DifficultyTier.EASY,
            ballX = 0f, ballZ = 17.2f, wallCount = 1, wallJumpHeight = 0f, wallJumpDelaySec = 0.25f,
            goalieSpeed = 2.2f, goalieReactionSec = 0.48f, goalieDiveReach = 0.85f, goaliePatrolSpeed = 0.3f, windX = 0f,
            tip = "Try Precision Mode to pick your exact boot contact point!",
        ),
        LevelConfig(
            levelNumber = 5, title = "Two-Man Wall", tier = DifficultyTier.EASY,
            ballX = 3.0f, ballZ = 17.8f, wallCount = 2, wallJumpHeight = 0f, wallJumpDelaySec = 0.24f,
            goalieSpeed = 2.4f, goalieReactionSec = 0.45f, goalieDiveReach = 0.90f, goaliePatrolSpeed = 0.4f, windX = 0f,
            tip = "Bend right-to-left around the wall.",
        ),
        LevelConfig(
            levelNumber = 6, title = "Left Foot Curver", tier = DifficultyTier.EASY,
            ballX = -3.2f, ballZ = 18.2f, wallCount = 2, wallJumpHeight = 0f, wallJumpDelaySec = 0.24f,
            goalieSpeed = 2.6f, goalieReactionSec = 0.43f, goalieDiveReach = 0.95f, goaliePatrolSpeed = 0.4f, windX = 0f,
            tip = "Use Inside Foot or a C-swipe to bend it past the wall.",
        ),
        LevelConfig(
            levelNumber = 7, title = "Penalty Arc", tier = DifficultyTier.EASY,
            ballX = 0.8f, ballZ = 19.0f, wallCount = 2, wallJumpHeight = 0f, wallJumpDelaySec = 0.23f,
            goalieSpeed = 2.8f, goalieReactionSec = 0.41f, goalieDiveReach = 1.00f, goaliePatrolSpeed = 0.5f, windX = 0f,
            tip = "Watch the flight track to fine-tune your curl.",
        ),
        LevelConfig(
            levelNumber = 8, title = "Wide Right", tier = DifficultyTier.EASY,
            ballX = 4.4f, ballZ = 19.2f, wallCount = 2, wallJumpHeight = 0f, wallJumpDelaySec = 0.23f,
            goalieSpeed = 3.0f, goalieReactionSec = 0.39f, goalieDiveReach = 1.05f, goaliePatrolSpeed = 0.5f, windX = 0f,
            tip = "Aim for the far top corner away from the keeper.",
        ),
        LevelConfig(
            levelNumber = 9, title = "First Jumpers", tier = DifficultyTier.EASY,
            ballX = -4.2f, ballZ = 19.8f, wallCount = 2, wallJumpHeight = 0.22f, wallJumpDelaySec = 0.22f,
            goalieSpeed = 3.2f, goalieReactionSec = 0.38f, goalieDiveReach = 1.10f, goaliePatrolSpeed = 0.6f, windX = 0f,
            tip = "The wall hops now — curl around or strike lower on the ball.",
        ),
        LevelConfig(
            levelNumber = 10, title = "Academy Graduate", tier = DifficultyTier.EASY,
            ballX = 0f, ballZ = 20.5f, wallCount = 3, wallJumpHeight = 0f, wallJumpDelaySec = 0.22f,
            goalieSpeed = 3.4f, goalieReactionSec = 0.36f, goalieDiveReach = 1.15f, goaliePatrolSpeed = 0.7f, windX = 0f,
            tip = "Three-man wall! Pick a corner and bend it home.",
        ),

        // === LEVELS 11–20: MEDIUM (Pro — 3–4 jumping wall, agile diving keeper) ===
        LevelConfig(
            levelNumber = 11, title = "Pro Debut", tier = DifficultyTier.MEDIUM,
            ballX = 4.8f, ballZ = 21.0f, wallCount = 3, wallJumpHeight = 0.30f, wallJumpDelaySec = 0.19f,
            goalieSpeed = 3.9f, goalieReactionSec = 0.33f, goalieDiveReach = 1.25f, goaliePatrolSpeed = 0.9f, windX = 0f,
            tip = "Commit more power to beat the diving goalkeeper.",
        ),
        LevelConfig(
            levelNumber = 12, title = "Left Channel", tier = DifficultyTier.MEDIUM,
            ballX = -5.5f, ballZ = 21.4f, wallCount = 3, wallJumpHeight = 0.34f, wallJumpDelaySec = 0.18f,
            goalieSpeed = 4.2f, goalieReactionSec = 0.31f, goalieDiveReach = 1.32f, goaliePatrolSpeed = 1.0f, windX = 0f,
            tip = "Curve around the outside of the 3-man wall.",
        ),
        LevelConfig(
            levelNumber = 13, title = "Central Cannon", tier = DifficultyTier.MEDIUM,
            ballX = -1.2f, ballZ = 22.2f, wallCount = 3, wallJumpHeight = 0.38f, wallJumpDelaySec = 0.17f,
            goalieSpeed = 4.5f, goalieReactionSec = 0.29f, goalieDiveReach = 1.38f, goaliePatrolSpeed = 1.1f, windX = 0f,
            tip = "Try Laces dead-center at high power for an Elevator Knuckleball!",
        ),
        LevelConfig(
            levelNumber = 14, title = "Four-Man Fortress", tier = DifficultyTier.MEDIUM,
            ballX = 5.8f, ballZ = 22.5f, wallCount = 4, wallJumpHeight = 0.36f, wallJumpDelaySec = 0.17f,
            goalieSpeed = 4.7f, goalieReactionSec = 0.28f, goalieDiveReach = 1.44f, goaliePatrolSpeed = 1.2f, windX = 0f,
            tip = "Whip a sharp curve past the 4-man wall.",
        ),
        LevelConfig(
            levelNumber = 15, title = "Derby Pressure", tier = DifficultyTier.MEDIUM,
            ballX = -6.8f, ballZ = 22.8f, wallCount = 4, wallJumpHeight = 0.40f, wallJumpDelaySec = 0.16f,
            goalieSpeed = 5.0f, goalieReactionSec = 0.27f, goalieDiveReach = 1.50f, goaliePatrolSpeed = 1.3f, windX = 0f,
            tip = "Top-corner shots are nearly impossible to save.",
        ),
        LevelConfig(
            levelNumber = 16, title = "Deep Strike", tier = DifficultyTier.MEDIUM,
            ballX = 1.8f, ballZ = 24.0f, wallCount = 4, wallJumpHeight = 0.42f, wallJumpDelaySec = 0.16f,
            goalieSpeed = 5.2f, goalieReactionSec = 0.26f, goalieDiveReach = 1.56f, goaliePatrolSpeed = 1.4f, windX = 0f,
            tip = "24m out — drive through the ball with pace!",
        ),
        LevelConfig(
            levelNumber = 17, title = "Tight Right Angle", tier = DifficultyTier.MEDIUM,
            ballX = 8.4f, ballZ = 22.6f, wallCount = 4, wallJumpHeight = 0.42f, wallJumpDelaySec = 0.15f,
            goalieSpeed = 5.4f, goalieReactionSec = 0.25f, goalieDiveReach = 1.62f, goaliePatrolSpeed = 1.4f, windX = 0f,
            tip = "Inside-foot curl bends smoothly inside the far post.",
        ),
        LevelConfig(
            levelNumber = 18, title = "Tight Left Angle", tier = DifficultyTier.MEDIUM,
            ballX = -8.6f, ballZ = 23.0f, wallCount = 4, wallJumpHeight = 0.44f, wallJumpDelaySec = 0.15f,
            goalieSpeed = 5.6f, goalieReactionSec = 0.24f, goalieDiveReach = 1.68f, goaliePatrolSpeed = 1.5f, windX = 0f,
            tip = "Try Outside Foot (Trivela) to bend left-to-right!",
        ),
        LevelConfig(
            levelNumber = 19, title = "Long Range Bend", tier = DifficultyTier.MEDIUM,
            ballX = 3.5f, ballZ = 25.2f, wallCount = 4, wallJumpHeight = 0.46f, wallJumpDelaySec = 0.15f,
            goalieSpeed = 5.8f, goalieReactionSec = 0.23f, goalieDiveReach = 1.72f, goaliePatrolSpeed = 1.6f, windX = 0f,
            tip = "Watch the keeper's patrol rhythm before kicking.",
        ),
        LevelConfig(
            levelNumber = 20, title = "Quarter-Final", tier = DifficultyTier.MEDIUM,
            ballX = -4.2f, ballZ = 25.8f, wallCount = 4, wallJumpHeight = 0.48f, wallJumpDelaySec = 0.14f,
            goalieSpeed = 6.0f, goalieReactionSec = 0.22f, goalieDiveReach = 1.78f, goaliePatrolSpeed = 1.7f, windX = 0f,
            tip = "Combine high power with crisp corner placement.",
        ),

        // === LEVELS 21–30: HARD (Legend — 5 tall jumpers, fast diving keeper, breeze) ===
        LevelConfig(
            levelNumber = 21, title = "Five-Man Wall", tier = DifficultyTier.HARD,
            ballX = 5.5f, ballZ = 26.2f, wallCount = 5, wallJumpHeight = 0.48f, wallJumpDelaySec = 0.14f,
            goalieSpeed = 6.3f, goalieReactionSec = 0.20f, goalieDiveReach = 1.82f, goaliePatrolSpeed = 1.8f, windX = 0f,
            tip = "5 defenders! Bend wide around the outside edge.",
        ),
        LevelConfig(
            levelNumber = 22, title = "Far Left Rocket", tier = DifficultyTier.HARD,
            ballX = -9.8f, ballZ = 25.0f, wallCount = 5, wallJumpHeight = 0.50f, wallJumpDelaySec = 0.13f,
            goalieSpeed = 6.5f, goalieReactionSec = 0.19f, goalieDiveReach = 1.86f, goaliePatrolSpeed = 1.9f, windX = 0f,
            tip = "Whip strong curl inside the far upper 90.",
        ),
        LevelConfig(
            levelNumber = 23, title = "27-Meter Screamer", tier = DifficultyTier.HARD,
            ballX = 0f, ballZ = 27.5f, wallCount = 5, wallJumpHeight = 0.52f, wallJumpDelaySec = 0.13f,
            goalieSpeed = 6.7f, goalieReactionSec = 0.18f, goalieDiveReach = 1.90f, goaliePatrolSpeed = 2.0f, windX = 0f,
            tip = "27.5m dead center — ideal for Cristiano's Elevator Knuckle!",
        ),
        LevelConfig(
            levelNumber = 24, title = "Acute Right", tier = DifficultyTier.HARD,
            ballX = 11.0f, ballZ = 24.5f, wallCount = 5, wallJumpHeight = 0.52f, wallJumpDelaySec = 0.13f,
            goalieSpeed = 6.9f, goalieReactionSec = 0.17f, goalieDiveReach = 1.94f, goaliePatrolSpeed = 2.1f, windX = 0f,
            tip = "Sharp angle — bend it hard back inside the post.",
        ),
        LevelConfig(
            levelNumber = 25, title = "Stadium Breeze", tier = DifficultyTier.HARD,
            ballX = -6.0f, ballZ = 27.8f, wallCount = 5, wallJumpHeight = 0.54f, wallJumpDelaySec = 0.12f,
            goalieSpeed = 7.0f, goalieReactionSec = 0.17f, goalieDiveReach = 1.98f, goaliePatrolSpeed = 2.1f, windX = 2.4f,
            tip = "Crosswind blows right — ride it around the wall!",
        ),
        LevelConfig(
            levelNumber = 26, title = "Crosswind Curl", tier = DifficultyTier.HARD,
            ballX = 7.2f, ballZ = 28.0f, wallCount = 5, wallJumpHeight = 0.54f, wallJumpDelaySec = 0.12f,
            goalieSpeed = 7.2f, goalieReactionSec = 0.16f, goalieDiveReach = 2.02f, goaliePatrolSpeed = 2.2f, windX = -2.8f,
            tip = "Left crosswind boosts your inside-foot left curl!",
        ),
        LevelConfig(
            levelNumber = 27, title = "29-Meter Knuckle", tier = DifficultyTier.HARD,
            ballX = -2.5f, ballZ = 29.2f, wallCount = 5, wallJumpHeight = 0.56f, wallJumpDelaySec = 0.12f,
            goalieSpeed = 7.4f, goalieReactionSec = 0.15f, goalieDiveReach = 2.05f, goaliePatrolSpeed = 2.3f, windX = 2.2f,
            tip = "Almost 30m! Fast straight strike or precision Laces knuckle.",
        ),
        LevelConfig(
            levelNumber = 28, title = "Semi-Final Bend", tier = DifficultyTier.HARD,
            ballX = 11.8f, ballZ = 26.8f, wallCount = 5, wallJumpHeight = 0.56f, wallJumpDelaySec = 0.11f,
            goalieSpeed = 7.5f, goalieReactionSec = 0.14f, goalieDiveReach = 2.08f, goaliePatrolSpeed = 2.4f, windX = -3.0f,
            tip = "Tight right angle with left crosswind.",
        ),
        LevelConfig(
            levelNumber = 29, title = "30-Meter Legend", tier = DifficultyTier.HARD,
            ballX = -8.5f, ballZ = 29.5f, wallCount = 5, wallJumpHeight = 0.58f, wallJumpDelaySec = 0.11f,
            goalieSpeed = 7.7f, goalieReactionSec = 0.14f, goalieDiveReach = 2.12f, goaliePatrolSpeed = 2.5f, windX = 3.2f,
            tip = "High pace + precision curl required to beat this keeper.",
        ),
        LevelConfig(
            levelNumber = 30, title = "Continental Final", tier = DifficultyTier.HARD,
            ballX = 6.5f, ballZ = 30.8f, wallCount = 5, wallJumpHeight = 0.60f, wallJumpDelaySec = 0.10f,
            goalieSpeed = 7.9f, goalieReactionSec = 0.13f, goalieDiveReach = 2.16f, goaliePatrolSpeed = 2.6f, windX = -3.4f,
            tip = "31.5m out — bend it into the top corner!",
        ),

        // === LEVELS 31–40: WORLD CLASS (Pro-range angles, strong winds, elite diving keeper) ===
        LevelConfig(
            levelNumber = 31, title = "Champions Night", tier = DifficultyTier.WORLD_CLASS,
            ballX = -11.5f, ballZ = 27.5f, wallCount = 5, wallJumpHeight = 0.60f, wallJumpDelaySec = 0.10f,
            goalieSpeed = 8.1f, goalieReactionSec = 0.13f, goalieDiveReach = 2.18f, goaliePatrolSpeed = 2.6f, windX = 3.0f,
            tip = "World Class tier — aim outside the post and curl back in.",
        ),
        LevelConfig(
            levelNumber = 32, title = "Counter-Wind Test", tier = DifficultyTier.WORLD_CLASS,
            ballX = 8.5f, ballZ = 29.5f, wallCount = 5, wallJumpHeight = 0.62f, wallJumpDelaySec = 0.10f,
            goalieSpeed = 8.2f, goalieReactionSec = 0.125f, goalieDiveReach = 2.20f, goaliePatrolSpeed = 2.7f, windX = 3.4f,
            tip = "Wind fights your left curl — add extra aim offset!",
        ),
        LevelConfig(
            levelNumber = 33, title = "Trivela Alley", tier = DifficultyTier.WORLD_CLASS,
            ballX = -12.4f, ballZ = 26.8f, wallCount = 5, wallJumpHeight = 0.62f, wallJumpDelaySec = 0.10f,
            goalieSpeed = 8.3f, goalieReactionSec = 0.12f, goalieDiveReach = 2.22f, goaliePatrolSpeed = 2.7f, windX = 2.8f,
            tip = "Outside Foot (Trivela) shreds this tight left angle.",
        ),
        LevelConfig(
            levelNumber = 34, title = "32-Meter Tomahawk", tier = DifficultyTier.WORLD_CLASS,
            ballX = 1.5f, ballZ = 32.0f, wallCount = 5, wallJumpHeight = 0.62f, wallJumpDelaySec = 0.10f,
            goalieSpeed = 8.4f, goalieReactionSec = 0.12f, goalieDiveReach = 2.24f, goaliePatrolSpeed = 2.8f, windX = -2.6f,
            tip = "32m! Full power Laces Elevator Ball drops right under the bar.",
        ),
        LevelConfig(
            levelNumber = 35, title = "Gale Force Right", tier = DifficultyTier.WORLD_CLASS,
            ballX = -7.8f, ballZ = 31.2f, wallCount = 5, wallJumpHeight = 0.64f, wallJumpDelaySec = 0.095f,
            goalieSpeed = 8.5f, goalieReactionSec = 0.115f, goalieDiveReach = 2.26f, goaliePatrolSpeed = 2.8f, windX = 4.0f,
            tip = "Strong 4.0 crosswind right — aim left of the left post!",
        ),
        LevelConfig(
            levelNumber = 36, title = "Gale Force Left", tier = DifficultyTier.WORLD_CLASS,
            ballX = 9.2f, ballZ = 31.0f, wallCount = 5, wallJumpHeight = 0.64f, wallJumpDelaySec = 0.095f,
            goalieSpeed = 8.6f, goalieReactionSec = 0.115f, goalieDiveReach = 2.28f, goaliePatrolSpeed = 2.9f, windX = -4.2f,
            tip = "Strong 4.2 crosswind left — curl it into the upper 90.",
        ),
        LevelConfig(
            levelNumber = 37, title = "Near-Post Needle", tier = DifficultyTier.WORLD_CLASS,
            ballX = 13.0f, ballZ = 27.5f, wallCount = 5, wallJumpHeight = 0.65f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 8.7f, goalieReactionSec = 0.11f, goalieDiveReach = 2.30f, goaliePatrolSpeed = 2.9f, windX = -3.0f,
            tip = "Extreme right touchline angle — thread the far top corner.",
        ),
        LevelConfig(
            levelNumber = 38, title = "Left Touchline", tier = DifficultyTier.WORLD_CLASS,
            ballX = -13.2f, ballZ = 28.0f, wallCount = 5, wallJumpHeight = 0.65f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 8.8f, goalieReactionSec = 0.11f, goalieDiveReach = 2.32f, goaliePatrolSpeed = 3.0f, windX = 3.2f,
            tip = "Extreme left angle — big power with crisp right bend.",
        ),
        LevelConfig(
            levelNumber = 39, title = "33-Meter Fortress", tier = DifficultyTier.WORLD_CLASS,
            ballX = -3.2f, ballZ = 33.0f, wallCount = 5, wallJumpHeight = 0.66f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 8.9f, goalieReactionSec = 0.105f, goalieDiveReach = 2.34f, goaliePatrolSpeed = 3.0f, windX = -3.6f,
            tip = "33.2m out — only upper-corner strikes beat this keeper.",
        ),
        LevelConfig(
            levelNumber = 40, title = "World Class Master", tier = DifficultyTier.WORLD_CLASS,
            ballX = 7.4f, ballZ = 32.8f, wallCount = 5, wallJumpHeight = 0.66f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 9.0f, goalieReactionSec = 0.105f, goalieDiveReach = 2.36f, goaliePatrolSpeed = 3.1f, windX = 3.8f,
            tip = "Into the teeth of the wind — surgical precision needed!",
        ),

        // === LEVELS 41–50: ICON (Roberto Carlos / Juninho / Ronaldo legendary distance & wind!) ===
        LevelConfig(
            levelNumber = 41, title = "Six-Man Wall", tier = DifficultyTier.ICON,
            ballX = 5.5f, ballZ = 31.8f, wallCount = 6, wallJumpHeight = 0.66f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 9.1f, goalieReactionSec = 0.10f, goalieDiveReach = 2.38f, goaliePatrolSpeed = 3.1f, windX = -3.5f,
            tip = "ICON tier! A 6-man wall blocks the near half of the goal.",
        ),
        LevelConfig(
            levelNumber = 42, title = "Roberto Carlos '97", tier = DifficultyTier.ICON,
            ballX = 10.5f, ballZ = 33.0f, wallCount = 6, wallJumpHeight = 0.66f, wallJumpDelaySec = 0.09f,
            goalieSpeed = 9.2f, goalieReactionSec = 0.10f, goalieDiveReach = 2.40f, goaliePatrolSpeed = 3.2f, windX = -4.0f,
            tip = "34.6m! Whip an Outside-Foot / Inside-Foot banana around the 6-man wall.",
        ),
        LevelConfig(
            levelNumber = 43, title = "Juninho 34m Dip", tier = DifficultyTier.ICON,
            ballX = -2.0f, ballZ = 34.0f, wallCount = 6, wallJumpHeight = 0.68f, wallJumpDelaySec = 0.085f,
            goalieSpeed = 9.3f, goalieReactionSec = 0.098f, goalieDiveReach = 2.42f, goaliePatrolSpeed = 3.2f, windX = 3.5f,
            tip = "34m central! Unleash a 100% Laces Elevator Knuckleball.",
        ),
        LevelConfig(
            levelNumber = 44, title = "Stormy Left Wing", tier = DifficultyTier.ICON,
            ballX = -13.5f, ballZ = 30.5f, wallCount = 6, wallJumpHeight = 0.68f, wallJumpDelaySec = 0.085f,
            goalieSpeed = 9.4f, goalieReactionSec = 0.096f, goalieDiveReach = 2.44f, goaliePatrolSpeed = 3.3f, windX = 4.6f,
            tip = "Heavy 4.6 right crosswind — ride the storm into the far side-netting!",
        ),
        LevelConfig(
            levelNumber = 45, title = "Stormy Right Wing", tier = DifficultyTier.ICON,
            ballX = 13.5f, ballZ = 30.5f, wallCount = 6, wallJumpHeight = 0.68f, wallJumpDelaySec = 0.085f,
            goalieSpeed = 9.5f, goalieReactionSec = 0.095f, goalieDiveReach = 2.46f, goaliePatrolSpeed = 3.3f, windX = -4.6f,
            tip = "Heavy 4.6 left crosswind — bend it around all 6 defenders.",
        ),
        LevelConfig(
            levelNumber = 46, title = "35-Meter Thunder", tier = DifficultyTier.ICON,
            ballX = 4.0f, ballZ = 34.8f, wallCount = 6, wallJumpHeight = 0.70f, wallJumpDelaySec = 0.08f,
            goalieSpeed = 9.6f, goalieReactionSec = 0.094f, goalieDiveReach = 2.48f, goaliePatrolSpeed = 3.4f, windX = 4.2f,
            tip = "35m! Maximum power + exact corner elevation.",
        ),
        LevelConfig(
            levelNumber = 47, title = "Headwind Knuckle", tier = DifficultyTier.ICON,
            ballX = -6.5f, ballZ = 34.5f, wallCount = 6, wallJumpHeight = 0.70f, wallJumpDelaySec = 0.08f,
            goalieSpeed = 9.7f, goalieReactionSec = 0.092f, goalieDiveReach = 2.50f, goaliePatrolSpeed = 3.4f, windX = -4.8f,
            tip = "4.8 left crosswind fights your angle — aim well right of target.",
        ),
        LevelConfig(
            levelNumber = 48, title = "Impossible Angle", tier = DifficultyTier.ICON,
            ballX = 14.2f, ballZ = 31.8f, wallCount = 6, wallJumpHeight = 0.70f, wallJumpDelaySec = 0.08f,
            goalieSpeed = 9.8f, goalieReactionSec = 0.090f, goalieDiveReach = 2.52f, goaliePatrolSpeed = 3.5f, windX = -5.0f,
            tip = "34.8m from the far wing — Precision Mode shines here!",
        ),
        LevelConfig(
            levelNumber = 49, title = "36-Meter Mirage", tier = DifficultyTier.ICON,
            ballX = -8.2f, ballZ = 35.2f, wallCount = 6, wallJumpHeight = 0.72f, wallJumpDelaySec = 0.08f,
            goalieSpeed = 9.9f, goalieReactionSec = 0.088f, goalieDiveReach = 2.54f, goaliePatrolSpeed = 3.5f, windX = 5.0f,
            tip = "36.1m! One step away from the Ballon d'Or Final.",
        ),
        LevelConfig(
            levelNumber = 50, title = "Ballon d'Or Final", tier = DifficultyTier.ICON,
            ballX = 7.5f, ballZ = 35.8f, wallCount = 6, wallJumpHeight = 0.74f, wallJumpDelaySec = 0.08f,
            goalieSpeed = 10.0f, goalieReactionSec = 0.085f, goalieDiveReach = 2.56f, goaliePatrolSpeed = 3.6f, windX = -5.2f,
            tip = "36.6m · 6-man wall · 5.2 wind. Deliver a strike for the ages!",
        ),
    )

    fun getLevel(levelNumber: Int): LevelConfig {
        val clamped = levelNumber.coerceIn(1, TOTAL_LEVELS)
        return levels[clamped - 1]
    }
}
