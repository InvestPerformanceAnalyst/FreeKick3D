package com.pixel.freekick3d

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.pixel.freekick3d.audio.SoundEffectsManager
import com.pixel.freekick3d.game.DifficultyTier
import com.pixel.freekick3d.game.GameSaveManager
import com.pixel.freekick3d.game.KickParameters
import com.pixel.freekick3d.game.LevelConfig
import com.pixel.freekick3d.game.LevelRepository
import com.pixel.freekick3d.game.SharedPrefsSaveStorage
import com.pixel.freekick3d.game.ShotStyle
import com.pixel.freekick3d.physics.ShotDetails
import com.pixel.freekick3d.physics.ShotOutcome
import com.pixel.freekick3d.render.FreeKick3DGame
import com.pixel.freekick3d.render.GameHudCallbacks
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AndroidApplication(), GameHudCallbacks {

    private lateinit var saveManager: GameSaveManager
    private lateinit var soundManager: SoundEffectsManager
    private lateinit var game: FreeKick3DGame

    private lateinit var levelTitleText: TextView
    private lateinit var levelMetaText: TextView
    private lateinit var tierBadgeText: TextView
    private lateinit var tipPillText: TextView
    private lateinit var telemetryPillText: TextView
    private lateinit var slowMoBadgeText: TextView
    private lateinit var soundButton: TextView
    private lateinit var quickRetryButton: TextView

    private lateinit var resultCard: LinearLayout
    private lateinit var resultHeadline: TextView
    private lateinit var resultSubline: TextView
    private lateinit var resultStarsText: TextView
    private lateinit var shotDetailsGrid: GridLayout
    private lateinit var slowMoReplayBtn: TextView
    private lateinit var primaryActionBtn: TextView
    private lateinit var secondaryActionBtn: TextView

    private lateinit var levelSelectOverlay: FrameLayout
    private lateinit var levelGrid: GridLayout
    private lateinit var levelStatsSummary: TextView

    private var currentLevelConfig: LevelConfig = LevelRepository.getLevel(1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        saveManager = GameSaveManager(SharedPrefsSaveStorage(this))
        soundManager = SoundEffectsManager(this).apply {
            enabled = saveManager.soundEnabled
        }

        val density = resources.displayMetrics.density
        game = FreeKick3DGame(
            saveManager = saveManager,
            soundManager = soundManager,
            hudCallbacks = this,
            screenDensity = density,
        )

        val gdxConfig = AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            useGyroscope = false
            numSamples = 2
            r = 8; g = 8; b = 8; a = 8
            depth = 24
        }

        val root = FrameLayout(this)
        val gameView = initializeForView(game, gdxConfig)
        root.addView(
            gameView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        buildHudOverlay(root)
        buildLevelSelectOverlay(root)

        setContentView(root)
    }

    override fun onPause() {
        soundManager.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        soundManager.onResume()
    }

    override fun onDestroy() {
        soundManager.release()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun pillBg(color: Int, cornerDp: Int = 16, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(cornerDp).toFloat()
            setColor(color)
            if (strokeDp > 0) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    private fun buildHudOverlay(root: FrameLayout) {
        val topContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(38), dp(14), dp(8))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.argb(188, 12, 18, 30), cornerDp = 16, strokeColor = Color.argb(90, 255, 255, 255), strokeDp = 1)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val titleLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        levelTitleText = TextView(this).apply {
            text = "LVL 1 · Open Target"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        tierBadgeText = TextView(this).apply {
            text = "Beginner"
            setTextColor(Color.WHITE)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(Color.rgb(16, 150, 95), cornerDp = 8)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        titleLine.addView(levelTitleText)
        titleLine.addView(
            tierBadgeText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            },
        )

        levelMetaText = TextView(this).apply {
            text = "15.0m · No Wall"
            setTextColor(Color.argb(215, 210, 224, 240))
            textSize = 11.5f
        }
        infoCard.addView(titleLine)
        infoCard.addView(levelMetaText)

        topRow.addView(
            infoCard,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )

        val levelsBtn = TextView(this).apply {
            text = "Levels"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(200, 16, 122, 108), cornerDp = 14, strokeColor = Color.argb(120, 130, 255, 235), strokeDp = 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { openLevelSelector() }
        }
        soundButton = TextView(this).apply {
            text = if (saveManager.soundEnabled) "SFX ON" else "MUTE"
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(185, 20, 28, 44), cornerDp = 14, strokeColor = Color.argb(90, 255, 255, 255), strokeDp = 1)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                val next = !saveManager.soundEnabled
                saveManager.soundEnabled = next
                soundManager.enabled = next
                text = if (next) "SFX ON" else "MUTE"
            }
        }

        topRow.addView(
            levelsBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            },
        )
        topRow.addView(
            soundButton,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6)
            },
        )
        topContainer.addView(topRow)

        tipPillText = TextView(this).apply {
            text = "Draw a C-arc to curve the ball, or swipe straight!"
            setTextColor(Color.argb(240, 235, 248, 255))
            textSize = 12f
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(150, 10, 18, 30), cornerDp = 12)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        topContainer.addView(
            tipPillText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )

        telemetryPillText = TextView(this).apply {
            visibility = View.GONE
            setTextColor(Color.rgb(125, 245, 255))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(195, 8, 16, 28), cornerDp = 12, strokeColor = Color.argb(120, 60, 230, 255), strokeDp = 1)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        topContainer.addView(
            telemetryPillText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )

        // TV Broadcast Slow-Mo Live Indicator Badge
        slowMoBadgeText = TextView(this).apply {
            visibility = View.GONE
            text = "●  SLOW-MO REPLAY  ·  0.28×"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(220, 195, 32, 48), cornerDp = 12, strokeColor = Color.argb(180, 255, 210, 120), strokeDp = 1)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        topContainer.addView(
            slowMoBadgeText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )

        root.addView(
            topContainer,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP),
        )

        quickRetryButton = TextView(this).apply {
            text = "Reset Ball"
            visibility = View.GONE
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(Color.argb(185, 24, 34, 52), cornerDp = 14, strokeColor = Color.argb(100, 255, 255, 255), strokeDp = 1)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setOnClickListener {
                hideResultCard()
                game.requestRetry()
            }
        }
        root.addView(
            quickRetryButton,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(26))
            },
        )

        // === POST-SHOT RESULT & SLOW-MO DETAILS CARD ===
        resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            background = pillBg(Color.argb(228, 10, 16, 28), cornerDp = 22, strokeColor = Color.argb(140, 255, 255, 255), strokeDp = 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        resultHeadline = TextView(this).apply {
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        resultStarsText = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.rgb(255, 210, 50))
            gravity = Gravity.CENTER
        }
        headerRow.addView(resultHeadline)
        headerRow.addView(
            resultStarsText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            },
        )

        resultSubline = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.argb(215, 200, 218, 238))
            gravity = Gravity.CENTER
        }

        // 3x2 Shot Details Breakdown Grid (shown on goal / slow-mo recap!)
        shotDetailsGrid = GridLayout(this).apply {
            columnCount = 3
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(8))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        slowMoReplayBtn = TextView(this).apply {
            text = "Slow-Mo ↻"
            visibility = View.GONE
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(255, 224, 120))
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(225, 58, 38, 18), cornerDp = 13, strokeColor = Color.argb(150, 255, 200, 70), strokeDp = 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { game.requestReplaySlowMo() }
        }
        secondaryActionBtn = TextView(this).apply {
            text = "Replay"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(220, 44, 56, 78), cornerDp = 13)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        primaryActionBtn = TextView(this).apply {
            text = "Try Again"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = pillBg(Color.rgb(16, 165, 115), cornerDp = 13)
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }

        btnRow.addView(
            slowMoReplayBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            },
        )
        btnRow.addView(
            secondaryActionBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            },
        )
        btnRow.addView(primaryActionBtn)

        resultCard.addView(headerRow)
        resultCard.addView(
            resultSubline,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            },
        )
        resultCard.addView(
            shotDetailsGrid,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        resultCard.addView(
            btnRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            },
        )

        root.addView(
            resultCard,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(dp(14), dp(10), dp(14), dp(24))
            },
        )
    }

    private fun populateShotDetailsGrid(details: ShotDetails) {
        shotDetailsGrid.removeAllViews()
        val bendText = if (details.lateralBendMeters >= 0.25f) {
            String.format(Locale.US, "%.1fm", details.lateralBendMeters)
        } else {
            "Straight"
        }
        val items = listOf(
            "SPEED" to String.format(Locale.US, "%.0f km/h", details.speedKmh),
            "SPIN" to String.format(Locale.US, "%.0f RPM", details.spinRpm),
            "CURVE BEND" to bendText,
            "APEX HEIGHT" to String.format(Locale.US, "%.1fm", details.apexHeightMeters),
            "DISTANCE" to String.format(Locale.US, "%.1fm", details.distanceMeters),
            "FLIGHT TIME" to String.format(Locale.US, "%.2fs", details.flightTimeSec),
        )

        for ((label, value) in items) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = pillBg(Color.argb(170, 20, 30, 48), cornerDp = 10, strokeColor = Color.argb(55, 130, 210, 255), strokeDp = 1)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            val labelTv = TextView(this).apply {
                text = label
                textSize = 9.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.argb(190, 150, 185, 220))
                gravity = Gravity.CENTER
            }
            val valTv = TextView(this).apply {
                text = value
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            cell.addView(labelTv)
            cell.addView(valTv)

            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            shotDetailsGrid.addView(cell, lp)
        }
        shotDetailsGrid.visibility = View.VISIBLE
    }

    private fun buildLevelSelectOverlay(root: FrameLayout) {
        levelSelectOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.argb(225, 8, 13, 24))
            isClickable = true
            isFocusable = true
        }

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(42), dp(16), dp(24))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val headerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = TextView(this).apply {
            text = "Select Level (Save & Replay)"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        levelStatsSummary = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.argb(210, 185, 205, 230))
        }
        headerCol.addView(title)
        headerCol.addView(levelStatsSummary)

        val closeBtn = TextView(this).apply {
            text = "Close"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = pillBg(Color.argb(220, 48, 60, 84), cornerDp = 12)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { closeLevelSelector() }
        }

        headerRow.addView(headerCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(closeBtn)
        sheet.addView(headerRow)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = true }
        levelGrid = GridLayout(this).apply {
            columnCount = 3
            setPadding(0, dp(14), 0, dp(16))
        }
        scroll.addView(levelGrid)
        sheet.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        levelSelectOverlay.addView(
            sheet,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        root.addView(
            levelSelectOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
    }

    private fun openLevelSelector() {
        game.inputLockedByOverlay = true
        levelStatsSummary.text = "Unlocked: ${saveManager.highestUnlockedLevel}/${LevelRepository.TOTAL_LEVELS}  ·  Stars: ${saveManager.getTotalStars()}/${LevelRepository.TOTAL_LEVELS * 3}  ·  Goals: ${saveManager.totalGoals}"
        levelGrid.removeAllViews()

        for (lvl in LevelRepository.levels) {
            val unlocked = saveManager.isLevelUnlocked(lvl.levelNumber)
            val isCurrent = lvl.levelNumber == currentLevelConfig.levelNumber
            val stars = saveManager.getStars(lvl.levelNumber)

            val cellBgColor = when {
                isCurrent -> Color.argb(235, 16, 130, 110)
                unlocked && stars > 0 -> Color.argb(220, 22, 42, 68)
                unlocked -> Color.argb(220, 28, 36, 56)
                else -> Color.argb(145, 22, 26, 36)
            }
            val border = if (isCurrent) Color.rgb(90, 255, 220) else Color.argb(70, 255, 255, 255)

            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = pillBg(cellBgColor, cornerDp = 14, strokeColor = border, strokeDp = if (isCurrent) 2 else 1)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                alpha = if (unlocked) 1f else 0.48f
                isEnabled = unlocked
                setOnClickListener {
                    closeLevelSelector()
                    hideResultCard()
                    game.requestLoadLevel(lvl.levelNumber)
                }
            }

            val numText = TextView(this).apply {
                text = if (unlocked) "LVL ${lvl.levelNumber}" else "LOCKED ${lvl.levelNumber}"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            val starsView = TextView(this).apply {
                text = if (unlocked) "★".repeat(stars) + "☆".repeat(3 - stars) else "🔒"
                textSize = 13f
                setTextColor(if (stars > 0) Color.rgb(255, 210, 55) else Color.argb(170, 180, 195, 215))
                gravity = Gravity.CENTER
            }
            val detail = TextView(this).apply {
                val wallDesc = if (lvl.wallCount == 0) "No wall" else "${lvl.wallCount}-wall"
                text = String.format(Locale.US, "%.0fm · %s", lvl.distanceMeters, wallDesc)
                textSize = 10.5f
                setTextColor(Color.argb(200, 200, 215, 232))
                gravity = Gravity.CENTER
            }

            tile.addView(numText)
            tile.addView(starsView)
            tile.addView(detail)

            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(5), dp(5), dp(5), dp(5))
            }
            levelGrid.addView(tile, params)
        }

        levelSelectOverlay.visibility = View.VISIBLE
    }

    private fun closeLevelSelector() {
        levelSelectOverlay.visibility = View.GONE
        game.inputLockedByOverlay = false
    }

    private fun hideResultCard() {
        resultCard.visibility = View.GONE
        shotDetailsGrid.visibility = View.GONE
        slowMoReplayBtn.visibility = View.GONE
        telemetryPillText.visibility = View.GONE
        slowMoBadgeText.visibility = View.GONE
        quickRetryButton.visibility = View.GONE
    }

    // === GameHudCallbacks ===
    override fun onLevelLoaded(level: LevelConfig, attempts: Int) {
        runOnUiThread {
            currentLevelConfig = level
            levelTitleText.text = "LVL ${level.levelNumber} · ${level.title}"
            tierBadgeText.text = level.tier.label
            val tierColor = when (level.tier) {
                DifficultyTier.EASY -> Color.rgb(16, 152, 98)
                DifficultyTier.MEDIUM -> Color.rgb(212, 138, 18)
                DifficultyTier.HARD -> Color.rgb(198, 42, 62)
            }
            tierBadgeText.background = pillBg(tierColor, cornerDp = 8)

            val wallLabel = when (level.wallCount) {
                0 -> "No Wall"
                1 -> "1-Man Wall"
                else -> "${level.wallCount}-Man Wall"
            }
            val windLabel = when {
                level.windX > 0.2f -> String.format(Locale.US, " · Wind %.1f →", level.windX)
                level.windX < -0.2f -> String.format(Locale.US, " · Wind ← %.1f", abs(level.windX))
                else -> ""
            }
            val tryStr = if (attempts > 0) " · Try #${attempts + 1}" else ""
            levelMetaText.text = String.format(Locale.US, "%.1fm · %s%s%s", level.distanceMeters, wallLabel, windLabel, tryStr)

            tipPillText.text = level.tip
            tipPillText.visibility = View.VISIBLE
            hideResultCard()
        }
    }

    override fun onKickLaunched(kick: KickParameters, attempts: Int) {
        runOnUiThread {
            tipPillText.visibility = View.GONE
            val styleLabel = when (kick.shotStyle) {
                ShotStyle.ELEVATOR_KNUCKLE -> "⚡ Elevator Knuckle"
                ShotStyle.CURVE_LEFT -> "↶ Left Curve"
                ShotStyle.CURVE_RIGHT -> "↷ Right Curve"
                ShotStyle.STRAIGHT -> "↑ Driven Shot"
            }
            telemetryPillText.setTextColor(
                if (kick.shotStyle == ShotStyle.ELEVATOR_KNUCKLE) Color.rgb(235, 130, 255) else Color.rgb(125, 245, 255),
            )
            telemetryPillText.text = String.format(
                Locale.US,
                "%.0f km/h  ·  %.0f RPM  ·  %s",
                kick.speedKmh,
                kick.spinRpm,
                styleLabel,
            )
            telemetryPillText.visibility = View.VISIBLE
            quickRetryButton.visibility = View.VISIBLE
        }
    }

    override fun onShotResolved(
        outcome: ShotOutcome,
        starsEarned: Int,
        kick: KickParameters?,
        details: ShotDetails?,
        unlockedNext: Boolean,
    ) {
        runOnUiThread {
            quickRetryButton.visibility = View.GONE
            resultHeadline.text = outcome.headline
            resultHeadline.setTextColor(
                if (outcome.isGoal) Color.rgb(72, 245, 165) else Color.rgb(255, 130, 115),
            )

            if (outcome.isGoal) {
                resultStarsText.visibility = View.VISIBLE
                resultStarsText.text = "★".repeat(starsEarned) + "☆".repeat(3 - starsEarned)
                val hasNext = currentLevelConfig.levelNumber < LevelRepository.TOTAL_LEVELS
                val placementNote = details?.let { "${it.placementLabel} · ${it.curlLabel}" } ?: "Great strike!"
                resultSubline.text = when {
                    unlockedNext -> "$placementNote  ·  Level ${currentLevelConfig.levelNumber + 1} unlocked!"
                    hasNext -> placementNote
                    else -> "$placementNote  ·  All 30 levels conquered!"
                }

                if (details != null) {
                    populateShotDetailsGrid(details)
                } else {
                    shotDetailsGrid.visibility = View.GONE
                }
                slowMoReplayBtn.visibility = View.VISIBLE

                secondaryActionBtn.text = "Replay"
                secondaryActionBtn.setOnClickListener {
                    hideResultCard()
                    game.requestRetry()
                }
                if (hasNext) {
                    primaryActionBtn.text = "Next Level →"
                    primaryActionBtn.background = pillBg(Color.rgb(16, 165, 115), cornerDp = 13)
                    primaryActionBtn.setOnClickListener {
                        hideResultCard()
                        game.requestLoadLevel(currentLevelConfig.levelNumber + 1)
                    }
                } else {
                    primaryActionBtn.text = "All Levels"
                    primaryActionBtn.background = pillBg(Color.rgb(212, 152, 20), cornerDp = 13)
                    primaryActionBtn.setOnClickListener {
                        hideResultCard()
                        openLevelSelector()
                    }
                }
            } else {
                resultStarsText.visibility = View.GONE
                slowMoReplayBtn.visibility = View.GONE
                shotDetailsGrid.visibility = View.GONE
                val bendHint = details?.takeIf { it.lateralBendMeters >= 0.3f }
                    ?.let { String.format(Locale.US, "Curve: %.1fm · ", it.lateralBendMeters) } ?: ""
                resultSubline.text = "${bendHint}Unlimited tries — use the ghost track to adjust!"
                secondaryActionBtn.text = "Levels"
                secondaryActionBtn.setOnClickListener { openLevelSelector() }
                primaryActionBtn.text = "Try Again ↻"
                primaryActionBtn.background = pillBg(Color.rgb(24, 128, 224), cornerDp = 13)
                primaryActionBtn.setOnClickListener {
                    hideResultCard()
                    game.requestRetry()
                }
            }

            resultCard.visibility = View.VISIBLE
        }
    }

    override fun onSlowMoStateChanged(isPlayingSlowMo: Boolean) {
        runOnUiThread {
            slowMoBadgeText.visibility = if (isPlayingSlowMo) View.VISIBLE else View.GONE
            if (isPlayingSlowMo) {
                telemetryPillText.visibility = View.GONE
            }
        }
    }
}
