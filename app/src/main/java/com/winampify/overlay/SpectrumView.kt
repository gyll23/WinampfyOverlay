package com.winampify.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

class SpectrumView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val barCount = 16
    private val levels = FloatArray(barCount) { 0.1f }
    private var isPlaying = false

    private val greenPaint = Paint().apply { color = 0xFF00FF00.toInt() }
    private val yellowPaint = Paint().apply { color = 0xFFFFFF00.toInt() }
    private val redPaint = Paint().apply { color = 0xFFFF3300.toInt() }

    fun setPlaying(playing: Boolean) {
        isPlaying = playing
        if (!playing) {
            for (i in levels.indices) levels[i] = 0.05f
            invalidate()
        }
    }

    fun stepAnimation() {
        if (!isPlaying) return
        for (i in levels.indices) {
            val target = Random.nextFloat() * 0.9f + 0.1f
            levels[i] = levels[i] * 0.45f + target * 0.55f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val gap = 2f
        val barWidth = (w - gap * (barCount - 1)) / barCount
        val segmentHeight = 3f
        val segmentGap = 1.5f
        val stepY = segmentHeight + segmentGap
        val maxSegments = (h / stepY).toInt().coerceAtLeast(1)

        for (i in 0 until barCount) {
            val activeSegments = (levels[i] * maxSegments).toInt().coerceIn(0, maxSegments)
            val left = i * (barWidth + gap)
            val right = left + barWidth

            for (seg in 0 until activeSegments) {
                val bottom = h - seg * stepY
                val top = (bottom - segmentHeight).coerceAtLeast(0f)
                val ratio = seg.toFloat() / maxSegments
                val paint = when {
                    ratio > 0.78f -> redPaint
                    ratio > 0.50f -> yellowPaint
                    else -> greenPaint
                }
                canvas.drawRect(left, top, right, bottom, paint)
            }
        }
    }
}
