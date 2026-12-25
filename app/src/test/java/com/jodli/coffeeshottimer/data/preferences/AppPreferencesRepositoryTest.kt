package com.jodli.coffeeshottimer.data.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppPreferencesRepositoryTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(TEST_PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `defaults have vibration enabled and sound disabled`() {
        val prefs = context.getSharedPreferences(TEST_PREFS_NAME, Context.MODE_PRIVATE)
        val repository = AppPreferencesRepository(prefs)

        assertTrue(repository.timerAlertPreferences.value.vibrationEnabled)
        assertFalse(repository.timerAlertPreferences.value.soundEnabled)
    }

    @Test
    fun `updates persist across repository instances`() {
        val prefs = context.getSharedPreferences(TEST_PREFS_NAME, Context.MODE_PRIVATE)
        val repository = AppPreferencesRepository(prefs)

        repository.setTimerVibrationEnabled(false)
        repository.setTimerSoundEnabled(true)

        assertFalse(repository.timerAlertPreferences.value.vibrationEnabled)
        assertTrue(repository.timerAlertPreferences.value.soundEnabled)

        val reloaded = AppPreferencesRepository(prefs)
        assertFalse(reloaded.timerAlertPreferences.value.vibrationEnabled)
        assertTrue(reloaded.timerAlertPreferences.value.soundEnabled)
    }

    companion object {
        private const val TEST_PREFS_NAME = "test_app_preferences"
    }
}
