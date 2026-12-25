package com.jodli.coffeeshottimer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jodli.coffeeshottimer.data.model.BasketConfiguration
import com.jodli.coffeeshottimer.data.model.GrinderConfiguration
import com.jodli.coffeeshottimer.data.preferences.AppPreferencesRepository
import com.jodli.coffeeshottimer.data.repository.BasketConfigRepository
import com.jodli.coffeeshottimer.data.repository.GrinderConfigRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val grinderConfigRepository: GrinderConfigRepository,
    private val basketConfigRepository: BasketConfigRepository,
    private val appPreferencesRepository: AppPreferencesRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(MoreUiState())
    val uiState: StateFlow<MoreUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            appPreferencesRepository.timerAlertPreferences.collect { prefs ->
                _uiState.update {
                    it.copy(
                        timerVibrationEnabled = prefs.vibrationEnabled,
                        timerSoundEnabled = prefs.soundEnabled
                    )
                }
            }
        }
    }

    /** Re-read on every visit so values saved in the settings screens show on return. */
    fun load() {
        viewModelScope.launch {
            val grinder = grinderConfigRepository.getCurrentConfig().getOrNull()
            val basket = basketConfigRepository.getActiveConfig().getOrNull()
            _uiState.update { it.copy(grinder = grinder, basket = basket) }
        }
    }

    fun setTimerVibrationEnabled(enabled: Boolean) {
        appPreferencesRepository.setTimerVibrationEnabled(enabled)
    }

    fun setTimerSoundEnabled(enabled: Boolean) {
        appPreferencesRepository.setTimerSoundEnabled(enabled)
    }
}

data class MoreUiState(
    val grinder: GrinderConfiguration? = null,
    val basket: BasketConfiguration? = null,
    val timerVibrationEnabled: Boolean = AppPreferencesRepository.DEFAULT_TIMER_VIBRATION_ENABLED,
    val timerSoundEnabled: Boolean = AppPreferencesRepository.DEFAULT_TIMER_SOUND_ENABLED
)
