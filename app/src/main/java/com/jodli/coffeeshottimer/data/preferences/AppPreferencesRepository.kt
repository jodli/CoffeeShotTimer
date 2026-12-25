package com.jodli.coffeeshottimer.data.preferences

import android.content.SharedPreferences
import com.jodli.coffeeshottimer.di.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class TimerAlertPreferences(
    val vibrationEnabled: Boolean = AppPreferencesRepository.DEFAULT_TIMER_VIBRATION_ENABLED,
    val soundEnabled: Boolean = AppPreferencesRepository.DEFAULT_TIMER_SOUND_ENABLED
)

@Singleton
class AppPreferencesRepository @Inject constructor(
    @param:AppPrefs private val sharedPreferences: SharedPreferences
) {
    private val _timerAlertPreferences = MutableStateFlow(readTimerAlertPreferences())
    val timerAlertPreferences: StateFlow<TimerAlertPreferences> = _timerAlertPreferences.asStateFlow()

    fun setTimerVibrationEnabled(enabled: Boolean) {
        sharedPreferences.edit()
            .putBoolean(KEY_TIMER_VIBRATION_ENABLED, enabled)
            .apply()
        _timerAlertPreferences.value = _timerAlertPreferences.value.copy(vibrationEnabled = enabled)
    }

    fun setTimerSoundEnabled(enabled: Boolean) {
        sharedPreferences.edit()
            .putBoolean(KEY_TIMER_SOUND_ENABLED, enabled)
            .apply()
        _timerAlertPreferences.value = _timerAlertPreferences.value.copy(soundEnabled = enabled)
    }

    private fun readTimerAlertPreferences(): TimerAlertPreferences = TimerAlertPreferences(
        vibrationEnabled = sharedPreferences.getBoolean(
            KEY_TIMER_VIBRATION_ENABLED,
            DEFAULT_TIMER_VIBRATION_ENABLED
        ),
        soundEnabled = sharedPreferences.getBoolean(
            KEY_TIMER_SOUND_ENABLED,
            DEFAULT_TIMER_SOUND_ENABLED
        )
    )

    companion object {
        const val DEFAULT_TIMER_VIBRATION_ENABLED = true
        const val DEFAULT_TIMER_SOUND_ENABLED = false
        private const val KEY_TIMER_VIBRATION_ENABLED = "timer_alert_vibration_enabled"
        private const val KEY_TIMER_SOUND_ENABLED = "timer_alert_sound_enabled"
    }
}
