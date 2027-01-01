package com.pixel.freekick3d.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive 2D soccer ball touch pad for Precision Mode:
 * Drag anywhere on the ball to choose exact foot contact point (hitX in [-1, 1], hitY in [-1, 1]).
 */
class StrikeBallPadView(
    context: Context,
    private val onStrikePointChanged: (hitX: Float, hitY: Float) -> Unit,
) : View(context) {

    var hitX: Float = 0f
        private set
    var hitY: Float = -0.15f
        private set
    var isKnuckleZone: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density

    private val ballFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ballBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(190, 220, 235, 250)
        strokeWidth = 2f * density
    }
    private val pentagonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 24, 30, 42)
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(105, 80, 110, 145)
        strokeWidth = 1.2f * density
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
    }
    private val reticleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
    }
    private val reticleDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val reticleGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pentagonPath = Path()

    fun setStrikePoint(x: Float, y: Float) {
        hitX = x.coerceIn(-0.92f, 0.92f)
        hitY = y.coerceIn(-0.92f, 0.92f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val radius = (min(w, h) * 0.45f).coerceAtLeast(1f)
        ballFillPaint.shader = RadialGradient(
            cx - radius * 0.28f,
            cy - radius * 0.30f,
            radius * 1.25f,
            intArrayOf(Color.rgb(252, 254, 255), Color.rgb(225, 232, 240), Color.rgb(162, 174, 190)),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = min(width, height) * 0.45f
        if (radius <= 2f) return

        // 3D shaded soccer ball sphere
        canvas.drawCircle(cx, cy, radius, ballFillPaint)

        // Classic soccer ball pentagon patches for visual orientation
        drawPentagon(canvas, cx, cy, radius * 0.24f)
        for (k in 0 until 5) {
            val ang = (k * 72.0 - 90.0) * PI / 180.0
            val px = cx + cos(ang).toFloat() * radius * 0.78f
            val py = cy + sin(ang).toFloat() * radius * 0.78f
            drawPentagon(canvas, px, py, radius * 0.17f)
        }

        // Crosshair axes
        canvas.drawLine(cx - radius, cy, cx + radius, cy, crosshairPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, crosshairPaint)
        canvas.drawCircle(cx, cy, radius, ballBorderPaint)

        // Impact reticle (hitY is +1 at TOP of ball, -1 at BOTTOM of ball)
        val tx = cx + hitX * radius * 0.88f
        val ty = cy - hitY * radius * 0.88f

        val accentColor = when {
            isKnuckleZone -> Color.rgb(218, 80, 255)
            abs(hitX) > 0.20f -> Color.rgb(255, 185, 24)
            else -> Color.rgb(30, 235, 210)
        }
        reticleGlowPaint.color = Color.argb(85, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        reticleRingPaint.color = accentColor
        reticleDotPaint.color = accentColor

        canvas.drawCircle(tx, ty, 15f * density, reticleGlowPaint)
        canvas.drawCircle(tx, ty, 9.5f * density, reticleRingPaint)
        canvas.drawCircle(tx, ty, 3.6f * density, reticleDotPaint)
    }

    private fun drawPentagon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        pentagonPath.reset()
        for (i in 0 until 5) {
            val ang = (i * 72.0 - 90.0) * PI / 180.0
            val x = cx + cos(ang).toFloat() * r
            val y = cy + sin(ang).toFloat() * r
            if (i == 0) pentagonPath.moveTo(x, y) else pentagonPath.lineTo(x, y)
        }
        pentagonPath.close()
        canvas.drawPath(pentagonPath, pentagonPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val cx = width * 0.5f
                val cy = height * 0.5f
                val radius = (min(width, height) * 0.45f * 0.88f).coerceAtLeast(1f)
                var nx = (event.x - cx) / radius
                var ny = -(event.y - cy) / radius // Upward is +hitY
                val mag = hypot(nx.toDouble(), ny.toDouble()).toFloat()
                if (mag > 0.92f) {
                    nx = nx / mag * 0.92f
                    ny = ny / mag * 0.92f
                }
                // Gentle center snap so hitting dead-center valve is effortless
                if (abs(nx) < 0.06f) nx = 0f
                if (abs(ny) < 0.06f) ny = 0f
                hitX = nx
                hitY = ny
                invalidate()
                onStrikePointChanged(hitX, hitY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
