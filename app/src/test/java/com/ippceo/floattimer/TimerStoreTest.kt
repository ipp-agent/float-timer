package com.ippceo.floattimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimerStoreTest {

    @Before fun setUp() {
        TimerStore.resetForTest()
        TimerStore.nowProvider = { System.currentTimeMillis() }
    }

    /* ---------------- formatting ---------------- */

    @Test fun formatClock_pads_correctly() {
        assertEquals("00:00", TimerStore.formatClock(0))
        assertEquals("00:01", TimerStore.formatClock(1_000))
        assertEquals("01:00", TimerStore.formatClock(60_000))
        assertEquals("99:59", TimerStore.formatClock(99 * 60_000 + 59_000))
        assertEquals("00:00", TimerStore.formatClock(-1000))
    }

    /* ---------------- countdown ---------------- */

    @Test fun countdown_counts_down_from_the_absolute_end_time() {
        TimerStore.countdownMinutes = 10
        val t0 = 1_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 35_000 }
        assertEquals("09:25", TimerStore.snapshot().text)
    }

    @Test fun pause_freezes_the_countdown() {
        TimerStore.countdownMinutes = 5
        val t0 = 2_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 10_000 }
        TimerStore.toggle() // pause at 04:50
        TimerStore.nowProvider = { t0 + 999_000 }
        assertEquals("04:50", TimerStore.snapshot().text)
        assertFalse(TimerStore.snapshot().running)
    }

    @Test fun countdown_completion_stops_and_marks_finished() {
        TimerStore.applyRepeat(1)
        TimerStore.countdownMinutes = 1
        val t0 = 3_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 60_000 }
        assertTrue(TimerStore.checkCompletion())
        assertFalse(TimerStore.running)
        assertEquals(0L, TimerStore.remainingMs)
        val snap = TimerStore.snapshot()
        assertTrue(snap.finished)
        assertFalse(snap.running)
    }

    @Test fun repeating_countdown_advances_rounds_and_stops_after_the_last() {
        TimerStore.applyRepeat(3)
        TimerStore.countdownMinutes = 1
        val t0 = 4_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 60_000 }
        assertTrue(TimerStore.checkCompletion())
        assertEquals(1, TimerStore.repeatIndex)
        assertTrue(TimerStore.running)
        TimerStore.nowProvider = { t0 + 120_000 }
        assertTrue(TimerStore.checkCompletion())
        assertEquals(2, TimerStore.repeatIndex)
        TimerStore.nowProvider = { t0 + 180_000 }
        assertTrue(TimerStore.checkCompletion())
        assertEquals(0, TimerStore.repeatIndex)
        assertFalse(TimerStore.running)
        assertEquals(0L, TimerStore.remainingMs)
    }

    @Test fun endless_repeat_keeps_restarting() {
        TimerStore.applyRepeat(0)
        TimerStore.countdownMinutes = 1
        val t0 = 5_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        var cur = t0
        repeat(5) {
            cur += 60_000
            TimerStore.nowProvider = { cur }
            assertTrue(TimerStore.checkCompletion())
            assertTrue(TimerStore.running)
        }
        assertEquals(5, TimerStore.repeatIndex)
    }

    @Test fun countdown_subtitle_shows_current_round() {
        TimerStore.applyRepeat(3)
        assertEquals("倒计时 · 25 分钟 · 第 1/3 轮", TimerStore.snapshot().sub)
        TimerStore.repeatIndex = 2
        assertEquals("倒计时 · 25 分钟 · 第 3/3 轮", TimerStore.snapshot().sub)
        TimerStore.applyRepeat(0)
        assertEquals("倒计时 · 25 分钟 · 循环第 1 轮", TimerStore.snapshot().sub)
    }

    /* ---------------- marquee progress ---------------- */

    @Test fun marqueeProgress_is_zero_before_start_and_frozen_when_paused() {
        TimerStore.resetForTest()
        assertEquals(0f, TimerStore.marqueeProgress(), 0.001f)

        TimerStore.countdownMinutes = 2
        val t0 = 6_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 30_000 }
        assertEquals(0.5f, TimerStore.marqueeProgress(), 0.001f)

        // 暂停后进度冻结，时间继续流逝也不变
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 90_000 }
        assertEquals(0.5f, TimerStore.marqueeProgress(), 0.001f)
    }

    /* ---------------- adjusting duration ---------------- */

    @Test fun adjusting_minutes_extends_countdown_while_running() {
        TimerStore.countdownMinutes = 5
        val t0 = 7_000_000L
        TimerStore.nowProvider = { t0 }
        TimerStore.reset()
        TimerStore.toggle()
        TimerStore.nowProvider = { t0 + 10_000 }
        TimerStore.adjustMinutes(2)
        assertEquals("06:50", TimerStore.snapshot().text)
    }

    @Test fun adjusting_minutes_only_clamps_paused_countdown() {
        TimerStore.countdownMinutes = 3
        TimerStore.nowProvider = { 8_000_000L }
        TimerStore.reset()
        TimerStore.remainingMs = 10_000L
        TimerStore.adjustMinutes(-10)
        assertEquals(1_000L, TimerStore.remainingMs)
    }

    /* ---------------- repeat normalization ---------------- */

    @Test fun applyRepeat_normalizes_valid_inputs() {
        TimerStore.applyRepeat(0)
        assertEquals(0, TimerStore.repeatTotal)
        TimerStore.applyRepeat(1)
        assertEquals(1, TimerStore.repeatTotal)
        TimerStore.applyRepeat(10)
        assertEquals(10, TimerStore.repeatTotal)
    }

    /* ---------------- alpha ---------------- */

    @Test fun overlay_alpha_accepts_the_full_zero_to_hundred_range() {
        TimerStore.applyOverlayAlpha(0)
        assertEquals(0, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(100)
        assertEquals(100, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(-10)
        assertEquals(0, TimerStore.overlayAlpha)
        TimerStore.applyOverlayAlpha(999)
        assertEquals(100, TimerStore.overlayAlpha)
    }

    /* ---------------- completion messages ---------------- */

    @Test fun completion_messages_for_single_repeat_and_endless() {
        TimerStore.applyRepeat(1)
        TimerStore.countdownMinutes = 5
        assertEquals("倒计时结束", TimerStore.completionMessage().title)

        TimerStore.applyRepeat(3)
        TimerStore.countdownMinutes = 5
        TimerStore.repeatIndex = 1
        assertEquals("第 1/3 轮结束", TimerStore.completionMessage().title)
        TimerStore.repeatIndex = 2
        assertEquals("第 2/3 轮结束", TimerStore.completionMessage().title)
        TimerStore.repeatIndex = 0
        assertEquals("已完成 3 轮倒计时", TimerStore.completionMessage().text)

        TimerStore.applyRepeat(0)
        TimerStore.repeatIndex = 4
        assertEquals("第 4 轮完成，循环继续", TimerStore.completionMessage().text)
    }
}
