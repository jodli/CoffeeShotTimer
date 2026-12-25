package com.jodli.coffeeshottimer.ui.util

import android.content.Context
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import com.jodli.coffeeshottimer.data.preferences.AppPreferencesRepository
import com.jodli.coffeeshottimer.domain.usecase.TimerAlertCue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimerAlertPlayerTest {

    private lateinit var context: Context
    private lateinit var repository: AppPreferencesRepository
    private lateinit var player: TimerAlertPlayer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences(TEST_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        repository = AppPreferencesRepository(prefs)
        player = TimerAlertPlayer(context, repository)
    }

    @Test
    fun `vibrates when vibration preference is enabled and stays silent when disabled`() {
        val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
        val shadowVibrator = shadowOf(vibrator)
        shadowVibrator.setHasVibrator(true)

        // Default: vibration ON
        player.play(TimerAlertCue.ENTER_TARGET_WINDOW)
        assertTrue(shadowVibrator.isVibrating)

        vibrator.cancel()
        assertFalse(shadowVibrator.isVibrating)

        // Disable vibration -> must not vibrate
        repository.setTimerVibrationEnabled(false)
        player.play(TimerAlertCue.EXIT_TARGET_WINDOW)
        assertFalse(shadowVibrator.isVibrating)

        // Re-enable vibration -> EXIT cue vibrates
        repository.setTimerVibrationEnabled(true)
        player.play(TimerAlertCue.EXIT_TARGET_WINDOW)
        assertTrue(shadowVibrator.isVibrating)
    }

    companion object {
        private const val TEST_PREFS_NAME = "test_timer_alert_player_prefs"
    }
}
