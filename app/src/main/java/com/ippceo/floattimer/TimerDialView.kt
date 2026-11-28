package com.ippceo.floattimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** Circular progress dial with the remaining time drawn in the centre. */
class TimerDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#33FFFFFF")
    }
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#6C8CFF")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var progressValue = 1f
    private var mainText = "25:00"
    private var subText = ""
    private var finished = false
    private var darkMode = true

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f - 14f
        if (radius <= 0f) return

        val stroke = maxOf(4f, radius * 0.09f)
        bgPaint.strokeWidth = stroke
        bgPaint.color = if (darkMode) Color.parseColor("#33FFFFFF") else Color.parseColor("#221C2233")
        fgPaint.strokeWidth = stroke
        fgPaint.color = if (finished) Color.parseColor("#FF7A90") else Color.parseColor("#6C8CFF")

        val textColor = if (darkMode) Color.parseColor("#F4F5FA") else Color.parseColor("#1C2233")
        val mutedColor = if (darkMode) Color.parseColor("#969DB4") else Color.parseColor("#6C748C")
        textPaint.color = textColor
        subPaint.color = mutedColor

        canvas.drawCircle(cx, cy, radius, bgPaint)
        val sweep = 360f * progressValue.coerceIn(0f, 1f)
        if (sweep > 0.5f) {
            canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, -90f, sweep, false, fgPaint)
        }

        textPaint.textSize = maxOf(13f, width * 0.145f)
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(mainText, cx, baseline, textPaint)

        if (subText.isNotEmpty()) {
            subPaint.textSize = maxOf(9f, width * 0.052f)
            canvas.drawText(subText, cx, cy + radius * 0.62f, subPaint)
        }
    }

    fun update(text: String, progress: Float, sub: String, isFinished: Boolean, isDark: Boolean) {
        mainText = text
        progressValue = progress
        subText = sub
        finished = isFinished
        darkMode = isDark
        invalidate()
    }
}
