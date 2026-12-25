package com.jodli.coffeeshottimer.domain.usecase

/**
 * One-shot cues emitted as an automatic extraction crosses the 25–30 s target window.
 */
enum class TimerAlertCue {
    ENTER_TARGET_WINDOW,
    EXIT_TARGET_WINDOW
}

/**
 * Tracks one-shot threshold triggers for a single automatic timer run.
 * Each cue fires at most once until [reset] is called.
 */
class TimerAlertTracker {
    private var enterFired = false
    private var exitFired = false

    fun onElapsedSeconds(elapsedSeconds: Int): List<TimerAlertCue> {
        val cues = mutableListOf<TimerAlertCue>()
        if (!enterFired && elapsedSeconds >= TARGET_WINDOW_START_SECONDS) {
            enterFired = true
            cues += TimerAlertCue.ENTER_TARGET_WINDOW
        }
        if (!exitFired && elapsedSeconds >= TARGET_WINDOW_END_SECONDS) {
            exitFired = true
            cues += TimerAlertCue.EXIT_TARGET_WINDOW
        }
        return cues
    }

    /**
     * Marks thresholds already passed at [elapsedSeconds] as fired without clearing
     * previously fired cues, preventing late cues after process death or recreation.
     */
    fun markTriggeredUpTo(elapsedSeconds: Int) {
        if (elapsedSeconds >= TARGET_WINDOW_START_SECONDS) {
            enterFired = true
        }
        if (elapsedSeconds >= TARGET_WINDOW_END_SECONDS) {
            exitFired = true
        }
    }

    fun reset() {
        enterFired = false
        exitFired = false
    }

    companion object {
        const val TARGET_WINDOW_START_SECONDS = 25
        const val TARGET_WINDOW_END_SECONDS = 30
    }
}
