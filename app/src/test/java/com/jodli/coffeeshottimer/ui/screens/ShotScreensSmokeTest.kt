package com.jodli.coffeeshottimer.ui.screens

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.jodli.coffeeshottimer.R
import com.jodli.coffeeshottimer.data.model.Bean
import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.domain.model.TastePrimary
import com.jodli.coffeeshottimer.domain.usecase.ShotAnalysis
import com.jodli.coffeeshottimer.domain.usecase.ShotDetails
import com.jodli.coffeeshottimer.domain.usecase.ShotHistoryFilter
import com.jodli.coffeeshottimer.domain.usecase.TimerMode
import com.jodli.coffeeshottimer.domain.usecase.TimerState
import com.jodli.coffeeshottimer.domain.util.DecimalUtils
import com.jodli.coffeeshottimer.ui.theme.CoffeeShotTimerTheme
import com.jodli.coffeeshottimer.ui.viewmodel.ShotHistoryUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-w360dp-h640dp-xxhdpi")
class ShotScreensSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleBean = Bean(
        id = "bean-1",
        name = "Ethiopia Guji",
        roastDate = LocalDate.now().minusDays(10)
    )

    private val decimalShot = Shot(
        id = "shot-1",
        beanId = sampleBean.id,
        coffeeWeightIn = 18.2,
        coffeeWeightOut = 36.5,
        extractionTimeSeconds = 28,
        grinderSetting = "10.4",
        timestamp = LocalDateTime.of(2026, 3, 15, 8, 30),
        tastePrimary = TastePrimary.PERFECT
    )

    private val wholeWeightShot = Shot(
        id = "shot-2",
        beanId = sampleBean.id,
        coffeeWeightIn = 18.0,
        coffeeWeightOut = 36.0,
        extractionTimeSeconds = 27,
        grinderSetting = "10.6",
        timestamp = LocalDateTime.of(2026, 3, 14, 8, 15)
    )

    private val sampleShotDetails = ShotDetails(
        shot = decimalShot,
        bean = sampleBean,
        daysSinceRoast = 10,
        previousShot = wholeWeightShot,
        nextShot = null,
        analysis = ShotAnalysis(
            qualityScore = 92,
            isOptimalExtraction = true,
            isTypicalRatio = true,
            isConsistentWithHistory = true,
            brewRatioDeviation = 0.0,
            extractionTimeDeviation = 0.0,
            weightInDeviation = 0.2,
            weightOutDeviation = 0.5,
            avgBrewRatioForBean = 2.0,
            avgExtractionTimeForBean = 27.5,
            avgWeightInForBean = 18.1,
            avgWeightOutForBean = 36.25,
            recommendations = emptyList(),
            extractionTimePoints = 25,
            brewRatioPoints = 20,
            tastePoints = 30,
            consistencyPoints = 12,
            deviationBonusPoints = 5
        ),
        relatedShotsCount = 2,
        rankingForBean = 1,
        isPersonalBest = true,
        beanShots = listOf(wholeWeightShot, decimalShot)
    )

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `record shot renders decimal weights in English at 360dp`() {
        verifyRecordShot(Locale.ENGLISH, "18.2g", "36.5g", "Save Shot")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `record shot renders decimal weights in German at 360dp`() {
        verifyRecordShot(Locale.GERMAN, "18,2g", "36,5g", "Shot speichern")
    }

    @Test
    @Config(qualifiers = "it-w360dp-h640dp-xxhdpi")
    fun `record shot renders decimal weights in Italian at 360dp`() {
        verifyRecordShot(Locale.ITALIAN, "18,2g", "36,5g", "Salva estrazione")
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `record shot omits trailing zero for whole weights`() {
        verifyRecordShot(
            locale = Locale.ENGLISH,
            expectedIn = "18g",
            expectedOut = "36g",
            expectedSaveLabel = "Save Shot",
            coffeeWeightIn = "18.0",
            coffeeWeightOut = "36.0"
        )
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `weight input parses German comma decimal`() {
        withLocale(Locale.GERMAN) {
            var applied: Double? = null
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    var textValue by remember { mutableStateOf(DecimalUtils.formatWeight(18.0)) }
                    val parsed = DecimalUtils.parseDouble(textValue)
                    val error = weightInputErrorText(
                        parsedValue = parsed,
                        minValue = 5f,
                        maxValue = 22f,
                        tooLowRes = R.string.validation_coffee_in_too_low,
                        tooHighRes = R.string.validation_coffee_in_too_high
                    )
                    androidx.compose.foundation.layout.Column {
                        WeightInputFields(
                            description = "Menge eingeben",
                            fieldLabel = "Pulver Rein",
                            textValue = textValue,
                            errorText = error,
                            onTextValueChange = { textValue = it }
                        )
                        Button(
                            onClick = { applied = DecimalUtils.roundToScale(parsed!!) },
                            enabled = error == null && parsed != null
                        ) {
                            Text("Übernehmen")
                        }
                    }
                }
            }

            composeRule.onNodeWithText("18").performTextReplacement("18,2")
            composeRule.onNodeWithText("Übernehmen").assertIsEnabled().performClick()
            assertEquals(18.2, applied!!, 0.0)
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `weight input shows error immediately when prefilled value is out of range`() {
        withLocale(Locale.ENGLISH) {
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    val textValue = DecimalUtils.formatWeight(25.0)
                    val parsed = DecimalUtils.parseDouble(textValue)
                    val error = weightInputErrorText(
                        parsedValue = parsed,
                        minValue = 5f,
                        maxValue = 22f,
                        tooLowRes = R.string.validation_coffee_in_too_low,
                        tooHighRes = R.string.validation_coffee_in_too_high
                    )
                    androidx.compose.foundation.layout.Column {
                        WeightInputFields(
                            description = "Enter dose",
                            fieldLabel = "Coffee In",
                            textValue = textValue,
                            errorText = error,
                            onTextValueChange = {}
                        )
                        Button(onClick = {}, enabled = error == null && parsed != null) {
                            Text("Apply")
                        }
                    }
                }
            }

            composeRule.onNodeWithText("Apply").assertIsNotEnabled()
            composeRule.onNodeWithText("22g", substring = true).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `shot history renders decimal and whole weights in English at 360dp`() {
        verifyShotHistory(Locale.ENGLISH, "18.2g → 36.5g", "18g → 36g", "Filters")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `shot history renders decimal and whole weights in German at 360dp`() {
        verifyShotHistory(Locale.GERMAN, "18,2g → 36,5g", "18g → 36g", "Filter")
    }

    @Test
    @Config(qualifiers = "it-w360dp-h640dp-xxhdpi")
    fun `shot history renders decimal and whole weights in Italian at 360dp`() {
        verifyShotHistory(Locale.ITALIAN, "18,2g → 36,5g", "18g → 36g", "Filtri")
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun `shot details renders decimal weights in English at 360dp`() {
        verifyShotDetails(Locale.ENGLISH, "18.2g → 36.5g", "Score")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `shot details renders decimal weights in German at 360dp`() {
        verifyShotDetails(Locale.GERMAN, "18,2g → 36,5g", "Punkte")
    }

    @Test
    @Config(qualifiers = "it-w360dp-h640dp-xxhdpi")
    fun `shot details renders decimal weights in Italian at 360dp`() {
        verifyShotDetails(Locale.ITALIAN, "18,2g → 36,5g", "Punteggio")
    }

    private fun verifyRecordShot(
        locale: Locale,
        expectedIn: String,
        expectedOut: String,
        expectedSaveLabel: String,
        coffeeWeightIn: String = "18.2",
        coffeeWeightOut: String = "36.5"
    ) {
        withLocale(locale) {
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    RecordShotScreenContent(
                        selectedBean = sampleBean,
                        grinderSetting = "10.4",
                        suggestedGrindSetting = null,
                        timerMode = TimerMode.AUTOMATIC,
                        timerState = TimerState(elapsedTimeSeconds = 28),
                        manualTimeSeconds = 28,
                        coffeeWeightIn = coffeeWeightIn,
                        coffeeWeightOut = coffeeWeightOut,
                        formattedBrewRatio = "1:2.0",
                        isFormValid = true,
                        errorMessage = null,
                        onDismissError = {},
                        onNavigateToBeanManagement = {},
                        onShowGrinderSheet = {},
                        onShowCoffeeInDialog = {},
                        onShowCoffeeOutDialog = {},
                        onToggleTimerMode = {},
                        onManualTimeChange = {},
                        onShowManualTimeDialog = {},
                        onPauseTimer = {},
                        onStartTimer = {},
                        onResetTimer = {},
                        onStepCoffeeWeightOut = {},
                        onSave = {}
                    )
                }
            }

            composeRule.onNodeWithText("Ethiopia Guji").assertIsDisplayed()
            composeRule.onNodeWithText("10.4").assertIsDisplayed()
            composeRule.onNodeWithText(expectedIn).assertIsDisplayed()
            composeRule.onNodeWithText(expectedOut).assertIsDisplayed()
            composeRule.onNodeWithText("1:2.0").assertIsDisplayed()
            composeRule.onNodeWithText(expectedSaveLabel).assertIsDisplayed()
        }
    }

    private fun verifyShotHistory(
        locale: Locale,
        expectedDecimalPair: String,
        expectedWholePair: String,
        expectedFilterLabel: String
    ) {
        withLocale(locale) {
            val uiState = ShotHistoryUiState(
                shots = listOf(decimalShot, wholeWeightShot),
                availableBeans = listOf(sampleBean),
                hasMorePages = false,
                qualityScores = mapOf(decimalShot.id to 92, wholeWeightShot.id to 85)
            )
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    ShotHistoryLayout(
                        uiState = uiState,
                        currentFilter = ShotHistoryFilter(),
                        onToggleAnalysisView = {},
                        onShowFilterDialog = {},
                        onShotClick = {},
                        onRefreshData = {},
                        onLoadMore = {},
                        onClearFilters = {},
                        getBeanName = { sampleBean.name },
                        getAchievementForShot = { null },
                        contentPadding = 16.dp
                    )
                }
            }

            composeRule.onNodeWithText(expectedFilterLabel).assertIsDisplayed()
            composeRule.onNodeWithText(expectedDecimalPair, substring = true).assertIsDisplayed()
            composeRule.onNodeWithText(expectedWholePair, substring = true).assertIsDisplayed()
        }
    }

    private fun verifyShotDetails(
        locale: Locale,
        expectedWeightPair: String,
        expectedScoreLabel: String
    ) {
        withLocale(locale) {
            composeRule.setContent {
                CoffeeShotTimerTheme {
                    ShotDetailsContent(
                        shotDetails = sampleShotDetails,
                        onEditTaste = {},
                        onNavigateToShot = {},
                        recommendation = null
                    )
                }
            }

            composeRule.onNodeWithText("Ethiopia Guji").assertIsDisplayed()
            composeRule.onNodeWithText(expectedWeightPair).assertIsDisplayed()
            composeRule.onNodeWithText("10.4").assertIsDisplayed()
            composeRule.onNodeWithText(expectedScoreLabel, ignoreCase = true).assertIsDisplayed()
        }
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
