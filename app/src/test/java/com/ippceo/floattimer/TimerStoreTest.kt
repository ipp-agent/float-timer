package com.ippceo.floattimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimerStoreTest {

    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        TimerStore.resetForTest()
        now = 1_700_000_000_000L
        TimerStore.nowProvider = { now }
    }

    /* ---------------- formatting ---------------- */

    @Test
    fun `clock formatting rounds partial seconds up`() {
        assertEquals("00:00", TimerStore.formatClock(0))
        assertEquals("00:01", TimerStore.formatClock(1))
        assertEquals("00:01", TimerStore.formatClock(999))
        assertEquals("00:01", TimerStore.formatClock(1_000))
        assertEquals("01:00", TimerStore.formatClock(59_001))
        assertEquals("25:00", TimerStore.formatClock(25 * 60_000L))
        assertEquals("00:00", TimerStore.formatClock(-5))
    }

    @Test
    fun `stopwatch formatting keeps centiseconds`() {
        assertEquals("00:00.00", TimerStore.formatStopwatch(0))
        assertEquals("00:01.23", TimerStore.formatStopwatch(1_234))
        assertEquals("01:02.03", TimerStore.formatStopwatch(62_030))
        assertEquals("10:00.00", TimerStore.formatStopwatch(600_000))
    }

    /* ---------------- countdown ---------------- */

    @Test
    fun `countdown counts down from the absolute end time`() {
        TimerStore.countdownMinutes = 10
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.toggle()
        assertTrue(TimerStore.running)

        now += 60_000
        val snapshot = TimerStore.snapshot()
        assertEquals("09:00", snapshot.text)
        assertEquals(0.9f, snapshot.progress, 0.001f)
        assertTrue(snapshot.running)
        assertFalse(snapshot.finished)
    }

    @Test
    fun `pausing countdown freezes the remaining time`() {
        TimerStore.countdownMinutes = 2
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.toggle()
        now += 30_000
        TimerStore.toggle()

        assertEquals(90_000L, TimerStore.remainingMs)
        now += 5 * 60_000
        assertEquals("01:30", TimerStore.snapshot().text)
        assertFalse(TimerStore.snapshot().running)
    }

    @Test
    fun `countdown completion stops and marks finished`() {
        TimerStore.countdownMinutes = 1
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.toggle()

        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
        assertFalse(TimerStore.running)
        assertEquals(0L, TimerStore.remainingMs)
        assertTrue(TimerStore.snapshot().finished)
        assertEquals("00:00", TimerStore.snapshot().text)
        assertFalse(TimerStore.checkCompletion())
    }

    @Test
    fun `repeating countdown advances rounds and stops after the last`() {
        TimerStore.countdownMinutes = 1
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.applyRepeat(3)
        TimerStore.autoStart = true
        TimerStore.toggle()

        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
        assertEquals(1, TimerStore.repeatIndex)
        assertTrue(TimerStore.running)

        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
        assertEquals(2, TimerStore.repeatIndex)
        assertTrue(TimerStore.running)

        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
        assertEquals(0, TimerStore.repeatIndex)
        assertFalse(TimerStore.running)
        assertEquals(0L, TimerStore.remainingMs)
    }

    @Test
    fun `repeating countdown waits for manual start when auto start is off`() {
        TimerStore.countdownMinutes = 1
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.applyRepeat(3)
        TimerStore.autoStart = false
        TimerStore.toggle()

        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
        assertEquals(1, TimerStore.repeatIndex)
        assertFalse(TimerStore.running)
        assertEquals(60_000L, TimerStore.remainingMs)

        TimerStore.toggle()
        assertTrue(TimerStore.running)
    }

    @Test
    fun `endless repeat keeps restarting`() {
        TimerStore.countdownMinutes = 1
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.applyRepeat(0)
        TimerStore.autoStart = true
        TimerStore.toggle()

        repeat(5) {
            now = TimerStore.endAt
            assertTrue(TimerStore.checkCompletion())
            assertTrue(TimerStore.running)
        }
        assertEquals(5, TimerStore.repeatIndex)
    }

    @Test
    fun `countdown subtitle shows repeat progress`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.countdownMinutes = 5
        TimerStore.remainingMs = 300_000
        TimerStore.repeatTotal = 3
        TimerStore.repeatIndex = 1
        assertTrue(TimerStore.snapshot().sub.contains("第 2/3 轮"))

        TimerStore.repeatTotal = 0
        TimerStore.repeatIndex = 4
        assertTrue(TimerStore.snapshot().sub.contains("循环第 5 轮"))
    }

    /* ---------------- stopwatch ---------------- */

    @Test
    fun `stopwatch lap records splits newest first`() {
        TimerStore.mode = TimerMode.STOPWATCH
        TimerStore.toggle()

        now += 1_234
        TimerStore.addLap()
        now += 766
        TimerStore.addLap()

        assertEquals(listOf(766L, 1_234L), TimerStore.laps)
        assertEquals("00:02.00", TimerStore.snapshot().text)
        assertEquals(2_000f / 60_000f, TimerStore.snapshot().progress, 0.0001f)
    }

    @Test
    fun `stopwatch pause and resume keep accumulated elapsed time`() {
        TimerStore.mode = TimerMode.STOPWATCH
        TimerStore.toggle()
        now += 2_000
        TimerStore.toggle()
        assertEquals(2_000L, TimerStore.elapsedMs)

        now += 10_000
        assertEquals("00:02.00", TimerStore.snapshot().text)

        TimerStore.toggle()
        now += 1_000
        assertEquals("00:03.00", TimerStore.snapshot().text)
    }

    @Test
    fun `add lap is ignored outside stopwatch mode`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.addLap()
        assertTrue(TimerStore.laps.isEmpty())
    }

    /* ---------------- pomodoro ---------------- */

    @Test
    fun `pomodoro work moves to short break then next work session`() {
        startPomodoro()

        finishCurrentPhase()
        assertEquals(PomodoroPhase.SHORT, TimerStore.phase)
        assertEquals(1, TimerStore.session)
        assertTrue(TimerStore.running)

        finishCurrentPhase()
        assertEquals(PomodoroPhase.WORK, TimerStore.phase)
        assertEquals(2, TimerStore.session)
    }

    @Test
    fun `pomodoro uses a long break after every fourth work session`() {
        startPomodoro()

        repeat(3) {
            finishCurrentPhase()
            finishCurrentPhase()
        }
        assertEquals(4, TimerStore.session)
        assertEquals(PomodoroPhase.WORK, TimerStore.phase)

        finishCurrentPhase()
        assertEquals(PomodoroPhase.LONG, TimerStore.phase)
        assertEquals(4, TimerStore.session)

        finishCurrentPhase()
        assertEquals(PomodoroPhase.WORK, TimerStore.phase)
        assertEquals(5, TimerStore.session)
    }

    /* ---------------- mode switching and reset ---------------- */

    @Test
    fun `switching mode pauses the countdown and starts the new mode fresh`() {
        TimerStore.countdownMinutes = 10
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.toggle()
        now += 5_000

        TimerStore.switchMode(TimerMode.STOPWATCH)
        assertEquals(TimerMode.STOPWATCH, TimerStore.mode)
        assertFalse(TimerStore.running)
        assertEquals(TimerStore.currentDurationMs(), TimerStore.remainingMs)
    }

    @Test
    fun `switching back to stopwatch keeps elapsed time`() {
        TimerStore.mode = TimerMode.STOPWATCH
        TimerStore.toggle()
        now += 2_000

        TimerStore.switchMode(TimerMode.COUNTDOWN)
        assertEquals(2_000L, TimerStore.elapsedMs)
        assertFalse(TimerStore.running)

        TimerStore.switchMode(TimerMode.STOPWATCH)
        assertEquals(2_000L, TimerStore.elapsedMs)
    }

    @Test
    fun `switching into pomodoro restarts at the first work session`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.phase = PomodoroPhase.LONG
        TimerStore.session = 9

        TimerStore.switchMode(TimerMode.POMODORO)
        assertEquals(PomodoroPhase.WORK, TimerStore.phase)
        assertEquals(1, TimerStore.session)
        assertEquals(25 * 60_000L, TimerStore.remainingMs)
    }

    @Test
    fun `reset clears laps pomodoro progression and repeat index`() {
        TimerStore.mode = TimerMode.POMODORO
        TimerStore.phase = PomodoroPhase.LONG
        TimerStore.session = 5
        TimerStore.repeatTotal = 3
        TimerStore.repeatIndex = 2
        TimerStore.laps.add(1_000)
        TimerStore.running = true
        TimerStore.endAt = now + 10_000

        TimerStore.reset()

        assertFalse(TimerStore.running)
        assertEquals(0L, TimerStore.endAt)
        assertTrue(TimerStore.laps.isEmpty())
        assertEquals(PomodoroPhase.WORK, TimerStore.phase)
        assertEquals(1, TimerStore.session)
        assertEquals(0, TimerStore.repeatIndex)
        assertEquals(25 * 60_000L, TimerStore.remainingMs)
    }

    /* ---------------- quick actions ---------------- */

    @Test
    fun `adjust minutes changes remaining time while paused`() {
        TimerStore.countdownMinutes = 10
        TimerStore.remainingMs = 10 * 60_000L

        TimerStore.adjustMinutes(1)
        assertEquals(11 * 60_000L, TimerStore.remainingMs)
        TimerStore.adjustMinutes(-2)
        assertEquals(9 * 60_000L, TimerStore.remainingMs)
        assertEquals("09:00", TimerStore.snapshot().text)
    }

    @Test
    fun `adjust minutes extends a running countdown and clamps at one second`() {
        TimerStore.countdownMinutes = 10
        TimerStore.remainingMs = 10 * 60_000L
        TimerStore.toggle()

        TimerStore.adjustMinutes(1)
        assertEquals("11:00", TimerStore.snapshot().text)

        TimerStore.adjustMinutes(-100)
        assertEquals(now + 1_000L, TimerStore.endAt)
        assertEquals("00:01", TimerStore.snapshot().text)
    }

    @Test
    fun `adjust minutes is a no-op for stopwatch`() {
        TimerStore.mode = TimerMode.STOPWATCH
        TimerStore.elapsedMs = 1_000
        TimerStore.adjustMinutes(5)
        assertEquals(1_000L, TimerStore.elapsedMs)
        assertEquals(0L, TimerStore.endAt)
    }

    @Test
    fun `applying a preset switches to countdown and resets it`() {
        TimerStore.mode = TimerMode.STOPWATCH
        TimerStore.running = true
        TimerStore.startedAt = now
        TimerStore.repeatIndex = 2

        TimerStore.applyCountdownMinutes(5)

        assertEquals(TimerMode.COUNTDOWN, TimerStore.mode)
        assertFalse(TimerStore.running)
        assertEquals(5, TimerStore.countdownMinutes)
        assertEquals(5 * 60_000L, TimerStore.remainingMs)
        assertEquals(0, TimerStore.repeatIndex)
    }

    @Test
    fun `apply repeat normalises values`() {
        TimerStore.applyRepeat(3)
        assertEquals(3, TimerStore.repeatTotal)
        TimerStore.applyRepeat(0)
        assertEquals(0, TimerStore.repeatTotal)
        TimerStore.applyRepeat(1)
        assertEquals(1, TimerStore.repeatTotal)
        TimerStore.applyRepeat(-5)
        assertEquals(0, TimerStore.repeatTotal)
    }

    @Test
    fun `overlay alpha accepts the full zero to hundred range`() {
        TimerStore.applyOverlayAlpha(100)
        assertEquals(100, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(150)
        assertEquals(100, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(37)
        assertEquals(37, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(0)
        assertEquals(0, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(-5)
        assertEquals(0, TimerStore.overlayAlpha)
    }

    /* ---------------- completion notification text ---------------- */

    @Test
    fun `single countdown completion has its own notification text`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.repeatTotal = 1
        val message = TimerStore.completionMessage()
        assertEquals("倒计时结束", message.title)
        assertTrue(message.text.contains("休息"))
    }

    @Test
    fun `repeating countdown notification reports finished rounds`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.repeatTotal = 3
        TimerStore.repeatIndex = 1
        var message = TimerStore.completionMessage()
        assertEquals("第 1/3 轮结束", message.title)
        assertTrue(message.text.contains("下一轮"))

        TimerStore.repeatIndex = 0
        message = TimerStore.completionMessage()
        assertEquals("倒计时结束", message.title)
        assertTrue(message.text.contains("3 轮"))
    }

    @Test
    fun `endless repeat notification keeps cycling`() {
        TimerStore.mode = TimerMode.COUNTDOWN
        TimerStore.repeatTotal = 0
        TimerStore.repeatIndex = 2
        val message = TimerStore.completionMessage()
        assertEquals("倒计时结束", message.title)
        assertTrue(message.text.contains("第 2 轮"))
    }

    @Test
    fun `pomodoro notification text depends on the next phase`() {
        TimerStore.mode = TimerMode.POMODORO
        TimerStore.phase = PomodoroPhase.SHORT
        TimerStore.phaseMinutes[PomodoroPhase.SHORT] = 5
        var message = TimerStore.completionMessage()
        assertEquals("专注结束", message.title)
        assertTrue(message.text.contains("短休息"))
        assertTrue(message.text.contains("5"))

        TimerStore.phase = PomodoroPhase.WORK
        TimerStore.phaseMinutes[PomodoroPhase.WORK] = 25
        message = TimerStore.completionMessage()
        assertEquals("休息结束", message.title)
        assertTrue(message.text.contains("专注"))
        assertTrue(message.text.contains("25"))
    }

    @Test
    fun `stopwatch has no completion alert`() {
        TimerStore.mode = TimerMode.STOPWATCH
        assertEquals(CompletionMessage("秒表", ""), TimerStore.completionMessage())
    }

    /* ---------------- helpers ---------------- */

    private fun startPomodoro() {
        TimerStore.mode = TimerMode.POMODORO
        TimerStore.phase = PomodoroPhase.WORK
        TimerStore.session = 1
        TimerStore.phaseMinutes[PomodoroPhase.WORK] = 25
        TimerStore.phaseMinutes[PomodoroPhase.SHORT] = 5
        TimerStore.phaseMinutes[PomodoroPhase.LONG] = 15
        TimerStore.remainingMs = TimerStore.currentDurationMs()
        TimerStore.toggle()
    }

    private fun finishCurrentPhase() {
        assertTrue(TimerStore.running)
        now = TimerStore.endAt
        assertTrue(TimerStore.checkCompletion())
    }
}
