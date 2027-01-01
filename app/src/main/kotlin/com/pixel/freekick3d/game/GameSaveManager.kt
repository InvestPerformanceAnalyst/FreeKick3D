package com.pixel.freekick3d.game

import android.content.Context

interface SaveStorage {
    fun getInt(key: String, defaultValue: Int): Int
    fun putInt(key: String, value: Int)
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

class SharedPrefsSaveStorage(context: Context) : SaveStorage {
    private val prefs = context.applicationContext.getSharedPreferences(
        "freekick3d_save_v1",
        Context.MODE_PRIVATE,
    )

    override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)
    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }
}

class GameSaveManager(private val storage: SaveStorage) {
    var highestUnlockedLevel: Int
        get() = storage.getInt(KEY_HIGHEST_UNLOCKED, 1).coerceIn(1, LevelRepository.TOTAL_LEVELS)
        private set(value) = storage.putInt(KEY_HIGHEST_UNLOCKED, value.coerceIn(1, LevelRepository.TOTAL_LEVELS))

    var currentLevel: Int
        get() = storage.getInt(KEY_CURRENT_LEVEL, 1).coerceIn(1, highestUnlockedLevel)
        set(value) {
            val clamped = value.coerceIn(1, highestUnlockedLevel)
            storage.putInt(KEY_CURRENT_LEVEL, clamped)
        }

    var soundEnabled: Boolean
        get() = storage.getBoolean(KEY_SOUND_ENABLED, true)
        set(value) = storage.putBoolean(KEY_SOUND_ENABLED, value)

    val totalGoals: Int
        get() = storage.getInt(KEY_TOTAL_GOALS, 0)

    val totalAttempts: Int
        get() = storage.getInt(KEY_TOTAL_ATTEMPTS, 0)

    fun isLevelUnlocked(levelNumber: Int): Boolean = levelNumber in 1..highestUnlockedLevel

    fun getStars(levelNumber: Int): Int =
        storage.getInt("stars_level_$levelNumber", 0).coerceIn(0, 3)

    fun getTotalStars(): Int =
        (1..LevelRepository.TOTAL_LEVELS).sumOf { getStars(it) }

    fun recordAttempt() {
        storage.putInt(KEY_TOTAL_ATTEMPTS, totalAttempts + 1)
    }

    fun recordGoal(levelNumber: Int, starsEarned: Int) {
        storage.putInt(KEY_TOTAL_GOALS, totalGoals + 1)
        val clampedStars = starsEarned.coerceIn(1, 3)
        if (clampedStars > getStars(levelNumber)) {
            storage.putInt("stars_level_$levelNumber", clampedStars)
        }
        if (levelNumber >= highestUnlockedLevel && levelNumber < LevelRepository.TOTAL_LEVELS) {
            highestUnlockedLevel = levelNumber + 1
        }
    }

    companion object {
        private const val KEY_HIGHEST_UNLOCKED = "highest_unlocked_level"
        private const val KEY_CURRENT_LEVEL = "current_level"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_TOTAL_GOALS = "total_goals"
        private const val KEY_TOTAL_ATTEMPTS = "total_attempts"
    }
}
