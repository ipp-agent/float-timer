package com.ippceo.floattimer

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.max

enum class TimerMode(val label: String) {
    COUNTDOWN("倒计时"), STOPWATCH("秒表"), POMODORO("番茄钟")
}
enum class PomodoroPhase(val label: String) {
    WORK("专注时间"), SHORT("短休息"), LONG("长休息")
}

/** 计时结束时的桌面通知文案，随当前模式变化。 */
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
    // ARGB：亮青色（#3AD6FF）。用纯 Int 字面量，避免 TimerStore 类初始化依赖 Android 框架，保证可在 JVM 单测。
    private val DEFAULT_MARQUEE_COLOR = 0xFF3AD6FF.toInt()

    private lateinit var prefs: SharedPreferences

    internal var nowProvider: () -> Long = { System.currentTimeMillis() }

    var mode: TimerMode = TimerMode.COUNTDOWN
    var running: Boolean = false
    var endAt: Long = 0L
    var remainingMs: Long = DEFAULT_COUNTDOWN_MINUTES * 60_000L
    var elapsedMs: Long = 0L
    var startedAt: Long = 0L
    var laps: MutableList<Long> = mutableListOf()

    var phase: PomodoroPhase = PomodoroPhase.WORK
    var session: Int = 1
    var countdownMinutes: Int = DEFAULT_COUNTDOWN_MINUTES
    val phaseMinutes: MutableMap<PomodoroPhase, Int> = mutableMapOf(
        PomodoroPhase.WORK to 25,
        PomodoroPhase.SHORT to 5,
        PomodoroPhase.LONG to 15
    )

    /** 1 = single run, 0 = endless, n > 1 = n rounds before stopping. */
    var repeatTotal: Int = 1
    var repeatIndex: Int = 0

    var sound: Boolean = true
    var vibration: Boolean = true
    var notifications: Boolean = true
    var autoStart: Boolean = true
    var darkTheme: Boolean = false
    var overlayX: Int = 0
    var overlayY: Int = 120
    var overlayAlpha: Int = 100
    var marqueeColor: Int = DEFAULT_MARQUEE_COLOR
    var marqueeGradient: Boolean = true

    fun load(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching { TimerMode.valueOf(prefs.getString("mode", "COUNTDOWN") ?: "COUNTDOWN") }
            .getOrDefault(TimerMode.COUNTDOWN)
        phase = runCatching { PomodoroPhase.valueOf(prefs.getString("phase", "WORK") ?: "WORK") }
            .getOrDefault(PomodoroPhase.WORK)
        running = prefs.getBoolean("running", false)
        endAt = prefs.getLong("endAt", 0L)
        remainingMs = prefs.getLong("remainingMs", DEFAULT_COUNTDOWN_MINUTES * 60_000L)
        elapsedMs = prefs.getLong("elapsedMs", 0L)
        startedAt = prefs.getLong("startedAt", 0L)
        session = prefs.getInt("session", 1)
        countdownMinutes = prefs.getInt("countdownMinutes", DEFAULT_COUNTDOWN_MINUTES)
        phaseMinutes[PomodoroPhase.WORK] = prefs.getInt("pomoWork", 25)
        phaseMinutes[PomodoroPhase.SHORT] = prefs.getInt("pomoShort", 5)
        phaseMinutes[PomodoroPhase.LONG] = prefs.getInt("pomoLong", 15)
        repeatTotal = prefs.getInt("repeatTotal", 1)
        repeatIndex = prefs.getInt("repeatIndex", 0)
        laps = (prefs.getString("laps", "") ?: "")
            .split(",")
            .filter { it.isNotBlank() }
            .mapNotNull { it.toLongOrNull() }
            .toMutableList()
        sound = prefs.getBoolean("sound", true)
        vibration = prefs.getBoolean("vibration", true)
        notifications = prefs.getBoolean("notifications", true)
        autoStart = prefs.getBoolean("autoStart", true)
        darkTheme = prefs.getBoolean("darkTheme", false)
        overlayX = prefs.getInt("overlayX", 0)
        overlayY = prefs.getInt("overlayY", 120)
        overlayAlpha = prefs.getInt("overlayAlpha", 100)
        marqueeColor = prefs.getInt("marqueeColor", DEFAULT_MARQUEE_COLOR)
        marqueeGradient = prefs.getBoolean("marqueeGradient", true)
    }

    fun save() {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .putString("mode", mode.name)
            .putString("phase", phase.name)
            .putBoolean("running", running)
            .putLong("endAt", endAt)
            .putLong("remainingMs", remainingMs)
            .putLong("elapsedMs", elapsedMs)
            .putLong("startedAt", startedAt)
            .putInt("session", session)
            .putInt("countdownMinutes", countdownMinutes)
            .putInt("pomoWork", phaseMinutes[PomodoroPhase.WORK] ?: 25)
            .putInt("pomoShort", phaseMinutes[PomodoroPhase.SHORT] ?: 5)
            .putInt("pomoLong", phaseMinutes[PomodoroPhase.LONG] ?: 15)
            .putInt("repeatTotal", repeatTotal)
            .putInt("repeatIndex", repeatIndex)
            .putString("laps", laps.take(20).joinToString(","))
            .putBoolean("sound", sound)
            .putBoolean("vibration", vibration)
            .putBoolean("notifications", notifications)
            .putBoolean("autoStart", autoStart)
            .putBoolean("darkTheme", darkTheme)
            .putInt("overlayX", overlayX)
            .putInt("overlayY", overlayY)
            .putInt("overlayAlpha", overlayAlpha)
            .putInt("marqueeColor", marqueeColor)
            .putBoolean("marqueeGradient", marqueeGradient)
            .apply()
    }

    fun currentDurationMs(): Long =
        if (mode == TimerMode.POMODORO) (phaseMinutes[phase] ?: 25) * 60_000L
        else countdownMinutes * 60_000L

    fun snapshot(): TimerSnapshot {
        val now = nowProvider()
        if (mode == TimerMode.STOPWATCH) {
            val ms = elapsedMs + if (running) max(0L, now - startedAt) else 0L
            return TimerSnapshot(
                text = formatStopwatch(ms),
                progress = (ms % 60_000L) / 60_000f,
                sub = "秒表 · ${laps.size} 次计次",
                finished = false,
                running = running
            )
        }
        val ms = if (running) max(0L, endAt - now) else remainingMs
        val sub = if (mode == TimerMode.COUNTDOWN) countdownSubtitle() else "第 $session 轮 · ${phase.label}"
        return TimerSnapshot(
            text = formatClock(ms),
            progress = (ms / max(1L, currentDurationMs()).toFloat()).coerceIn(0f, 1f),
            sub = sub,
            finished = !running && ms <= 0L,
            running = running
        )
    }

    /** 依据当前模式与阶段生成结束提醒文案，三种计时方式各不相同。 */
    fun completionMessage(): CompletionMessage = when (mode) {
        TimerMode.COUNTDOWN -> {
            val total = repeatTotal
            when {
                total == 0 -> CompletionMessage("倒计时结束", "第 ${repeatIndex.coerceAtLeast(1)} 轮完成，循环继续")
                total > 1 && repeatIndex in 1 until total ->
                    CompletionMessage("第 $repeatIndex/$total 轮结束", "下一轮 $countdownMinutes 分钟")
                total > 1 -> CompletionMessage("倒计时结束", "已完成 $total 轮倒计时")
                else -> CompletionMessage("倒计时结束", "时间到，休息一下吧")
            }
        }
        TimerMode.POMODORO -> {
            if (phase == PomodoroPhase.WORK) {
                CompletionMessage("休息结束", "开始专注 ${phaseMinutes[PomodoroPhase.WORK] ?: 25} 分钟")
            } else {
                CompletionMessage("专注结束", "接下来：${phase.label} ${phaseMinutes[phase] ?: 0} 分钟")
            }
        }
        TimerMode.STOPWATCH -> CompletionMessage("秒表", "")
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
            if (mode == TimerMode.STOPWATCH) {
                elapsedMs += max(0L, now - startedAt)
                startedAt = 0L
            } else {
                remainingMs = max(0L, endAt - now)
            }
            running = false
        } else {
            if (mode == TimerMode.STOPWATCH) {
                startedAt = now
            } else {
                if (remainingMs <= 0L) remainingMs = currentDurationMs()
                endAt = now + remainingMs
            }
            running = true
        }
        save()
    }

    fun reset() {
        running = false
        endAt = 0L
        startedAt = 0L
        elapsedMs = 0L
        laps.clear()
        phase = PomodoroPhase.WORK
        session = 1
        repeatIndex = 0
        remainingMs = currentDurationMs()
        save()
    }

    fun addLap() {
        if (mode != TimerMode.STOPWATCH) return
        val now = nowProvider()
        val total = elapsedMs + if (running) max(0L, now - startedAt) else 0L
        val previous = laps.sum()
        laps.add(0, max(0L, total - previous))
        if (laps.size > 20) laps = laps.take(20).toMutableList()
        save()
    }

    fun switchMode(newMode: TimerMode) {
        if (mode == newMode) return
        if (running) {
            val now = nowProvider()
            if (mode == TimerMode.STOPWATCH) {
                elapsedMs += max(0L, now - startedAt)
                startedAt = 0L
            } else {
                remainingMs = max(0L, endAt - now)
            }
            running = false
            endAt = 0L
        }
        mode = newMode
        if (newMode == TimerMode.POMODORO) {
            phase = PomodoroPhase.WORK
            session = 1
        }
        repeatIndex = 0
        remainingMs = currentDurationMs()
        save()
    }

    /** Quick preset from the main screen: switch to countdown and restart it. */
    fun applyCountdownMinutes(minutes: Int) {
        countdownMinutes = minutes.coerceIn(1, MAX_MINUTES)
        mode = TimerMode.COUNTDOWN
        running = false
        endAt = 0L
        startedAt = 0L
        elapsedMs = 0L
        repeatIndex = 0
        remainingMs = currentDurationMs()
        save()
    }

    /** 0 means endless, 1 means a single run, n > 1 means n rounds. */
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

    /** 浮窗边框跑马灯进度：当前分钟内已走过的比例（0~1），一圈正好一分钟。 */
    fun secondProgress(): Float = ((nowProvider() % 60_000L) / 60_000f).coerceIn(0f, 1f)

    /** Extend or shorten the current countdown / pomodoro phase by whole minutes. */
    fun adjustMinutes(delta: Int) {
        if (mode == TimerMode.STOPWATCH) return
        val now = nowProvider()
        if (running) {
            endAt = (endAt + delta * 60_000L).coerceAtLeast(now + 1_000L)
        } else {
            remainingMs = (remainingMs + delta * 60_000L)
                .coerceIn(1_000L, MAX_MINUTES * 60_000L)
        }
        save()
    }

    /** Returns true when a countdown/pomodoro phase just finished. */
    fun checkCompletion(): Boolean {
        if (!running || mode == TimerMode.STOPWATCH) return false
        val now = nowProvider()
        if (endAt == 0L || now < endAt) return false

        if (mode == TimerMode.COUNTDOWN) {
            if (repeatTotal != 1) {
                val hasNextRound = repeatTotal == 0 || repeatIndex + 1 < repeatTotal
                if (hasNextRound) {
                    repeatIndex += 1
                    remainingMs = currentDurationMs()
                    endAt = 0L
                    running = false
                    if (autoStart) {
                        endAt = now + remainingMs
                        running = true
                    }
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

        if (phase == PomodoroPhase.WORK) {
            phase = if (session % 4 == 0) PomodoroPhase.LONG else PomodoroPhase.SHORT
        } else {
            session += 1
            phase = PomodoroPhase.WORK
        }
        remainingMs = currentDurationMs()
        endAt = 0L
        running = false
        save()
        if (autoStart) toggle()
        return true
    }

    private fun pad(value: Long): String = value.toString().padStart(2, '0')

    internal fun formatClock(ms: Long): String {
        val total = (max(0L, ms) + 999) / 1000
        return pad(total / 60) + ":" + pad(total % 60)
    }

    internal fun formatStopwatch(ms: Long): String {
        val safe = max(0L, ms)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val cs = (safe % 1000L) / 10L
        return pad(minutes) + ":" + pad(seconds) + "." + pad(cs)
    }

    /** Restores defaults so the state machine can be tested in isolation. */
    internal fun resetForTest() {
        mode = TimerMode.COUNTDOWN
        running = false
        endAt = 0L
        remainingMs = DEFAULT_COUNTDOWN_MINUTES * 60_000L
        elapsedMs = 0L
        startedAt = 0L
        laps = mutableListOf()
        phase = PomodoroPhase.WORK
        session = 1
        countdownMinutes = DEFAULT_COUNTDOWN_MINUTES
        phaseMinutes[PomodoroPhase.WORK] = 25
        phaseMinutes[PomodoroPhase.SHORT] = 5
        phaseMinutes[PomodoroPhase.LONG] = 15
        repeatTotal = 1
        repeatIndex = 0
        sound = true
        vibration = true
        notifications = true
        autoStart = true
        darkTheme = false
        overlayX = 0
        overlayY = 120
        overlayAlpha = 100
        marqueeColor = DEFAULT_MARQUEE_COLOR
        marqueeGradient = true
        nowProvider = { System.currentTimeMillis() }
    }
}
