package com.pixel.freekick3d

import com.pixel.freekick3d.game.DifficultyTier
import com.pixel.freekick3d.game.FootPart
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.PrecisionKickCalculator
import com.pixel.freekick3d.game.PrecisionShotInput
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
    fun levels_have50ProgressiveStagesWithFirst10EasyAndIconFinale() {
        assertEquals(50, LevelRepository.levels.size)
        assertEquals(50, LevelRepository.TOTAL_LEVELS)

        val first10 = LevelRepository.levels.take(10)
        assertTrue(first10.all { it.tier == DifficultyTier.EASY })
        assertTrue(first10.all { it.wallCount <= 3 })
        assertTrue(first10.all { it.goalieSpeed <= 3.5f })
        assertEquals(0, LevelRepository.getLevel(1).wallCount)

        val worldClass = LevelRepository.levels.subList(30, 40)
        assertTrue(worldClass.all { it.tier == DifficultyTier.WORLD_CLASS })

        val icon = LevelRepository.levels.subList(40, 50)
        assertTrue(icon.all { it.tier == DifficultyTier.ICON })
        assertTrue(icon.all { it.wallCount == 6 })
        assertTrue(LevelRepository.getLevel(50).distanceMeters > 35f)
    }

    @Test
    fun precisionCalculator_strikePointAndFootPartControlSpinLoftAndKnuckleball() {
        // 1. Inside foot hitting RIGHT of ball -> positive spinY -> curves LEFT (-X)
        val insideRightHit = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0.75f, hitY = -0.1f, aimDeg = 6f, power01 = 0.80f, footPart = FootPart.INSIDE),
            ballX = 0f, ballZ = 22f,
        )
        assertEquals(ShotStyle.CURVE_LEFT, insideRightHit.shotStyle)
        assertTrue("Hitting right of ball must spin CCW (spinY > 0)", insideRightHit.spinY > 25f)

        // 2. Outside foot hitting LEFT of ball -> negative spinY -> curves RIGHT (+X)
        val outsideLeftHit = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = -0.75f, hitY = -0.1f, aimDeg = -6f, power01 = 0.80f, footPart = FootPart.OUTSIDE),
            ballX = 0f, ballZ = 22f,
        )
        assertEquals(ShotStyle.CURVE_RIGHT, outsideLeftHit.shotStyle)
        assertTrue("Hitting left of ball must spin CW (spinY < 0)", outsideLeftHit.spinY < -25f)

        // 3. Hitting low on ball launches higher than hitting high on ball
        val lowHit = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0f, hitY = -0.75f, aimDeg = 0f, power01 = 0.70f, footPart = FootPart.INSIDE),
            ballX = 0f, ballZ = 20f,
        )
        val highHit = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0f, hitY = 0.65f, aimDeg = 0f, power01 = 0.70f, footPart = FootPart.INSIDE),
            ballX = 0f, ballZ = 20f,
        )
        assertTrue("Low strike must loft higher than high strike", lowHit.velocityY > highHit.velocityY + 3f)
        assertTrue("High strike must generate stronger topspin", highHit.spinX < lowHit.spinX - 10f)

        // 4. Laces dead-center at high power -> Cristiano Elevator Knuckleball & higher speed than Inside!
        val lacesKnuckle = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0f, hitY = -0.05f, aimDeg = 0f, power01 = 0.92f, footPart = FootPart.LACES),
            ballX = 0f, ballZ = 26f,
        )
        assertEquals(ShotStyle.ELEVATOR_KNUCKLE, lacesKnuckle.shotStyle)
        assertEquals(0f, lacesKnuckle.spinY, 1e-4f)
        assertTrue("Laces power must beat Inside power", lacesKnuckle.speedKmh > insideRightHit.speedKmh + 10f)

        // 5. Toe/Chip launches higher loft than Laces at same strike point
        val chip = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0f, hitY = -0.2f, aimDeg = 0f, power01 = 0.65f, footPart = FootPart.CHIP),
            ballX = 0f, ballZ = 20f,
        )
        val lacesFlat = PrecisionKickCalculator.compute(
            PrecisionShotInput(hitX = 0f, hitY = -0.2f, aimDeg = 0f, power01 = 0.65f, footPart = FootPart.LACES),
            ballX = 0f, ballZ = 20f,
        )
        assertTrue("Chip must launch at higher angle than Laces", (chip.velocityY / chip.speedMetersPerSec) > (lacesFlat.velocityY / lacesFlat.speedMetersPerSec))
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
    }

    @Test
    fun swipeAnalyzer_fastStraightFlickTriggersCristianoElevatorKnuckleball() {
        val fastStraight = listOf(
            SwipeSample(540f, 1800f, 0L),
            SwipeSample(541f, 1450f, 45L),
            SwipeSample(539f, 1100f, 90L),
            SwipeSample(540f, 750f, 135L),
        )
        val kick = SwipeAnalyzer.analyze(fastStraight, 1080f, 2400f, 3f, 0f, 24f)!!
        assertEquals(ShotStyle.ELEVATOR_KNUCKLE, kick.shotStyle)
        assertTrue(kick.knuckleIntensity > 0.35f)
        assertTrue(kick.spinRpm < 100f)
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
        assertEquals(ShotStyle.CURVE_RIGHT, fastKick.shotStyle)
        assertTrue(fastKick.spinY < slowKick.spinY - 10f)
        val aero = SwipeAnalyzer.computeAerodynamicForce(
            fastKick.velocityX, fastKick.velocityY, fastKick.velocityZ,
            fastKick.spinX, fastKick.spinY, fastKick.spinZ,
        )
        assertTrue(aero[0] in 2.5f..7.2f)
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
    fun saveManager_persistsUpTo50LevelsAndAllowsReplay() {
        val storage = InMemorySaveStorage()
        val save = GameSaveManager(storage)
        for (lvl in 1..49) {
            save.recordGoal(lvl, 2)
        }
        assertEquals(50, save.highestUnlockedLevel)
        assertTrue(save.isLevelUnlocked(50))
        save.recordGoal(50, 3)
        assertEquals(50, save.highestUnlockedLevel)
        assertEquals(3, save.getStars(50))
        save.currentLevel = 12
        assertEquals(12, save.currentLevel)
        assertFalse(save.isLevelUnlocked(51))
        assertTrue(abs(save.totalGoals - 50) == 0)
    }
}
