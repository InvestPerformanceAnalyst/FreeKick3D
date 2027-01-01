package com.pixel.freekick3d.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.utils.Disposable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class ProceduralTextures : Disposable {
    val pitchTexture: Texture = createPitchTexture()
    val ballTexture: Texture = createSoccerBallTexture()
    val crowdTexture: Texture = createCrowdTexture()
    val adBoardTexture: Texture = createAdBoardTexture()
    val netTexture: Texture = createNetTexture()
    val skyTexture: Texture = createSkyTexture()

    /**
     * Generates a 1024x1024 stadium grass pitch texture with mowed stripes, grass grain,
     * and accurate FIFA penalty area markings.
     * Mapped onto pitch mesh: X in [-35m, +35m] (70m wide), Z in [-10m, +42m] (52m long).
     * Goal line sits at Z = 0m.
     */
    private fun createPitchTexture(): Texture {
        val size = 1024
        val pm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val rng = Random(1234)

        val fieldMinX = -35f
        val fieldWidth = 70f
        val fieldMinZ = -10f
        val fieldDepth = 52f

        val darkGrass = Color(0.11f, 0.42f, 0.16f, 1f)
        val lightGrass = Color(0.16f, 0.52f, 0.21f, 1f)
        val apronGrass = Color(0.08f, 0.30f, 0.12f, 1f)
        val lineColor = Color(0.95f, 0.97f, 0.95f, 1f)
        val c = Color()

        for (py in 0 until size) {
            val v = py.toFloat() / (size - 1)
            val worldZ = fieldMinZ + v * fieldDepth
            val stripeIndex = ((worldZ + 100f) / 5.5f).toInt()
            val isLightStripe = stripeIndex % 2 == 0

            for (px in 0 until size) {
                val u = px.toFloat() / (size - 1)
                val worldX = fieldMinX + u * fieldWidth

                val insidePitch = worldZ >= 0f && abs(worldX) <= 34f
                val base = when {
                    !insidePitch -> apronGrass
                    isLightStripe -> lightGrass
                    else -> darkGrass
                }

                // Subtle organic turf grain
                val grain = (rng.nextFloat() - 0.5f) * 0.045f
                val checkStripe = if (insidePitch && (((worldX + 100f) / 5.5f).toInt() % 2 == 0)) 0.014f else -0.010f
                c.set(
                    (base.r + grain + checkStripe).coerceIn(0f, 1f),
                    (base.g + grain * 1.15f + checkStripe).coerceIn(0f, 1f),
                    (base.b + grain * 0.8f + checkStripe).coerceIn(0f, 1f),
                    1f,
                )

                // Crisp FIFA white pitch lines (width ~0.16m for crispness at distance)
                val lw = 0.16f
                var isLine = false
                // Goal line (z = 0)
                if (abs(worldZ) < lw && abs(worldX) <= 34f) isLine = true
                // Touchlines (x = +/-34)
                if (abs(abs(worldX) - 34f) < lw && worldZ >= 0f) isLine = true
                // 6-yard goal area: x in [-9.16, 9.16], z in [0, 5.5]
                if (abs(abs(worldX) - 9.16f) < lw && worldZ in 0f..5.5f) isLine = true
                if (abs(worldZ - 5.5f) < lw && abs(worldX) <= 9.16f) isLine = true
                // 18-yard penalty area: x in [-20.16, 20.16], z in [0, 16.5]
                if (abs(abs(worldX) - 20.16f) < lw && worldZ in 0f..16.5f) isLine = true
                if (abs(worldZ - 16.5f) < lw && abs(worldX) <= 20.16f) isLine = true
                // Penalty spot (0, 11.0)
                val distSpot = hypot(worldX.toDouble(), (worldZ - 11.0f).toDouble()).toFloat()
                if (distSpot < 0.24f) isLine = true
                // Penalty arc ("D"): radius 9.15m centered at (0, 11.0), outside z > 16.5
                if (worldZ > 16.5f && abs(distSpot - 9.15f) < lw) isLine = true

                if (isLine) {
                    c.lerp(lineColor, 0.90f)
                }

                pm.drawPixel(px, py, Color.rgba8888(c))
            }
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
        pm.dispose()
        return tex
    }

    /**
     * Generates a classic truncated-icosahedron (pentagon/hexagon) soccer ball equirectangular texture
     * so 3D spin in flight is immediately visible.
     */
    private fun createSoccerBallTexture(): Texture {
        val w = 512
        val h = 256
        val pm = Pixmap(w, h, Pixmap.Format.RGBA8888)

        // 12 icosahedron vertices on unit sphere -> black pentagon centers
        val phi = ((1.0 + sqrt(5.0)) / 2.0).toFloat()
        val rawVerts = listOf(
            floatArrayOf(-1f, phi, 0f), floatArrayOf(1f, phi, 0f),
            floatArrayOf(-1f, -phi, 0f), floatArrayOf(1f, -phi, 0f),
            floatArrayOf(0f, -1f, phi), floatArrayOf(0f, 1f, phi),
            floatArrayOf(0f, -1f, -phi), floatArrayOf(0f, 1f, -phi),
            floatArrayOf(phi, 0f, -1f), floatArrayOf(phi, 0f, 1f),
            floatArrayOf(-phi, 0f, -1f), floatArrayOf(-phi, 0f, 1f),
        ).map { v ->
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }

        val whitePanel = Color(0.96f, 0.97f, 0.98f, 1f)
        val darkPanel = Color(0.10f, 0.12f, 0.15f, 1f)
        val accentGold = Color(0.94f, 0.72f, 0.18f, 1f)
        val seamGray = Color(0.68f, 0.71f, 0.75f, 1f)
        val out = Color()

        for (py in 0 until h) {
            val theta = (py.toFloat() / (h - 1)) * PI.toFloat()
            val sinT = sin(theta)
            val cosT = cos(theta)
            for (px in 0 until w) {
                val az = (px.toFloat() / (w - 1)) * 2f * PI.toFloat()
                val nx = sinT * cos(az)
                val ny = cosT
                val nz = sinT * sin(az)

                var minAngle = 10f
                var secondMin = 10f
                for (v in rawVerts) {
                    val dot = (nx * v[0] + ny * v[1] + nz * v[2]).coerceIn(-1f, 1f)
                    val ang = acos(dot)
                    if (ang < minAngle) {
                        secondMin = minAngle
                        minAngle = ang
                    } else if (ang < secondMin) {
                        secondMin = ang
                    }
                }

                when {
                    minAngle < 0.34f -> out.set(darkPanel)
                    minAngle < 0.375f -> out.set(accentGold)
                    abs(secondMin - minAngle) < 0.032f -> out.set(seamGray)
                    else -> out.set(whitePanel)
                }
                pm.drawPixel(px, py, Color.rgba8888(out))
            }
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.ClampToEdge)
        pm.dispose()
        return tex
    }

    /**
     * Generates a lively stadium crowd grandstand texture with seating tiers, aisles, and spectators.
     */
    private fun createCrowdTexture(): Texture {
        val w = 512
        val h = 256
        val pm = Pixmap(w, h, Pixmap.Format.RGBA8888)
        val rng = Random(2027)

        val shirtColors = listOf(
            Color(0.85f, 0.18f, 0.20f, 1f),
            Color(0.14f, 0.42f, 0.85f, 1f),
            Color(0.95f, 0.95f, 0.95f, 1f),
            Color(0.95f, 0.78f, 0.16f, 1f),
            Color(0.15f, 0.65f, 0.35f, 1f),
            Color(0.22f, 0.24f, 0.30f, 1f),
            Color(0.90f, 0.46f, 0.14f, 1f),
        )

        // Dark concrete bowl backdrop
        pm.setColor(0.10f, 0.12f, 0.16f, 1f)
        pm.fill()

        val rows = 18
        val rowHeight = h / rows
        for (r in 0 until rows) {
            val yBase = r * rowHeight
            // Tier concrete step
            pm.setColor(0.16f, 0.18f, 0.22f, 1f)
            pm.fillRectangle(0, yBase + rowHeight - 3, w, 3)

            // Spectators along row
            var x = 2
            while (x < w - 4) {
                val isAisle = (x % 96) in 0..9
                if (!isAisle && rng.nextFloat() < 0.84f) {
                    val shirt = shirtColors[rng.nextInt(shirtColors.size)]
                    val shade = 0.72f + 0.28f * (1f - r.toFloat() / rows)
                    pm.setColor(shirt.r * shade, shirt.g * shade, shirt.b * shade, 1f)
                    pm.fillRectangle(x, yBase + 4, 5, rowHeight - 6)
                    // Head
                    pm.setColor(0.75f * shade, 0.58f * shade, 0.48f * shade, 1f)
                    pm.fillRectangle(x + 1, yBase + 1, 3, 3)
                }
                x += 7
            }
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.ClampToEdge)
        pm.dispose()
        return tex
    }

    /**
     * Generates bright stadium LED perimeter boards.
     */
    private fun createAdBoardTexture(): Texture {
        val w = 512
        val h = 64
        val pm = Pixmap(w, h, Pixmap.Format.RGBA8888)
        pm.setColor(0.06f, 0.10f, 0.20f, 1f)
        pm.fill()

        // Vibrant diagonal stadium LED panels
        val colors = listOf(
            Color(0.00f, 0.72f, 0.58f, 1f),
            Color(0.08f, 0.44f, 0.92f, 1f),
            Color(0.95f, 0.65f, 0.08f, 1f),
            Color(0.88f, 0.18f, 0.28f, 1f),
        )
        val segW = w / 4
        for (i in 0 until 4) {
            pm.setColor(colors[i])
            pm.fillRectangle(i * segW + 4, 6, segW - 8, h - 12)
            pm.setColor(1f, 1f, 1f, 0.9f)
            pm.fillRectangle(i * segW + 14, h / 2 - 5, segW - 28, 4)
            pm.fillRectangle(i * segW + 24, h / 2 + 3, segW - 48, 3)
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.ClampToEdge)
        pm.dispose()
        return tex
    }

    /**
     * Generates a crisp semi-transparent diamond-grid nylon goal net texture.
     */
    private fun createNetTexture(): Texture {
        val size = 128
        val pm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        pm.setColor(0f, 0f, 0f, 0f)
        pm.fill()

        pm.setColor(0.96f, 0.98f, 1f, 0.85f)
        val step = 16
        for (i in 0 until size step step) {
            pm.drawLine(i, 0, i + size, size)
            pm.drawLine(i - size, 0, i, size)
            pm.drawLine(i, 0, i - size, size)
            pm.drawLine(i + size, 0, i, size)
            // Thicken net twine by 1px
            pm.drawLine(i + 1, 0, i + size + 1, size)
            pm.drawLine(i - 1, 0, i - size - 1, size)
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat)
        pm.dispose()
        return tex
    }

    /**
     * Generates a rich golden-hour / stadium-twilight sky dome texture.
     */
    private fun createSkyTexture(): Texture {
        val w = 256
        val h = 256
        val pm = Pixmap(w, h, Pixmap.Format.RGBA8888)

        val zenith = Color(0.06f, 0.13f, 0.30f, 1f)
        val midSky = Color(0.16f, 0.34f, 0.62f, 1f)
        val horizon = Color(0.86f, 0.64f, 0.44f, 1f)
        val groundFade = Color(0.10f, 0.16f, 0.22f, 1f)
        val c = Color()

        for (y in 0 until h) {
            val v = y.toFloat() / (h - 1)
            when {
                v < 0.35f -> c.set(zenith).lerp(midSky, v / 0.35f)
                v < 0.54f -> c.set(midSky).lerp(horizon, (v - 0.35f) / 0.19f)
                else -> c.set(horizon).lerp(groundFade, ((v - 0.54f) / 0.22f).coerceIn(0f, 1f))
            }
            pm.setColor(c)
            pm.drawLine(0, y, w, y)
        }

        val tex = Texture(pm, false)
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        pm.dispose()
        return tex
    }

    override fun dispose() {
        pitchTexture.dispose()
        ballTexture.dispose()
        crowdTexture.dispose()
        adBoardTexture.dispose()
        netTexture.dispose()
        skyTexture.dispose()
    }
}
