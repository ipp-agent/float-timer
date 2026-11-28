package com.ippceo.floattimer

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.max

enum class TimerMode(val label: String) {
    COUNTDOWN("倒计时")
}

/** 计时结束时的桌面通知文案。 */
data class CompletionMessage(val title: String, val text: String)

data class TimerSnapshot(
    val text: String,
    val progress: Float,
    val sub: String,
    val finished: Boolean,
    val running: Boolean
)

/**
 * Shared, persisted timer state used by both the Activity and the foreground service.
 *
 * All time-dependent logic goes through [nowProvider] so the state machine can be
 * exercised by plain JVM unit tests without Android or Robolectric.
 */
object TimerStore {

    private const val PREFS = "floattimer_state"
    private const val DEFAULT_COUNTDOWN_MINUTES = 25
    internal const val MAX_MINUTES = 180
    private const val MIN_ALPHA = 0
    private const val DEFAULT_ALPHA = 50
    // ARGB：亮青色（#3AD6FF）。用纯 Int 字面量，避免类初始化依赖 Android 框架，保证可在 JVM 单测。
    private val DEFAULT_MARQUEE_COLOR = 0xFF3AD6FF.toInt()
    // 浮窗默认背景色（深蓝灰 #151824），不跟随应用深浅色主题，可由用户自定义。
    private val DEFAULT_OVERLAY_BG = 0xFF151824.toInt()

    private lateinit var prefs: SharedPreferences

    internal var nowProvider: () -> Long = { System.currentTimeMillis() }

    var mode: TimerMode = TimerMode.COUNTDOWN
    var running: Boolean = false
    var endAt: Long = 0L
    var remainingMs: Long = DEFAULT_COUNTDOWN_MINUTES * 60_000L

    var countdownMinutes: Int = DEFAULT_COUNTDOWN_MINUTES

    /** 1 = 单次，0 = 无限循环，n > 1 = 共 n 轮。 */
    var repeatTotal: Int = 1
    var repeatIndex: Int = 0

    var sound: Boolean = true
    var vibration: Boolean = true
    var notifications: Boolean = true
    var darkTheme: Boolean = false
    var overlayX: Int = 0
    var overlayY: Int = 120
    var overlayAlpha: Int = DEFAULT_ALPHA
    var marqueeColor: Int = DEFAULT_MARQUEE_COLOR
    var marqueeGradient: Boolean = true
    var overlayBgColor: Int = DEFAULT_OVERLAY_BG

    fun load(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        running = prefs.getBoolean("running", false)
        endAt = prefs.getLong("endAt", 0L)
        remainingMs = prefs.getLong("remainingMs", DEFAULT_COUNTDOWN_MINUTES * 60_000L)
        countdownMinutes = prefs.getInt("countdownMinutes", DEFAULT_COUNTDOWN_MINUTES)
        repeatTotal = prefs.getInt("repeatTotal", 1)
        repeatIndex = prefs.getInt("repeatIndex", 0)
        sound = prefs.getBoolean("sound", true)
        vibration = prefs.getBoolean("vibration", true)
        notifications = prefs.getBoolean("notifications", true)
        darkTheme = prefs.getBoolean("darkTheme", false)
        overlayX = prefs.getInt("overlayX", 0)
        overlayY = prefs.getInt("overlayY", 120)
        overlayAlpha = prefs.getInt("overlayAlpha", DEFAULT_ALPHA)
        marqueeColor = prefs.getInt("marqueeColor", DEFAULT_MARQUEE_COLOR)
        marqueeGradient = prefs.getBoolean("marqueeGradient", true)
        overlayBgColor = prefs.getInt("overlayBgColor", DEFAULT_OVERLAY_BG)
    }

    fun save() {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putBoolean("running", running)
            .putLong("endAt", endAt)
            .putLong("remainingMs", remainingMs)
            .putInt("countdownMinutes", countdownMinutes)
            .putInt("repeatTotal", repeatTotal)
            .putInt("repeatIndex", repeatIndex)
            .putBoolean("sound", sound)
            .putBoolean("vibration", vibration)
            .putBoolean("notifications", notifications)
            .putBoolean("darkTheme", darkTheme)
            .putInt("overlayX", overlayX)
            .putInt("overlayY", overlayY)
            .putInt("overlayAlpha", overlayAlpha)
            .putInt("marqueeColor", marqueeColor)
            .putBoolean("marqueeGradient", marqueeGradient)
            .putInt("overlayBgColor", overlayBgColor)
            .apply()
    }

    fun currentDurationMs(): Long = countdownMinutes * 60_000L

    fun currentRemainingMs(): Long = if (running) max(0L, endAt - nowProvider()) else remainingMs

    fun snapshot(): TimerSnapshot {
        val ms = currentRemainingMs()
        return TimerSnapshot(
            text = formatClock(ms),
            progress = (ms / max(1L, currentDurationMs()).toFloat()).coerceIn(0f, 1f),
            sub = countdownSubtitle(),
            finished = !running && ms <= 0L,
            running = running
        )
    }

    fun completionMessage(): CompletionMessage {
        val total = repeatTotal
        return when {
            total == 0 -> CompletionMessage("倒计时结束", "第 ${repeatIndex.coerceAtLeast(1)} 轮完成，循环继续")
            total > 1 && repeatIndex in 1 until total ->
                CompletionMessage("第 $repeatIndex/$total 轮结束", "下一轮 $countdownMinutes 分钟")
            total > 1 -> CompletionMessage("倒计时结束", "已完成 $total 轮倒计时")
            else -> CompletionMessage("倒计时结束", "时间到，休息一下吧")
        }
    }

    private fun countdownSubtitle(): String {
        val base = "倒计时 · $countdownMinutes 分钟"
        if (!running && remainingMs <= 0L) {
            return if (repeatTotal > 1) "倒计时 · 已完成 $repeatTotal 轮" else "$base · 已结束"
        }
        return when {
            repeatTotal == 0 -> "$base · 循环第 ${repeatIndex + 1} 轮"
            repeatTotal > 1 -> "$base · 第 ${(repeatIndex + 1).coerceAtMost(repeatTotal)}/$repeatTotal 轮"
            else -> base
        }
    }

    fun toggle() {
        val now = nowProvider()
        if (running) {
            remainingMs = max(0L, endAt - now)
            running = false
        } else {
            if (remainingMs <= 0L) remainingMs = currentDurationMs()
            endAt = now + remainingMs
            running = true
        }
        save()
    }

    fun reset() {
        running = false
        endAt = 0L
        repeatIndex = 0
        remainingMs = currentDurationMs()
        save()
    }

    /** 0 = 无限循环，1 = 单次，n > 1 = n 轮。 */
    fun applyRepeat(total: Int) {
        repeatTotal = when {
            total <= 0 -> 0
            total == 1 -> 1
            else -> total
        }
        repeatIndex = 0
        save()
    }

    fun applyOverlayAlpha(percent: Int) {
        overlayAlpha = percent.coerceIn(MIN_ALPHA, 100)
        save()
    }

    /**
     * 浮窗边框跑马灯进度：已计时时长在当前分钟内的比例（0~1），一圈正好一分钟。
     * 未开始 / 已暂停时 remainingMs 不变，进度自然冻结，因此跑马灯不会动。
     */
    fun marqueeProgress(): Float {
        val elapsed = (currentDurationMs() - currentRemainingMs()).coerceAtLeast(0L)
        return (elapsed % 60_000L) / 60_000f
    }

    /** 延长或缩短当前倒计时（整分钟），供通知栏 +1 分钟使用。 */
    fun adjustMinutes(delta: Int) {
        val now = nowProvider()
        if (running) {
            endAt = (endAt + delta * 60_000L).coerceAtLeast(now + 1_000L)
        } else {
            remainingMs = (remainingMs + delta * 60_000L)
                .coerceIn(1_000L, MAX_MINUTES * 60_000L)
        }
        save()
    }

    /** 倒计时结束时自动进入下一轮（若还未跑完）；否则停在 00:00。 */
    fun checkCompletion(): Boolean {
        if (!running) return false
        val now = nowProvider()
        if (endAt == 0L || now < endAt) return false

        if (repeatTotal != 1) {
            val hasNextRound = repeatTotal == 0 || repeatIndex + 1 < repeatTotal
            if (hasNextRound) {
                repeatIndex += 1
                remainingMs = currentDurationMs()
                endAt = now + remainingMs
                running = true
                save()
                return true
            }
            repeatIndex = 0
        }
        running = false
        remainingMs = 0L
        endAt = 0L
        save()
        return true
    }

    private fun pad(value: Long): String = value.toString().padStart(2, '0')

    internal fun formatClock(ms: Long): String {
        val total = (max(0L, ms) + 999) / 1000
        return pad(total / 60) + ":" + pad(total % 60)
    }

    /** Restores defaults so the state machine can be tested in isolation. */
    internal fun resetForTest() {
        mode = TimerMode.COUNTDOWN
        running = false
        endAt = 0L
        remainingMs = DEFAULT_COUNTDOWN_MINUTES * 60_000L
        countdownMinutes = DEFAULT_COUNTDOWN_MINUTES
        repeatTotal = 1
        repeatIndex = 0
        sound = true
        vibration = true
        notifications = true
        darkTheme = false
        overlayX = 0
        overlayY = 120
        overlayAlpha = DEFAULT_ALPHA
        marqueeColor = DEFAULT_MARQUEE_COLOR
        marqueeGradient = true
        overlayBgColor = DEFAULT_OVERLAY_BG
        nowProvider = { System.currentTimeMillis() }
    }
}
