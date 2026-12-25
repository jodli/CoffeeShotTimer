package com.jodli.coffeeshottimer.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import com.jodli.coffeeshottimer.data.model.BasketConfiguration
import com.jodli.coffeeshottimer.data.model.GrinderConfiguration
import com.jodli.coffeeshottimer.ui.theme.CoffeeShotTimerTheme
import com.jodli.coffeeshottimer.ui.viewmodel.MoreUiState
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "en-w360dp-h640dp-xxhdpi")
class MoreScreenSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val initialUiState = MoreUiState(
        grinder = GrinderConfiguration(scaleMin = 1, scaleMax = 10, stepSize = 0.5),
        basket = BasketConfiguration(
            coffeeInMin = 14f,
            coffeeInMax = 22f,
            coffeeOutMin = 28f,
            coffeeOutMax = 55f,
            isActive = true
        ),
        timerVibrationEnabled = true,
        timerSoundEnabled = false
    )

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `more screen renders and toggles preferences in English at 360dp`() {
        verifyMoreScreenPreferences(
            locale = Locale.ENGLISH,
            preferencesHeader = "PREFERENCES",
            vibrationTitle = "Target window vibration",
            soundTitle = "Target window sound",
            vibrationCd = "Target window vibration at 25 and 30 seconds",
            soundCd = "Target window sound at 25 and 30 seconds"
        )
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `more screen renders and toggles preferences in German at 360dp`() {
        verifyMoreScreenPreferences(
            locale = Locale.GERMAN,
            preferencesHeader = "EINSTELLUNGEN",
            vibrationTitle = "Zielbereich-Vibration",
            soundTitle = "Zielbereich-Signalton",
            vibrationCd = "Zielbereich-Vibration bei 25 und 30 Sekunden",
            soundCd = "Zielbereich-Signalton bei 25 und 30 Sekunden"
        )
    }

    @Test
    @Config(qualifiers = "it-w360dp-h640dp-xxhdpi")
    fun `more screen renders and toggles preferences in Italian at 360dp`() {
        verifyMoreScreenPreferences(
            locale = Locale.ITALIAN,
            preferencesHeader = "PREFERENZE",
            vibrationTitle = "Vibrazione zona target",
            soundTitle = "Suono zona target",
            vibrationCd = "Vibrazione zona target a 25 e 30 secondi",
            soundCd = "Suono zona target a 25 e 30 secondi"
        )
    }

    private fun verifyMoreScreenPreferences(
        locale: Locale,
        preferencesHeader: String,
        vibrationTitle: String,
        soundTitle: String,
        vibrationCd: String,
        soundCd: String
    ) {
        withLocale(locale) {
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    var state by remember { mutableStateOf(initialUiState) }
                    MoreScreenContent(
                        uiState = state,
                        onGrinder = {},
                        onBasket = {},
                        onToggleTimerVibration = { state = state.copy(timerVibrationEnabled = it) },
                        onToggleTimerSound = { state = state.copy(timerSoundEnabled = it) },
                        onAbout = {},
                        onFeedback = {}
                    )
                }
            }

            composeRule.onNodeWithText(preferencesHeader).performScrollTo().assertIsDisplayed()

            composeRule.onNodeWithText(vibrationTitle, useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .assertSingleLineNoEllipsis()
            composeRule.onNodeWithText(soundTitle, useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .assertSingleLineNoEllipsis()

            // Verify defaults (vibration ON, sound OFF) and toggle interaction via content descriptions
            composeRule.onNodeWithContentDescription(vibrationCd)
                .performScrollTo()
                .assertIsOn()
                .performClick()
                .assertIsOff()

            composeRule.onNodeWithContentDescription(soundCd)
                .performScrollTo()
                .assertIsOff()
                .performClick()
                .assertIsOn()
        }
    }

    private fun SemanticsNodeInteraction.assertSingleLineNoEllipsis() {
        val layouts = mutableListOf<TextLayoutResult>()
        val node = fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse("Expected at least one text layout result", layouts.isEmpty())
        assertFalse(
            "Expected single-line label without ellipsis",
            layouts.any { it.lineCount != 1 || it.isLineEllipsized(0) }
        )
    }

    private fun withLocale(locale: Locale, block: () -> Unit) {
        val previous = Locale.getDefault()
        Locale.setDefault(locale)
        try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }
}
