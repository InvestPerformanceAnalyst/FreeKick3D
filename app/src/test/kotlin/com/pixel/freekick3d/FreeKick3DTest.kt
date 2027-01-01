package com.pixel.freekick3d

import com.pixel.freekick3d.game.DifficultyTier
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.SaveStorage
import com.pixel.freekick3d.game.SwipeAnalyzer
import com.pixel.freekick3d.game.SwipeSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertTrue(LevelRepository.getLevel(30).distanceMeters > LevelRepository.getLevel(1).distanceMeters + 12f)
        assertTrue(LevelRepository.getLevel(30).goalieSpeed > LevelRepository.getLevel(1).goalieSpeed * 4f)
    }

    @Test
    fun swipeAnalyzer_straightSwipeHasZeroSidespinAndFliesStraight() {
        val straightSamples = listOf(
            SwipeSample(540f, 1700f, 0L),
            SwipeSample(542f, 1400f, 60L),
            SwipeSample(539f, 1100f, 120L),
            SwipeSample(541f, 800f, 180L),
        )
        val kick = SwipeAnalyzer.analyze(straightSamples, 1080f, 2400f, 3f, 0f, 18f)!!
        assertEquals("Straight swipe should have zero curl", 0f, kick.curlNormalized, 1e-4f)
        assertEquals("Straight swipe should have zero sidespin", 0f, kick.spinY, 1e-4f)
        val aero = SwipeAnalyzer.computeAerodynamicForce(0f, 5f, -25f, kick.spinX, kick.spinY, kick.spinZ)
        assertEquals("Straight swipe should experience zero lateral Magnus force", 0f, aero[0], 1e-4f)
    }

    @Test
    fun swipeAnalyzer_cShapeCurveProducesStrongRightBendAndScalesWithCurveSpeed() {
        // Drawing a 'C' upward: starts right, bulges LEFT in middle, hooks back RIGHT at top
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

        // Both C-curves should produce negative spinY (curving RIGHT +X)
        assertTrue("Expected negative spinY for 'C' curve, got ${slowKick.spinY}", slowKick.spinY < -20f)
        assertTrue("Expected stronger spinY on faster 'C' curve", fastKick.spinY < slowKick.spinY - 12f)
        assertTrue("Fast C-curve should launch slightly LEFT (-X) before bending RIGHT", fastKick.velocityX < -2.0f)

        // Verify strong realistic Magnus lateral force (> 6 N -> ~15+ m/s^2 lateral acceleration!)
        val aero = SwipeAnalyzer.computeAerodynamicForce(
            fastKick.velocityX, fastKick.velocityY, fastKick.velocityZ,
            fastKick.spinX, fastKick.spinY, fastKick.spinZ,
        )
        assertTrue("Fast 'C' curve must produce strong RIGHT (+X) Magnus force, got ${aero[0]}N", aero[0] > 6.0f)
    }

    @Test
    fun swipeAnalyzer_reverseCCurveProducesStrongLeftBend() {
        // Drawing a ')' reverse-C upward: bulges RIGHT, hooks back LEFT at top
        val reverseC = listOf(
            SwipeSample(460f, 1700f, 0L),
            SwipeSample(590f, 1500f, 45L),
            SwipeSample(650f, 1300f, 90L),
            SwipeSample(590f, 1100f, 135L),
            SwipeSample(460f, 900f, 180L),
        )
        val kick = SwipeAnalyzer.analyze(reverseC, 1080f, 2400f, 3f, 0f, 20f)!!
        assertTrue("Expected positive spinY for ')' curve, got ${kick.spinY}", kick.spinY > 35f)
        assertTrue("Reverse-C should launch slightly RIGHT (+X) before bending LEFT", kick.velocityX > 2.0f)

        val aero = SwipeAnalyzer.computeAerodynamicForce(
            kick.velocityX, kick.velocityY, kick.velocityZ,
            kick.spinX, kick.spinY, kick.spinZ,
        )
        assertTrue("Reverse-C must produce strong LEFT (-X) Magnus force, got ${aero[0]}N", aero[0] < -6.0f)
    }

    @Test
    fun swipeAnalyzer_fasterSwipeProducesHigherBallSpeed() {
        val slowSamples = listOf(
            SwipeSample(540f, 1600f, 0L),
            SwipeSample(540f, 1250f, 350L),
            SwipeSample(540f, 900f, 700L),
        )
        val fastSamples = listOf(
            SwipeSample(540f, 1600f, 0L),
            SwipeSample(540f, 1250f, 75L),
            SwipeSample(540f, 900f, 150L),
        )
        val slowKick = SwipeAnalyzer.analyze(slowSamples, 1080f, 2400f, 3f, 0f, 18f)!!
        val fastKick = SwipeAnalyzer.analyze(fastSamples, 1080f, 2400f, 3f, 0f, 18f)!!
        assertTrue(fastKick.speedKmh > slowKick.speedKmh + 15f)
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

        assertEquals(1, save.highestUnlockedLevel)
        assertTrue(save.isLevelUnlocked(1))
        assertFalse(save.isLevelUnlocked(2))

        repeat(7) { save.recordAttempt() }
        assertEquals(7, save.totalAttempts)

        save.recordGoal(1, 3)
        assertEquals(2, save.highestUnlockedLevel)
        assertTrue(save.isLevelUnlocked(2))
        assertEquals(3, save.getStars(1))

        save.currentLevel = 1
        save.recordGoal(1, 1)
        assertEquals(3, save.getStars(1))
        assertEquals(2, save.highestUnlockedLevel)
        assertEquals(1, save.currentLevel)
        assertTrue(abs(save.totalGoals - 2) == 0)
    }
}
