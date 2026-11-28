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
 * - 背景色可自定义，不响应应用的深色 / 浅色主题；
 * - 透明度只作用于背景，文字与跑马灯始终保持完全不透明；
 * - 跑马灯走一圈正好一分钟，且与边框黑线分离（内缩），避免重叠看不清。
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

    private val bgRect = RectF()
    private val trackPath = Path()
    private val marqueePath = Path()
    private val segmentPath = Path()
    private val wrapSegmentPath = Path()
    private var trackMeasure = PathMeasure()
    private var marqueeMeasure = PathMeasure()
    private var trackPerimeter = 0f
    private var marqueePerimeter = 0f
    private var bgCorner = 0f
    private var trackCorner = 0f
    private var marqueeCorner = 0f

    private var timeText = "25:00"
    private var textColor = Color.parseColor("#F4F5FA")
    private var bgColor = Color.parseColor("#151824")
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

    /** 设置悬浮窗背景色（ARGB），不随应用主题变化。 */
    fun setOverlayBgColor(color: Int) {
        if (bgColor == color) return
        bgColor = color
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
        rebuildPaths()
    }

    private fun rebuildPaths() {
        val halfH = minOf(width, height) / 2f

        // 背景填充：整块
        bgRect.set(0f, 0f, width.toFloat(), height.toFloat())
        bgCorner = dp(16f).coerceAtMost(halfH)

        // 边框黑线：内缩 1.5dp，线宽 1dp
        val trackInset = dp(1.5f)
        trackCorner = (bgCorner - trackInset).coerceAtLeast(0f)
        trackPath.reset()
        trackPath.addRoundRect(
            trackInset, trackInset, width - trackInset, height - trackInset,
            trackCorner, trackCorner, Path.Direction.CW
        )
        trackMeasure = PathMeasure(trackPath, false)
        trackPerimeter = trackMeasure.length
        trackPaint.strokeWidth = dp(1f)

        // 跑马灯：再向内收，与黑线之间留出间隙，避免重叠
        val marqueeInset = dp(5f)
        marqueeCorner = (bgCorner - marqueeInset).coerceAtLeast(0f)
        marqueePath.reset()
        marqueePath.addRoundRect(
            marqueeInset, marqueeInset, width - marqueeInset, height - marqueeInset,
            marqueeCorner, marqueeCorner, Path.Direction.CW
        )
        marqueeMeasure = PathMeasure(marqueePath, false)
        marqueePerimeter = marqueeMeasure.length
        marqueePaint.strokeWidth = dp(2f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // 基础不透明度 235（略带通透），再乘以用户透明度
        val effectiveBgAlpha = (235 * bgAlpha / 255f).toInt().coerceIn(0, 255)
        val light = isLightColor(bgColor)

        // 1. 背景（随透明度变化，颜色完全自定义）
        bgPaint.color = bgColor
        bgPaint.alpha = effectiveBgAlpha
        canvas.drawRoundRect(bgRect, bgCorner, bgCorner, bgPaint)

        // 2. 边框黑线（随背景一起淡化）。浅色背景用淡黑、深色背景用淡白，保证可见
        trackPaint.color = if (light) 0x22000000 else 0x33FFFFFF
        trackPaint.alpha = effectiveBgAlpha
        if (trackPerimeter > 0f) canvas.drawPath(trackPath, trackPaint)

        // 3. 跑马灯亮弧（完全不透明，不受透明度影响；走内缩路径，不与边框重叠）
        if (marqueePerimeter > 0f) {
            val tail = 0.14f
            val head = secondProgress
            val start = (head - tail + 1f) % 1f
            val segment = buildSegment(start, head)
            applyMarqueeShader(start, head)
            marqueePaint.alpha = 255
            canvas.drawPath(segment, marqueePaint)
        }

        // 4. 时间文字（完全不透明，颜色由调用方按状态传入，与透明度无关）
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
        val len = marqueePerimeter
        if (start <= head) {
            marqueeMeasure.getSegment(start * len, head * len, segmentPath, true)
        } else {
            marqueeMeasure.getSegment(start * len, len, segmentPath, true)
            marqueeMeasure.getSegment(0f, head * len, wrapSegmentPath, true)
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
        val len = marqueePerimeter
        val tailPos = FloatArray(2)
        val headPos = FloatArray(2)
        marqueeMeasure.getPosTan(start * len, tailPos, null)
        marqueeMeasure.getPosTan(head * len, headPos, null)
        val tailColor = marqueeColor and 0x00FFFFFF
        marqueePaint.shader = LinearGradient(
            tailPos[0], tailPos[1], headPos[0], headPos[1],
            intArrayOf(tailColor, marqueeColor), null, Shader.TileMode.CLAMP
        )
    }

    companion object {
        /** 判断颜色是否偏亮，用于选择对比色文字 / 边框。 */
        fun isLightColor(color: Int): Boolean {
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)
            return (0.299 * r + 0.587 * g + 0.114 * b) > 170.0
        }
    }
}
