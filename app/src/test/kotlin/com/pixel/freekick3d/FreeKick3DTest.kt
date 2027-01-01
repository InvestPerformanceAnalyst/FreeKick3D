package com.pixel.freekick3d

import com.pixel.freekick3d.game.DifficultyTier
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.SaveStorage
import com.pixel.freekick3d.game.ShotStyle
import com.pixel.freekick3d.game.SwipeAnalyzer
import com.pixel.freekick3d.game.SwipeSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FreeKick3DTest {

    private class InMemorySaveStorage : SaveStorage {
        private val ints = mutableMapOf<String, Int>()
        private val bools = mutableMapOf<String, Boolean>()
        override fun getInt(key: String, defaultValue: Int) = ints[key] ?: defaultValue
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = bools[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
    }

    @Test
    fun levels_have30ProgressiveStagesWithFirst10Easy() {
        assertEquals(30, LevelRepository.levels.size)
        val first10 = LevelRepository.levels.take(10)
        assertTrue(first10.all { it.tier == DifficultyTier.EASY })
        assertTrue(first10.all { it.wallCount <= 3 })
        assertTrue(first10.all { it.goalieSpeed <= 3.5f })
        assertEquals(0, LevelRepository.getLevel(1).wallCount)

        val last10 = LevelRepository.levels.takeLast(10)
        assertTrue(last10.all { it.tier == DifficultyTier.HARD })
        assertTrue(last10.all { it.wallCount == 5 })
    }

    @Test
    fun swipeAnalyzer_mediumStraightSwipeHasZeroSidespinAndFliesStraight() {
        val straightSamples = listOf(
            SwipeSample(540f, 1700f, 0L),
            SwipeSample(542f, 1400f, 110L),
            SwipeSample(539f, 1100f, 220L),
            SwipeSample(541f, 800f, 330L),
        )
        val kick = SwipeAnalyzer.analyze(straightSamples, 1080f, 2400f, 3f, 0f, 18f)!!
        assertEquals(ShotStyle.STRAIGHT, kick.shotStyle)
        assertEquals(0f, kick.curlNormalized, 1e-4f)
        assertEquals(0f, kick.spinY, 1e-4f)
        val aero = SwipeAnalyzer.computeAerodynamicForce(0f, 5f, -25f, kick.spinX, kick.spinY, kick.spinZ)
        assertEquals(0f, aero[0], 1e-4f)
    }

    @Test
    fun swipeAnalyzer_fastStraightFlickTriggersCristianoElevatorKnuckleball() {
        // Fast, dead-straight upward flick (~2200 dp/s) -> Elevator Knuckleball!
        val fastStraight = listOf(
            SwipeSample(540f, 1800f, 0L),
            SwipeSample(541f, 1450f, 45L),
            SwipeSample(539f, 1100f, 90L),
            SwipeSample(540f, 750f, 135L),
        )
        val kick = SwipeAnalyzer.analyze(fastStraight, 1080f, 2400f, 3f, 0f, 24f)!!
        assertEquals(ShotStyle.ELEVATOR_KNUCKLE, kick.shotStyle)
        assertTrue("Expected knuckleIntensity > 0.35, got ${kick.knuckleIntensity}", kick.knuckleIntensity > 0.35f)
        assertEquals("Elevator knuckleball should have zero sidespin", 0f, kick.spinY, 1e-4f)
        assertTrue("Elevator knuckleball should have very low RPM (<100), got ${kick.spinRpm}", kick.spinRpm < 100f)
        assertTrue("Elevator knuckleball should launch fast (>110 km/h), got ${kick.speedKmh}", kick.speedKmh > 110f)

        // Verify sharp late downward elevator drop past midpoint (progress = 0.78)
        val aeroLate = SwipeAnalyzer.computeAerodynamicForce(
            vx = kick.velocityX, vy = -1f, vz = kick.velocityZ,
            wx = kick.spinX, wy = kick.spinY, wz = kick.spinZ,
            knuckleIntensity = kick.knuckleIntensity,
            flightTimeSec = 0.65f,
            flightProgress01 = 0.78f,
            knuckleSeed = kick.knuckleSeed,
        )
        assertTrue("Expected sharp downward elevator plunge (Fy < -3.0N), got ${aeroLate[1]}N", aeroLate[1] < -3.0f)
    }

    @Test
    fun swipeAnalyzer_cShapeCurveIsRealisticAndScalesWithCurveSpeed() {
        val slowC = listOf(
            SwipeSample(620f, 1700f, 0L),
            SwipeSample(490f, 1500f, 150L),
            SwipeSample(430f, 1300f, 300L),
            SwipeSample(490f, 1100f, 450L),
            SwipeSample(620f, 900f, 600L),
        )
        val fastC = listOf(
            SwipeSample(620f, 1700f, 0L),
            SwipeSample(490f, 1500f, 40L),
            SwipeSample(430f, 1300f, 80L),
            SwipeSample(490f, 1100f, 120L),
            SwipeSample(620f, 900f, 160L),
        )

        val slowKick = SwipeAnalyzer.analyze(slowC, 1080f, 2400f, 3f, 0f, 20f)!!
        val fastKick = SwipeAnalyzer.analyze(fastC, 1080f, 2400f, 3f, 0f, 20f)!!

        assertEquals(ShotStyle.CURVE_RIGHT, slowKick.shotStyle)
        assertEquals(ShotStyle.CURVE_RIGHT, fastKick.shotStyle)
        assertTrue("Faster C should spin faster than slow C", fastKick.spinY < slowKick.spinY - 10f)

        val aero = SwipeAnalyzer.computeAerodynamicForce(
            fastKick.velocityX, fastKick.velocityY, fastKick.velocityZ,
            fastKick.spinX, fastKick.spinY, fastKick.spinZ,
        )
        // Realistic FIFA match-ball lateral Magnus force: strong enough to bend ~1.5-2.3m, not an exaggerated boomerang!
        assertTrue("Expected realistic RIGHT (+X) Magnus force between 2.5N and 7.2N, got ${aero[0]}N", aero[0] in 2.5f..7.2f)
    }

    @Test
    fun swipeAnalyzer_reverseCCurveProducesRealisticLeftBend() {
        val reverseC = listOf(
            SwipeSample(460f, 1700f, 0L),
            SwipeSample(590f, 1500f, 45L),
            SwipeSample(650f, 1300f, 90L),
            SwipeSample(590f, 1100f, 135L),
            SwipeSample(460f, 900f, 180L),
        )
        val kick = SwipeAnalyzer.analyze(reverseC, 1080f, 2400f, 3f, 0f, 20f)!!
        assertEquals(ShotStyle.CURVE_LEFT, kick.shotStyle)
        assertTrue("Expected positive spinY for ')' curve, got ${kick.spinY}", kick.spinY > 20f)

        val aero = SwipeAnalyzer.computeAerodynamicForce(
            kick.velocityX, kick.velocityY, kick.velocityZ,
            kick.spinX, kick.spinY, kick.spinZ,
        )
        assertTrue("Expected realistic LEFT (-X) Magnus force between -7.2N and -2.5N, got ${aero[0]}N", aero[0] in -7.2f..-2.5f)
    }

    @Test
    fun swipeAnalyzer_ballSpeedIsHighlySensitiveToSwipeSpeed() {
        val slowSwipe = listOf(
            SwipeSample(540f, 1600f, 0L),
            SwipeSample(540f, 1250f, 380L),
            SwipeSample(540f, 900f, 760L),
        )
        val fastSwipe = listOf(
            SwipeSample(540f, 1600f, 0L),
            SwipeSample(540f, 1250f, 60L),
            SwipeSample(540f, 900f, 120L),
        )
        val slowKick = SwipeAnalyzer.analyze(slowSwipe, 1080f, 2400f, 3f, 0f, 18f)!!
        val fastKick = SwipeAnalyzer.analyze(fastSwipe, 1080f, 2400f, 3f, 0f, 18f)!!
        assertTrue("Expected wide speed difference (>40 km/h), got slow=${slowKick.speedKmh} fast=${fastKick.speedKmh}", fastKick.speedKmh - slowKick.speedKmh > 40f)
    }

    @Test
    fun swipeAnalyzer_ignoresShortTap() {
        val tap = listOf(
            SwipeSample(540f, 1500f, 0L),
            SwipeSample(542f, 1480f, 40L),
        )
        assertNull(SwipeAnalyzer.analyze(tap, 1080f, 2400f, 3f, 0f, 16f))
    }

    @Test
    fun saveManager_persistsProgressUnlocksAndAllowsReplay() {
        val storage = InMemorySaveStorage()
        val save = GameSaveManager(storage)
        save.recordGoal(1, 3)
        assertEquals(2, save.highestUnlockedLevel)
        assertTrue(save.isLevelUnlocked(2))
        save.currentLevel = 1
        save.recordGoal(1, 1)
        assertEquals(3, save.getStars(1))
        assertTrue(abs(save.totalGoals - 2) == 0)
    }
}
