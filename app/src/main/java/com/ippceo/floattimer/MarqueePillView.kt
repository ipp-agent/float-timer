package com.ippceo.floattimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * 最小悬浮窗：圆角药丸 + 中央时间文字 + 边框跑马灯。
 *
 * 透明度只作用于背景，文字与跑马灯始终保持完全不透明；跑马灯一圈正好一分钟，
 * 颜色可自定义，也可切换为渐变（亮色头部、渐隐尾部）。
 */
class MarqueePillView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val marqueePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val rect = RectF()
    private val borderPath = Path()
    private val segmentPath = Path()
    private val wrapSegmentPath = Path()
    private var pathMeasure = PathMeasure()
    private var perimeter = 0f
    private var cornerRadius = 0f

    private var timeText = "25:00"
    private var textColor = Color.parseColor("#F4F5FA")
    private var dark = true
    private var bgAlpha = 255
    private var secondProgress = 0f
    private var marqueeColor = Color.parseColor("#3AD6FF")
    private var useGradient = true

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    fun setTime(text: String) {
        if (timeText == text) return
        timeText = text
        invalidate()
    }

    fun setTextColor(color: Int) {
        if (textColor == color) return
        textColor = color
        invalidate()
    }

    fun setTheme(isDark: Boolean) {
        if (dark == isDark) return
        dark = isDark
        invalidate()
    }

    /** 仅改变背景透明度，文字与跑马灯不受影响。alpha 取值 0..255。 */
    fun setBackgroundAlpha(alpha: Int) {
        val clamped = alpha.coerceIn(0, 255)
        if (bgAlpha == clamped) return
        bgAlpha = clamped
        invalidate()
    }

    fun setMarquee(progress: Float, color: Int, gradient: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        if (secondProgress == p && marqueeColor == color && useGradient == gradient) return
        secondProgress = p
        marqueeColor = color
        useGradient = gradient
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBorderPath()
    }

    private fun rebuildBorderPath() {
        val inset = dp(2f)
        rect.set(inset, inset, width - inset, height - inset)
        cornerRadius = dp(16f).coerceAtMost(minOf(width, height) / 2f - inset)
        borderPath.reset()
        borderPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        pathMeasure = PathMeasure(borderPath, false)
        perimeter = pathMeasure.length
        trackPaint.strokeWidth = dp(1f)
        marqueePaint.strokeWidth = dp(2.5f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val baseBgAlpha = if (dark) 230 else 242
        val effectiveBgAlpha = (baseBgAlpha * bgAlpha / 255f).toInt().coerceIn(0, 255)

        // 1. 背景（随透明度变化）
        bgPaint.color = if (dark) Color.parseColor("#151824") else Color.parseColor("#FFFFFF")
        bgPaint.alpha = effectiveBgAlpha
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

        // 2. 边框底色轨道（随透明度一起淡化，属于背景的一部分）
        trackPaint.color = if (dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1F1C2233")
        trackPaint.alpha = effectiveBgAlpha
        canvas.drawPath(borderPath, trackPaint)

        // 3. 跑马灯亮弧（完全不透明，不受透明度影响）
        if (perimeter > 0f) {
            val tail = 0.14f // 拖尾占周长比例，约 50°
            val head = secondProgress
            val start = (head - tail + 1f) % 1f
            val segment = buildSegment(start, head)
            applyMarqueeShader(start, head)
            marqueePaint.alpha = 255
            canvas.drawPath(segment, marqueePaint)
        }

        // 4. 时间文字（完全不透明，颜色只随计时状态 / 主题变化，与透明度无关）
        textPaint.color = textColor
        textPaint.alpha = 255
        textPaint.textSize = height * 0.46f
        val fm = textPaint.fontMetrics
        val baseline = height / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(timeText, width / 2f, baseline, textPaint)
    }

    private fun buildSegment(start: Float, head: Float): Path {
        segmentPath.reset()
        wrapSegmentPath.reset()
        val len = perimeter
        if (start <= head) {
            pathMeasure.getSegment(start * len, head * len, segmentPath, true)
        } else {
            // 跨过 0 点：分两段拼接
            pathMeasure.getSegment(start * len, len, segmentPath, true)
            pathMeasure.getSegment(0f, head * len, wrapSegmentPath, true)
            segmentPath.addPath(wrapSegmentPath)
        }
        return segmentPath
    }

    private fun applyMarqueeShader(start: Float, head: Float) {
        if (!useGradient) {
            marqueePaint.shader = null
            marqueePaint.color = marqueeColor
            return
        }
        val len = perimeter
        val tailPos = FloatArray(2)
        val headPos = FloatArray(2)
        pathMeasure.getPosTan(start * len, tailPos, null)
        pathMeasure.getPosTan(head * len, headPos, null)
        val tailColor = marqueeColor and 0x00FFFFFF // 同色全透明
        marqueePaint.shader = LinearGradient(
            tailPos[0], tailPos[1], headPos[0], headPos[1],
            intArrayOf(tailColor, marqueeColor), null, Shader.TileMode.CLAMP
        )
    }
}
