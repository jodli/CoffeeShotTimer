package com.jodli.coffeeshottimer.ui.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.jodli.coffeeshottimer.data.preferences.AppPreferencesRepository
import com.jodli.coffeeshottimer.domain.usecase.TimerAlertCue
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays platform haptic and audio cues for extraction timer milestones according to user preferences.
 * Must be called on the main thread.
 */
@Singleton
class TimerAlertPlayer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appPreferencesRepository: AppPreferencesRepository
) {
    private var toneGenerator: ToneGenerator? = null

    fun play(cue: TimerAlertCue) {
        val prefs = appPreferencesRepository.timerAlertPreferences.value
        if (prefs.vibrationEnabled) {
            playVibration(cue)
        }
        if (prefs.soundEnabled) {
            playTone(cue)
        }
    }

    private fun playVibration(cue: TimerAlertCue) {
        val vibrator = resolveVibrator() ?: return
        if (!vibrator.hasVibrator()) return

        when (cue) {
            TimerAlertCue.ENTER_TARGET_WINDOW -> vibrateSinglePulse(vibrator)
            TimerAlertCue.EXIT_TARGET_WINDOW -> vibrateDoublePulse(vibrator)
        }
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vibrateSinglePulse(vibrator: Vibrator) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrateEffect(
                vibrator,
                VibrationEffect.createOneShot(ENTER_PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(ENTER_PULSE_MS, alarmAudioAttributes())
        }
    }

    private fun vibrateDoublePulse(vibrator: Vibrator) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrateEffect(
                vibrator,
                VibrationEffect.createWaveform(EXIT_WAVEFORM_TIMINGS, NO_REPEAT)
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(EXIT_WAVEFORM_TIMINGS, NO_REPEAT, alarmAudioAttributes())
        }
    }

    private fun vibrateEffect(vibrator: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attributes = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            vibrator.vibrate(effect, attributes)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, alarmAudioAttributes())
        }
    }

    private fun alarmAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun playTone(cue: TimerAlertCue) {
        val toneType = when (cue) {
            TimerAlertCue.ENTER_TARGET_WINDOW -> ToneGenerator.TONE_PROP_BEEP
            TimerAlertCue.EXIT_TARGET_WINDOW -> ToneGenerator.TONE_PROP_BEEP2
        }
        try {
            val generator = toneGenerator
                ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME).also {
                    toneGenerator = it
                }
            if (!generator.startTone(toneType)) {
                releaseToneGenerator()
            }
        } catch (_: RuntimeException) {
            // Audio hardware may be unavailable (e.g., headless devices); never interrupt timing.
            releaseToneGenerator()
        }
    }

    private fun releaseToneGenerator() {
        toneGenerator?.release()
        toneGenerator = null
    }

    companion object {
        private const val ENTER_PULSE_MS = 120L
        private const val EXIT_PULSE_MS = 120L
        private const val EXIT_GAP_MS = 100L
        private val EXIT_WAVEFORM_TIMINGS = longArrayOf(0L, EXIT_PULSE_MS, EXIT_GAP_MS, EXIT_PULSE_MS)
        private const val NO_REPEAT = -1
        private const val TONE_VOLUME = 80
    }
}
