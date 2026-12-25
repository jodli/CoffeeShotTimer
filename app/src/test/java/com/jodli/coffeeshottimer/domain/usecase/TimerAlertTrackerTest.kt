package com.jodli.coffeeshottimer.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Test

class TimerAlertTrackerTest {

    @Test
    fun `emits enter at 25s and exit at 30s at most once per run`() {
        val tracker = TimerAlertTracker()

        for (second in 0..24) {
            assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(second))
        }

        assertEquals(listOf(TimerAlertCue.ENTER_TARGET_WINDOW), tracker.onElapsedSeconds(25))

        for (second in 25..29) {
            assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(second))
        }

        assertEquals(listOf(TimerAlertCue.EXIT_TARGET_WINDOW), tracker.onElapsedSeconds(30))

        for (second in 30..45) {
            assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(second))
        }
    }

    @Test
    fun `reset clears fired state for next timer run`() {
        val tracker = TimerAlertTracker()

        assertEquals(listOf(TimerAlertCue.ENTER_TARGET_WINDOW), tracker.onElapsedSeconds(25))
        assertEquals(listOf(TimerAlertCue.EXIT_TARGET_WINDOW), tracker.onElapsedSeconds(30))

        tracker.reset()

        assertEquals(listOf(TimerAlertCue.ENTER_TARGET_WINDOW), tracker.onElapsedSeconds(25))
        assertEquals(listOf(TimerAlertCue.EXIT_TARGET_WINDOW), tracker.onElapsedSeconds(30))
    }

    @Test
    fun `markTriggeredUpTo suppresses passed thresholds without disarming future ones`() {
        val tracker = TimerAlertTracker()

        tracker.markTriggeredUpTo(26)
        assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(26))
        assertEquals(listOf(TimerAlertCue.EXIT_TARGET_WINDOW), tracker.onElapsedSeconds(30))
        assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(31))
    }

    @Test
    fun `markTriggeredUpTo suppresses both cues after late restore`() {
        val tracker = TimerAlertTracker()

        tracker.markTriggeredUpTo(90)
        assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(90))
        assertEquals(emptyList<TimerAlertCue>(), tracker.onElapsedSeconds(91))
    }
}
