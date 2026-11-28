package com.ippceo.floattimer

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.max

enum class TimerMode { COUNTDOWN, STOPWATCH, POMODORO }
enum class PomodoroPhase(val label: String) {
    WORK("专注时间"), SHORT("短休息"), LONG("长休息")
}

data class TimerSnapshot(
    val text: String,
    val progress: Float,
    val sub: String,
    val finished: Boolean,
    val running: Boolean
)

/** Shared, persisted timer state used by both the Activity and the foreground service. */
object TimerStore {

    private const val PREFS = "floattimer_state"
    private lateinit var prefs: SharedPreferences

    var mode: TimerMode = TimerMode.COUNTDOWN
    var running: Boolean = false
    var endAt: Long = 0L
    var remainingMs: Long = 25 * 60_000L
    var elapsedMs: Long = 0L
    var startedAt: Long = 0L
    var laps: MutableList<Long> = mutableListOf()

    var phase: PomodoroPhase = PomodoroPhase.WORK
    var session: Int = 1
    var countdownMinutes: Int = 25
    val phaseMinutes: MutableMap<PomodoroPhase, Int> = mutableMapOf(
        PomodoroPhase.WORK to 25,
        PomodoroPhase.SHORT to 5,
        PomodoroPhase.LONG to 15
    )

    var sound: Boolean = true
    var vibration: Boolean = true
    var notifications: Boolean = true
    var autoStart: Boolean = true
    var darkTheme: Boolean = true
    var overlayX: Int = 0
    var overlayY: Int = 120

    fun load(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching { TimerMode.valueOf(prefs.getString("mode", "COUNTDOWN") ?: "COUNTDOWN") }
            .getOrDefault(TimerMode.COUNTDOWN)
        phase = runCatching { PomodoroPhase.valueOf(prefs.getString("phase", "WORK") ?: "WORK") }
            .getOrDefault(PomodoroPhase.WORK)
        running = prefs.getBoolean("running", false)
        endAt = prefs.getLong("endAt", 0L)
        remainingMs = prefs.getLong("remainingMs", 25 * 60_000L)
        elapsedMs = prefs.getLong("elapsedMs", 0L)
        startedAt = prefs.getLong("startedAt", 0L)
        session = prefs.getInt("session", 1)
        countdownMinutes = prefs.getInt("countdownMinutes", 25)
        phaseMinutes[PomodoroPhase.WORK] = prefs.getInt("pomoWork", 25)
        phaseMinutes[PomodoroPhase.SHORT] = prefs.getInt("pomoShort", 5)
        phaseMinutes[PomodoroPhase.LONG] = prefs.getInt("pomoLong", 15)
        laps = (prefs.getString("laps", "") ?: "")
            .split(",")
            .filter { it.isNotBlank() }
            .mapNotNull { it.toLongOrNull() }
            .toMutableList()
        sound = prefs.getBoolean("sound", true)
        vibration = prefs.getBoolean("vibration", true)
        notifications = prefs.getBoolean("notifications", true)
        autoStart = prefs.getBoolean("autoStart", true)
        darkTheme = prefs.getBoolean("darkTheme", true)
        overlayX = prefs.getInt("overlayX", 0)
        overlayY = prefs.getInt("overlayY", 120)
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
            .putString("laps", laps.take(20).joinToString(","))
            .putBoolean("sound", sound)
            .putBoolean("vibration", vibration)
            .putBoolean("notifications", notifications)
            .putBoolean("autoStart", autoStart)
            .putBoolean("darkTheme", darkTheme)
            .putInt("overlayX", overlayX)
            .putInt("overlayY", overlayY)
            .apply()
    }

    fun currentDurationMs(): Long =
        if (mode == TimerMode.POMODORO) (phaseMinutes[phase] ?: 25) * 60_000L
        else countdownMinutes * 60_000L

    fun snapshot(): TimerSnapshot {
        val now = System.currentTimeMillis()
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
        val sub = if (mode == TimerMode.COUNTDOWN) {
            "倒计时 · $countdownMinutes 分钟"
        } else {
            "第 $session 轮 · ${phase.label}"
        }
        return TimerSnapshot(
            text = formatClock(ms),
            progress = ms / max(1L, currentDurationMs()).toFloat(),
            sub = sub,
            finished = !running && ms <= 0L,
            running = running
        )
    }

    fun toggle() {
        val now = System.currentTimeMillis()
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
        remainingMs = currentDurationMs()
        laps.clear()
        save()
    }

    fun addLap() {
        if (mode != TimerMode.STOPWATCH) return
        val now = System.currentTimeMillis()
        val total = elapsedMs + if (running) max(0L, now - startedAt) else 0L
        val previous = laps.sum()
        laps.add(0, max(0L, total - previous))
        if (laps.size > 20) laps = laps.take(20).toMutableList()
        save()
    }

    fun switchMode(newMode: TimerMode) {
        if (mode == newMode) return
        if (running) {
            val now = System.currentTimeMillis()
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
        remainingMs = currentDurationMs()
        save()
    }

    /** Returns true when a countdown/pomodoro phase just finished. */
    fun checkCompletion(): Boolean {
        if (!running || mode == TimerMode.STOPWATCH) return false
        if (endAt == 0L || System.currentTimeMillis() < endAt) return false

        if (mode == TimerMode.COUNTDOWN) {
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

    private fun formatClock(ms: Long): String {
        val total = (ms + 999) / 1000
        return pad(total / 60) + ":" + pad(total % 60)
    }

    private fun formatStopwatch(ms: Long): String {
        val minutes = ms / 60_000L
        val seconds = (ms % 60_000L) / 1000L
        val cs = (ms % 1000L) / 10L
        return pad(minutes) + ":" + pad(seconds) + "." + pad(cs)
    }
}
