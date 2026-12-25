package com.jodli.coffeeshottimer.ui.viewmodel

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import com.jodli.coffeeshottimer.data.model.BasketConfiguration
import com.jodli.coffeeshottimer.data.model.GrinderConfiguration
import com.jodli.coffeeshottimer.data.repository.BasketConfigRepository
import com.jodli.coffeeshottimer.data.repository.BeanRepository
import com.jodli.coffeeshottimer.data.repository.GrinderConfigRepository
import com.jodli.coffeeshottimer.data.repository.ShotRepository
import com.jodli.coffeeshottimer.domain.usecase.RecordShotUseCase
import com.jodli.coffeeshottimer.domain.usecase.ShotRecordingState
import com.jodli.coffeeshottimer.domain.usecase.TimerState
import com.jodli.coffeeshottimer.ui.util.DomainErrorTranslator
import com.jodli.coffeeshottimer.ui.util.StringResourceProvider
import com.jodli.coffeeshottimer.ui.util.TimerAlertPlayer
import com.jodli.coffeeshottimer.ui.validation.ValidationStringProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShotRecordingViewModelWeightTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var recordShotUseCase: RecordShotUseCase
    private lateinit var viewModel: ShotRecordingViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        recordShotUseCase = mockk(relaxed = true)
        every { recordShotUseCase.timerState } returns MutableStateFlow(TimerState())
        every { recordShotUseCase.recordingState } returns MutableStateFlow(ShotRecordingState())
        every { recordShotUseCase.calculateBrewRatio(any(), any()) } answers {
            val weightIn = firstArg<Double>()
            val weightOut = secondArg<Double>()
            if (weightIn > 0 && weightOut > 0) weightOut / weightIn else null
        }
        every { recordShotUseCase.formatBrewRatio(any()) } answers {
            "1:${String.format(java.util.Locale.ROOT, "%.1f", firstArg<Double>())}"
        }

        val beanRepository = mockk<BeanRepository>(relaxed = true)
        every { beanRepository.getActiveBeans() } returns flowOf(Result.success(emptyList()))
        coEvery { beanRepository.getCurrentBean() } returns Result.success(null)

        val grinderConfigRepository = mockk<GrinderConfigRepository>(relaxed = true)
        every { grinderConfigRepository.getCurrentConfigFlow() } returns flowOf(
            Result.success(GrinderConfiguration(scaleMin = 1, scaleMax = 10, stepSize = 0.2))
        )

        val basketConfigRepository = mockk<BasketConfigRepository>(relaxed = true)
        every { basketConfigRepository.getActiveConfigFlow() } returns flowOf(
            Result.success(
                BasketConfiguration(
                    coffeeInMin = 14f,
                    coffeeInMax = 22f,
                    coffeeOutMin = 28f,
                    coffeeOutMax = 55f,
                    isActive = true
                )
            )
        )

        val sharedPrefs = mockk<SharedPreferences>(relaxed = true)
        every { sharedPrefs.getString(any(), any()) } returns null
        val context = mockk<Context>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns sharedPrefs

        viewModel = ShotRecordingViewModel(
            recordShotUseCase = recordShotUseCase,
            getShotDetailsUseCase = mockk(relaxed = true),
            recordTasteFeedbackUseCase = mockk(relaxed = true),
            calculateGrindAdjustmentUseCase = mockk(relaxed = true),
            manageGrindRecommendationUseCase = mockk(relaxed = true),
            beanRepository = beanRepository,
            shotRepository = mockk<ShotRepository>(relaxed = true),
            domainErrorTranslator = mockk<DomainErrorTranslator>(relaxed = true),
            stringResourceProvider = mockk<StringResourceProvider>(relaxed = true),
            validationStringProvider = mockk<ValidationStringProvider>(relaxed = true),
            grinderConfigRepository = grinderConfigRepository,
            basketConfigRepository = basketConfigRepository,
            timerAlertPlayer = mockk<TimerAlertPlayer>(relaxed = true),
            context = context,
            savedStateHandle = SavedStateHandle()
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `stepCoffeeWeightOut preserves 0_1 g fraction and clamps to basket range`() {
        viewModel.updateCoffeeWeightOut("36.5")
        viewModel.stepCoffeeWeightOut(1)
        assertEquals("37.5", viewModel.coffeeWeightOut.value)

        viewModel.stepCoffeeWeightOut(-1)
        assertEquals("36.5", viewModel.coffeeWeightOut.value)

        // Comma-separated input also steps cleanly
        viewModel.updateCoffeeWeightOut("36,5")
        viewModel.stepCoffeeWeightOut(1)
        assertEquals("37.5", viewModel.coffeeWeightOut.value)

        // Clamps to basket max (55) and min (28)
        viewModel.updateCoffeeWeightOut("54.8")
        viewModel.stepCoffeeWeightOut(1)
        assertEquals("55", viewModel.coffeeWeightOut.value)

        viewModel.updateCoffeeWeightOut("28.2")
        viewModel.stepCoffeeWeightOut(-1)
        assertEquals("28", viewModel.coffeeWeightOut.value)
    }

    @Test
    fun `brew ratio updates with comma decimal weights and grinder step stays exact Double`() {
        assertEquals(0.2, viewModel.grinderStepSize.value, 0.0)

        viewModel.updateCoffeeWeightIn("18,2")
        viewModel.updateCoffeeWeightOut("36,5")
        assertEquals("1:2.0", viewModel.formattedBrewRatio.value)
    }
}
