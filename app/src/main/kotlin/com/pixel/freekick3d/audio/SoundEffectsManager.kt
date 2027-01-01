package com.pixel.freekick3d.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SoundEffectsManager(private val context: Context) {
    private val sampleRate = 22050
    private val soundPool: SoundPool
    private var kickId = 0
    private var whistleId = 0
    private var goalCheerId = 0
    private var netSwishId = 0
    private var postClangId = 0
    private var saveId = 0
    private var wallHitId = 0
    private var missId = 0

    @Volatile
    var enabled: Boolean = true

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(attrs)
            .build()

        kickId = loadSynth("sfx_kick.wav", synthesizeKick())
        whistleId = loadSynth("sfx_whistle.wav", synthesizeWhistle())
        goalCheerId = loadSynth("sfx_goal.wav", synthesizeGoalCheer())
        netSwishId = loadSynth("sfx_net.wav", synthesizeNetSwish())
        postClangId = loadSynth("sfx_post.wav", synthesizePostClang())
        saveId = loadSynth("sfx_save.wav", synthesizeSave())
        wallHitId = loadSynth("sfx_wall.wav", synthesizeWallHit())
        missId = loadSynth("sfx_miss.wav", synthesizeMissGroan())
    }

    fun playKick(power01: Float) {
        if (!enabled || kickId == 0) return
        val vol = 0.55f + 0.45f * power01.coerceIn(0f, 1f)
        val rate = 0.90f + 0.22f * power01.coerceIn(0f, 1f)
        soundPool.play(kickId, vol, vol, 2, 0, rate)
    }

    fun playWhistle() {
        if (!enabled || whistleId == 0) return
        soundPool.play(whistleId, 0.55f, 0.55f, 1, 0, 1.0f)
    }

    fun playGoalCheer() {
        if (!enabled || goalCheerId == 0) return
        soundPool.play(goalCheerId, 0.95f, 0.95f, 3, 0, 1.0f)
    }

    fun playNetSwish() {
        if (!enabled || netSwishId == 0) return
        soundPool.play(netSwishId, 0.80f, 0.80f, 2, 0, 1.0f)
    }

    fun playPostClang() {
        if (!enabled || postClangId == 0) return
        soundPool.play(postClangId, 0.95f, 0.95f, 3, 0, 1.0f)
    }

    fun playSave() {
        if (!enabled || saveId == 0) return
        soundPool.play(saveId, 0.85f, 0.85f, 2, 0, 1.0f)
    }

    fun playWallHit() {
        if (!enabled || wallHitId == 0) return
        soundPool.play(wallHitId, 0.85f, 0.85f, 2, 0, 1.0f)
    }

    fun playMiss() {
        if (!enabled || missId == 0) return
        soundPool.play(missId, 0.65f, 0.65f, 1, 0, 1.0f)
    }

    fun release() {
        soundPool.release()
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

    private fun synthesizeKick(): ShortArray {
        val dur = 0.24
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(42)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val freq = 145.0 * exp(-t * 20.0) + 46.0
            phase += 2.0 * PI * freq / sampleRate
            val thump = sin(phase) * exp(-t * 18.0) * 0.85
            val slap = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 65.0) * 0.45
            out[i] = ((thump + slap).coerceIn(-1.0, 1.0) * 32000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeWhistle(): ShortArray {
        val dur = 0.36
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(11)
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = (1.0 - exp(-t * 45.0)) * exp(-((t - 0.16).coerceAtLeast(0.0)) * 11.0)
            val peaMod = 0.72 + 0.28 * sin(2.0 * PI * 34.0 * t)
            val tone = 0.65 * sin(2.0 * PI * 2820.0 * t) + 0.35 * sin(2.0 * PI * 3080.0 * t)
            val breath = (rng.nextDouble() * 2.0 - 1.0) * 0.08
            out[i] = (((tone * peaMod + breath) * env).coerceIn(-1.0, 1.0) * 24000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeGoalCheer(): ShortArray {
        val dur = 1.65
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(99)
        var lp1 = 0.0
        var lp2 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val swell = (1.0 - exp(-t * 5.5)) * exp(-((t - 0.75).coerceAtLeast(0.0)) * 2.2)
            val white = rng.nextDouble() * 2.0 - 1.0
            lp1 += 0.14 * (white - lp1)
            lp2 += 0.05 * (lp1 - lp2)
            val crowd = (lp1 - lp2 * 0.45) * 2.8 * swell
            // Subtle celebratory brass/chord shimmer
            val chimeEnv = exp(-t * 3.8) * 0.22
            val chord = (sin(2.0 * PI * 523.25 * t) +
                sin(2.0 * PI * 659.25 * t) +
                sin(2.0 * PI * 783.99 * t)) * 0.33 * chimeEnv
            out[i] = ((crowd + chord).coerceIn(-1.0, 1.0) * 30000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeNetSwish(): ShortArray {
        val dur = 0.32
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(7)
        var prev = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = sin((t / dur) * PI) * exp(-t * 5.5)
            val raw = rng.nextDouble() * 2.0 - 1.0
            val hp = raw - prev * 0.65
            prev = raw
            out[i] = ((hp * env * 0.7).coerceIn(-1.0, 1.0) * 26000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizePostClang(): ShortArray {
        val dur = 0.55
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val s = 0.50 * sin(2.0 * PI * 490.0 * t) * exp(-t * 7.0) +
                0.35 * sin(2.0 * PI * 1165.0 * t) * exp(-t * 11.0) +
                0.25 * sin(2.0 * PI * 1890.0 * t) * exp(-t * 15.0)
            out[i] = (s.coerceIn(-1.0, 1.0) * 31000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeSave(): ShortArray {
        val dur = 0.28
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(33)
        var lp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val thud = sin(2.0 * PI * 92.0 * t) * exp(-t * 22.0) * 0.75
            val white = rng.nextDouble() * 2.0 - 1.0
            lp += 0.22 * (white - lp)
            val glove = lp * exp(-t * 26.0) * 0.7
            out[i] = ((thud + glove).coerceIn(-1.0, 1.0) * 30000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeWallHit(): ShortArray {
        val dur = 0.22
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(55)
        var lp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val body = sin(2.0 * PI * 76.0 * t) * exp(-t * 24.0) * 0.90
            val white = rng.nextDouble() * 2.0 - 1.0
            lp += 0.16 * (white - lp)
            out[i] = ((body + lp * exp(-t * 32.0) * 0.5).coerceIn(-1.0, 1.0) * 31000.0).toInt().toShort()
        }
        return out
    }

    private fun synthesizeMissGroan(): ShortArray {
        val dur = 0.75
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rng = Random(77)
        var lp1 = 0.0
        var lp2 = 0.0
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = sin((t / dur) * PI) * 0.85
            val white = rng.nextDouble() * 2.0 - 1.0
            lp1 += 0.09 * (white - lp1)
            lp2 += 0.03 * (lp1 - lp2)
            val freq = 220.0 - 80.0 * (t / dur)
            phase += 2.0 * PI * freq / sampleRate
            val hum = sin(phase) * 0.16
            out[i] = (((lp1 * 1.9 - lp2 * 0.5 + hum) * env).coerceIn(-1.0, 1.0) * 24000.0).toInt().toShort()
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
        writeShortLE(1) // PCM
        writeShortLE(1) // Mono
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
