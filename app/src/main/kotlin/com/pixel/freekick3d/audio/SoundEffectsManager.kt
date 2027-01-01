package com.pixel.freekick3d.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

class SoundEffectsManager(private val context: Context) {
    private val sampleRate = 44100
    private val soundPool: SoundPool
    private var kickId = 0
    private var spinWhooshId = 0
    private var whistleId = 0
    private var goalCheerId = 0
    private var netSwishId = 0
    private var postClangId = 0
    private var saveId = 0
    private var wallHitId = 0
    private var missId = 0
    private var ambientId = 0
    private var ambientStreamId = 0

    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (value) {
                startAmbientIfReady()
            } else {
                stopAmbient()
            }
        }

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()

        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0 && sampleId == ambientId && enabled && ambientStreamId == 0) {
                ambientStreamId = soundPool.play(ambientId, 0.20f, 0.20f, 0, -1, 1.0f)
            }
        }

        kickId = loadSynth("sfx_v2_kick.wav", synthesizeRealisticKick())
        spinWhooshId = loadSynth("sfx_v2_whoosh.wav", synthesizeSpinWhoosh())
        whistleId = loadSynth("sfx_v2_whistle.wav", synthesizeRefereeWhistle())
        goalCheerId = loadSynth("sfx_v2_goal.wav", synthesizeStadiumGoalRoar())
        netSwishId = loadSynth("sfx_v2_net.wav", synthesizeNetWhip())
        postClangId = loadSynth("sfx_v2_post.wav", synthesizeAluminumPostClang())
        saveId = loadSynth("sfx_v2_save.wav", synthesizeGloveParry())
        wallHitId = loadSynth("sfx_v2_wall.wav", synthesizeWallBodyBlock())
        missId = loadSynth("sfx_v2_miss.wav", synthesizeCrowdMissGroan())
        ambientId = loadSynth("sfx_v2_ambient.wav", synthesizeStadiumAmbient())
    }

    fun startAmbientIfReady() {
        if (!enabled || ambientId == 0 || ambientStreamId != 0) return
        ambientStreamId = soundPool.play(ambientId, 0.20f, 0.20f, 0, -1, 1.0f)
    }

    fun stopAmbient() {
        if (ambientStreamId != 0) {
            soundPool.stop(ambientStreamId)
            ambientStreamId = 0
        }
    }

    fun onPause() {
        soundPool.autoPause()
    }

    fun onResume() {
        if (enabled) {
            soundPool.autoResume()
            startAmbientIfReady()
        }
    }

    fun playKick(power01: Float) {
        if (!enabled || kickId == 0) return
        val p = power01.coerceIn(0f, 1f)
        val vol = 0.62f + 0.38f * p
        val rate = 0.92f + 0.18f * p
        soundPool.play(kickId, vol, vol, 3, 0, rate)
    }

    fun playSpinWhoosh(intensity01: Float) {
        if (!enabled || spinWhooshId == 0) return
        val v = (0.30f + 0.45f * intensity01.coerceIn(0f, 1f))
        val rate = 0.88f + 0.30f * intensity01.coerceIn(0f, 1f)
        soundPool.play(spinWhooshId, v, v, 1, 0, rate)
    }

    fun playWhistle() {
        if (!enabled || whistleId == 0) return
        soundPool.play(whistleId, 0.48f, 0.48f, 1, 0, 1.0f)
    }

    fun playGoalCheer() {
        if (!enabled || goalCheerId == 0) return
        soundPool.play(goalCheerId, 1.0f, 1.0f, 4, 0, 1.0f)
    }

    fun playNetSwish() {
        if (!enabled || netSwishId == 0) return
        soundPool.play(netSwishId, 0.90f, 0.90f, 3, 0, 1.0f)
    }

    fun playPostClang() {
        if (!enabled || postClangId == 0) return
        soundPool.play(postClangId, 0.98f, 0.98f, 4, 0, 1.0f)
    }

    fun playSave() {
        if (!enabled || saveId == 0) return
        soundPool.play(saveId, 0.92f, 0.92f, 3, 0, 1.0f)
    }

    fun playWallHit() {
        if (!enabled || wallHitId == 0) return
        soundPool.play(wallHitId, 0.90f, 0.90f, 3, 0, 1.0f)
    }

    fun playMiss() {
        if (!enabled || missId == 0) return
        soundPool.play(missId, 0.72f, 0.72f, 2, 0, 1.0f)
    }

    fun release() {
        stopAmbient()
        soundPool.release()
    }

    // === Biquad Bandpass Resonator for realistic acoustic bodies & vocal crowd formants ===
    private class BandpassFilter(sr: Int, centerHz: Double, q: Double) {
        private var b0 = 0.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0
        private val sampleRate = sr.toDouble()

        init {
            setParams(centerHz, q)
        }

        fun setParams(centerHz: Double, q: Double) {
            val w0 = 2.0 * PI * centerHz.coerceIn(30.0, sampleRate * 0.45) / sampleRate
            val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.3))
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha
            b0 = alpha / a0
            b1 = 0.0
            b2 = -alpha / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }
    }

    private fun loadSynth(fileName: String, samples: ShortArray): Int {
        return try {
            val outFile = File(context.cacheDir, fileName)
            FileOutputStream(outFile).use { fos ->
                fos.write(encodeWav(samples, sampleRate))
            }
            soundPool.load(outFile.absolutePath, 1)
        } catch (_: Exception) {
            0
        }
    }

    /**
     * 4-layer physical football kick:
     * 1. Sub-bass air thump (140Hz -> 44Hz)
     * 2. Inflated leather-bladder cavity resonance (~215Hz & ~360Hz ring - real football "POCK!")
     * 3. Crisp boot-on-leather impact transient (8ms bandpass snap)
     * 4. Subtle grass turf brush
     */
    private fun synthesizeRealisticKick(): ShortArray {
        val dur = 0.28
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(101)
        val leatherCrack = BandpassFilter(sampleRate, 1750.0, 1.4)
        val turfBrush = BandpassFilter(sampleRate, 3200.0, 0.9)
        var subPhase = 0.0

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0

            val subFreq = 138.0 * exp(-t * 28.0) + 44.0
            subPhase += 2.0 * PI * subFreq / sampleRate
            val subPunch = sin(subPhase) * exp(-t * 17.5) * 0.92

            // Signature hollow inflated soccer ball cavity modes
            val bladder = (sin(2.0 * PI * 212.0 * t) * 0.42 * exp(-t * 36.0) +
                sin(2.0 * PI * 355.0 * t) * 0.22 * exp(-t * 52.0))

            // Sharp boot-to-panel slap transient
            val crack = leatherCrack.process(white) * exp(-t * 95.0) * 1.45

            // Grass brush just before/at impact
            val turf = turfBrush.process(white) * exp(-t * 42.0) * 0.28

            val mixed = tanh((subPunch + bladder + crack + turf) * 1.15)
            out[i] = (mixed * 32000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Sweeping air-whip whoosh when spinning a banana curve ball fast through air.
     */
    private fun synthesizeSpinWhoosh(): ShortArray {
        val dur = 0.48
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(202)
        val sweep = BandpassFilter(sampleRate, 500.0, 2.2)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val u = t / dur
            val freq = 340.0 + 1100.0 * sin(u * PI)
            if (i % 32 == 0) sweep.setParams(freq, 2.1)
            val env = sin(u * PI) * exp(-t * 2.2)
            val white = rng.nextDouble() * 2.0 - 1.0
            val sample = tanh(sweep.process(white) * 2.4 * env)
            out[i] = (sample * 24000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Dual-partial pea referee whistle with realistic FM trill & breath air.
     */
    private fun synthesizeRefereeWhistle(): ShortArray {
        val dur = 0.34
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(303)
        val airFilter = BandpassFilter(sampleRate, 3200.0, 1.8)
        var p1 = 0.0
        var p2 = 0.0

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val attack = (1.0 - exp(-t * 65.0))
            val release = exp(-((t - 0.17).coerceAtLeast(0.0)) * 14.0)
            val env = attack * release
            val trill = sin(2.0 * PI * 33.5 * t)
            val f1 = 2785.0 + 115.0 * trill
            val f2 = 3055.0 + 130.0 * trill
            p1 += 2.0 * PI * f1 / sampleRate
            p2 += 2.0 * PI * f2 / sampleRate
            val ampMod = 0.72 + 0.28 * trill
            val whistle = (0.64 * sin(p1) + 0.36 * sin(p2)) * ampMod
            val breath = airFilter.process(rng.nextDouble() * 2.0 - 1.0) * 0.22
            val mixed = tanh((whistle + breath) * env * 0.85)
            out[i] = (mixed * 25000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Authentic stadium crowd goal explosion using multi-band vocal formants + applause crackle + low stadium rumble.
     */
    private fun synthesizeStadiumGoalRoar(): ShortArray {
        val dur = 2.4
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(404)
        val lowRumble = BandpassFilter(sampleRate, 165.0, 0.85)
        val formant1 = BandpassFilter(sampleRate, 540.0, 1.6)
        val formant2 = BandpassFilter(sampleRate, 1180.0, 1.9)
        val applause = BandpassFilter(sampleRate, 2650.0, 1.2)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white1 = rng.nextDouble() * 2.0 - 1.0
            val white2 = rng.nextDouble() * 2.0 - 1.0

            val rise = 1.0 - exp(-t * 7.5)
            val sustainFade = exp(-((t - 1.25).coerceAtLeast(0.0)) * 1.9)
            val env = rise * sustainFade

            // Organic cheering modulation
            val cheerWave = 0.88 + 0.12 * sin(2.0 * PI * 2.4 * t) + 0.06 * sin(2.0 * PI * 6.1 * t)
            val rumble = lowRumble.process(white1) * 2.2
            val voices = formant1.process(white1) * 2.6 + formant2.process(white2) * 2.0
            val claps = applause.process(white2) * (1.2 + 0.6 * exp(-((t - 0.35) * (t - 0.35)) * 10.0))

            val mixed = tanh((rumble + voices + claps) * env * cheerWave * 0.72)
            out[i] = (mixed * 31500.0).toInt().toShort()
        }
        return out
    }

    /**
     * Crisp nylon goal-net cord snap & billowing ripple.
     */
    private fun synthesizeNetWhip(): ShortArray {
        val dur = 0.38
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(505)
        val cordSnap = BandpassFilter(sampleRate, 2400.0, 1.4)
        val rustle = BandpassFilter(sampleRate, 5200.0, 0.9)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0
            val snapEnv = exp(-t * 28.0) * (1.0 - exp(-t * 220.0))
            val billowEnv = sin((t / dur) * PI) * exp(-t * 4.5)
            val s = cordSnap.process(white) * snapEnv * 3.2 + rustle.process(white) * billowEnv * 1.5
            out[i] = (tanh(s) * 28000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Realistic hollow aluminum goal-frame clang with inharmonic cylindrical tube overtones.
     */
    private fun synthesizeAluminumPostClang(): ShortArray {
        val dur = 0.78
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(606)
        val impact = BandpassFilter(sampleRate, 1400.0, 1.1)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0
            val clank = impact.process(white) * exp(-t * 85.0) * 1.8
            val ring = 0.48 * sin(2.0 * PI * 438.0 * t) * exp(-t * 4.8) +
                0.34 * sin(2.0 * PI * 1098.0 * t) * exp(-t * 7.8) +
                0.22 * sin(2.0 * PI * 1842.0 * t) * exp(-t * 11.5) +
                0.14 * sin(2.0 * PI * 2765.0 * t) * exp(-t * 16.0)
            val mixed = tanh((clank + ring) * 1.1)
            out[i] = (mixed * 32000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Goalkeeper padded latex glove parry + quick crowd gasp!
     */
    private fun synthesizeGloveParry(): ShortArray {
        val dur = 0.45
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(707)
        val palmSlap = BandpassFilter(sampleRate, 920.0, 1.2)
        val gasp = BandpassFilter(sampleRate, 1450.0, 2.2)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0
            val thud = sin(2.0 * PI * (105.0 * exp(-t * 20.0) + 52.0) * t) * exp(-t * 24.0) * 0.72
            val slap = palmSlap.process(white) * exp(-t * 45.0) * 2.2
            val crowdGasp = if (t > 0.05) {
                val gt = t - 0.05
                gasp.process(white) * (1.0 - exp(-gt * 22.0)) * exp(-gt * 6.5) * 1.35
            } else 0.0
            val mixed = tanh((thud + slap + crowdGasp) * 1.1)
            out[i] = (mixed * 31000.0).toInt().toShort()
        }
        return out
    }

    /**
     * Heavy muffled body/chest impact when the ball smashes into the defensive wall.
     */
    private fun synthesizeWallBodyBlock(): ShortArray {
        val dur = 0.30
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(808)
        val cloth = BandpassFilter(sampleRate, 520.0, 1.0)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0
            val chest = sin(2.0 * PI * (82.0 * exp(-t * 18.0) + 38.0) * t) * exp(-t * 22.0) * 0.95
            val slap = cloth.process(white) * exp(-t * 36.0) * 1.85
            out[i] = (tanh((chest + slap) * 1.15) * 31500.0).toInt().toShort()
        }
        return out
    }

    /**
     * Descending vocal stadium "OOOOH!" crowd groan on a wide or over-the-bar miss.
     */
    private fun synthesizeCrowdMissGroan(): ShortArray {
        val dur = 0.95
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(909)
        val f1 = BandpassFilter(sampleRate, 460.0, 3.2)
        val f2 = BandpassFilter(sampleRate, 1020.0, 3.0)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val u = t / dur
            if (i % 64 == 0) {
                f1.setParams(470.0 - 185.0 * u, 3.2)
                f2.setParams(1040.0 - 380.0 * u, 3.0)
            }
            val env = sin(u * PI) * (1.0 - exp(-t * 14.0))
            val white = rng.nextDouble() * 2.0 - 1.0
            val groan = (f1.process(white) * 3.0 + f2.process(white) * 1.8) * env
            out[i] = (tanh(groan * 0.85) * 26500.0).toInt().toShort()
        }
        return out
    }

    /**
     * Seamless 3.0-second ambient stadium crowd atmosphere loop.
     */
    private fun synthesizeStadiumAmbient(): ShortArray {
        val dur = 3.0
        val n = (sampleRate * dur).toInt()
        val raw = DoubleArray(n)
        val rng = Random(1010)
        val low = BandpassFilter(sampleRate, 260.0, 0.9)
        val mid = BandpassFilter(sampleRate, 780.0, 1.3)

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val white = rng.nextDouble() * 2.0 - 1.0
            val swell = 0.86 + 0.14 * sin(2.0 * PI * (t / dur))
            raw[i] = (low.process(white) * 1.5 + mid.process(white) * 0.95) * swell
        }
        // Smooth crossfade loop seam over 150ms
        val fadeSamples = (sampleRate * 0.15).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            var v = raw[i]
            if (i < fadeSamples) {
                val a = i.toDouble() / fadeSamples
                v = raw[i] * a + raw[n - fadeSamples + i] * (1.0 - a)
            }
            out[i] = (tanh(v * 0.65) * 22000.0).toInt().toShort()
        }
        return out
    }

    private fun encodeWav(pcm: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = pcm.size * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeStr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        writeStr("RIFF")
        writeIntLE(36 + dataSize)
        writeStr("WAVE")
        writeStr("fmt ")
        writeIntLE(16)
        writeShortLE(1)
        writeShortLE(1)
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * 2)
        writeShortLE(2)
        writeShortLE(16)
        writeStr("data")
        writeIntLE(dataSize)
        for (s in pcm) {
            writeShortLE(s.toInt())
        }
        return out.toByteArray()
    }
}
