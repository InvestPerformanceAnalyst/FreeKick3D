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

        val slowKick = SwipeAnalyzer.analyze(slowSamples, 1080f, 2400f, 3f, 0f, 18f)
        val fastKick = SwipeAnalyzer.analyze(fastSamples, 1080f, 2400f, 3f, 0f, 18f)

        assertNotNull(slowKick)
        assertNotNull(fastKick)
        assertTrue(fastKick!!.speedKmh > slowKick!!.speedKmh + 15f)
        // Forward velocity toward goal is negative Z
        assertTrue(fastKick.velocityZ < -15f)
        assertTrue(fastKick.velocityY > 3f)
    }

    @Test
    fun swipeAnalyzer_curvedSwipesGenerateCorrectMagnusCurveDirection() {
        // Right-bulging ')' arc -> finger hooks LEFT -> positive spinY -> Magnus force bends LEFT (-X)
        val leftCurlSamples = listOf(
            SwipeSample(540f, 1700f, 0L),
            SwipeSample(680f, 1300f, 100L),
            SwipeSample(540f, 900f, 200L),
        )
        val leftKick = SwipeAnalyzer.analyze(leftCurlSamples, 1080f, 2400f, 3f, 0f, 20f)!!
        assertTrue("Expected positive spinY for left curl, got ${leftKick.spinY}", leftKick.spinY > 15f)
        val leftAero = SwipeAnalyzer.computeAerodynamicForce(
            0f, 5f, -25f, leftKick.spinX, leftKick.spinY, leftKick.spinZ
        )
        assertTrue("Magnus force should bend ball LEFT (-X), got ${leftAero[0]}", leftAero[0] < -0.5f)

        // Left-bulging '(' arc -> finger hooks RIGHT -> negative spinY -> Magnus force bends RIGHT (+X)
        val rightCurlSamples = listOf(
            SwipeSample(540f, 1700f, 0L),
            SwipeSample(400f, 1300f, 100L),
            SwipeSample(540f, 900f, 200L),
        )
        val rightKick = SwipeAnalyzer.analyze(rightCurlSamples, 1080f, 2400f, 3f, 0f, 20f)!!
        assertTrue("Expected negative spinY for right curl, got ${rightKick.spinY}", rightKick.spinY < -15f)
        val rightAero = SwipeAnalyzer.computeAerodynamicForce(
            0f, 5f, -25f, rightKick.spinX, rightKick.spinY, rightKick.spinZ
        )
        assertTrue("Magnus force should bend ball RIGHT (+X), got ${rightAero[0]}", rightAero[0] > 0.5f)

        // Topspin dip check: spinX < 0 creates downward Magnus force (-Y)
        assertTrue("Expected topspin spinX < 0", leftKick.spinX < -5f)
        assertTrue("Topspin + drag should create net downward Y force", leftAero[1] < -0.3f)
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

        // Unlimited retries before scoring
        repeat(7) { save.recordAttempt() }
        assertEquals(7, save.totalAttempts)

        // Score 3 stars on Level 1 -> unlocks Level 2
        save.recordGoal(1, 3)
        assertEquals(2, save.highestUnlockedLevel)
        assertTrue(save.isLevelUnlocked(2))
        assertEquals(3, save.getStars(1))

        // Replay Level 1 with 1 star -> preserves best 3 stars!
        save.currentLevel = 1
        save.recordGoal(1, 1)
        assertEquals(3, save.getStars(1))
        assertEquals(2, save.highestUnlockedLevel)
        assertEquals(1, save.currentLevel)
    }
}
