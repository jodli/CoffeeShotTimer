package com.jodli.coffeeshottimer.ui.viewmodel

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.jodli.coffeeshottimer.data.model.GrinderConfiguration
import com.jodli.coffeeshottimer.data.repository.BasketConfigRepository
import com.jodli.coffeeshottimer.data.repository.BeanRepository
import com.jodli.coffeeshottimer.data.repository.GrinderConfigRepository
import com.jodli.coffeeshottimer.data.repository.ShotRepository
import com.jodli.coffeeshottimer.domain.usecase.CalculateGrindAdjustmentUseCase
import com.jodli.coffeeshottimer.domain.usecase.GetShotDetailsUseCase
import com.jodli.coffeeshottimer.domain.usecase.ManageGrindRecommendationUseCase
import com.jodli.coffeeshottimer.domain.usecase.RecordShotUseCase
import com.jodli.coffeeshottimer.domain.usecase.RecordTasteFeedbackUseCase
import com.jodli.coffeeshottimer.domain.usecase.TimerAlertCue
import com.jodli.coffeeshottimer.ui.util.DomainErrorTranslator
import com.jodli.coffeeshottimer.ui.util.StringResourceProvider
import com.jodli.coffeeshottimer.ui.util.TimerAlertPlayer
import com.jodli.coffeeshottimer.ui.validation.ValidationStringProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration tests for timer state preservation across configuration changes
 * and one-shot target-window alert lifecycle.
 */
@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimerStatePreservationTest {

    private lateinit var recordShotUseCase: RecordShotUseCase
    private lateinit var getShotDetailsUseCase: GetShotDetailsUseCase
    private lateinit var recordTasteFeedbackUseCase: RecordTasteFeedbackUseCase
    private lateinit var calculateGrindAdjustmentUseCase: CalculateGrindAdjustmentUseCase
    private lateinit var manageGrindRecommendationUseCase: ManageGrindRecommendationUseCase
    private lateinit var beanRepository: BeanRepository
    private lateinit var shotRepository: ShotRepository
    private lateinit var domainErrorTranslator: DomainErrorTranslator
    private lateinit var stringResourceProvider: StringResourceProvider
    private lateinit var validationStringProvider: ValidationStringProvider
    private lateinit var grinderConfigRepository: GrinderConfigRepository
    private lateinit var basketConfigRepository: BasketConfigRepository
    private lateinit var timerAlertPlayer: TimerAlertPlayer
    private lateinit var context: Context
    private lateinit var savedStateHandle: SavedStateHandle

    private val testDispatcher = StandardTestDispatcher()
    private val activeStores = mutableListOf<ViewModelStore>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(SystemClock::class)

        shotRepository = mockk(relaxed = true)
        recordShotUseCase = RecordShotUseCase(shotRepository)
        getShotDetailsUseCase = mockk(relaxed = true)
        recordTasteFeedbackUseCase = mockk(relaxed = true)
        calculateGrindAdjustmentUseCase = mockk(relaxed = true)
        manageGrindRecommendationUseCase = mockk(relaxed = true)
        beanRepository = mockk(relaxed = true)
        domainErrorTranslator = mockk(relaxed = true)
        stringResourceProvider = mockk(relaxed = true)
        validationStringProvider = mockk(relaxed = true)
        grinderConfigRepository = mockk(relaxed = true)
        basketConfigRepository = mockk(relaxed = true)
        timerAlertPlayer = mockk(relaxed = true)
        context = mockk(relaxed = true)
        savedStateHandle = SavedStateHandle()

        every { beanRepository.getActiveBeans() } returns flowOf(Result.success(emptyList()))
        coEvery { beanRepository.getCurrentBean() } returns Result.success(null)
        coEvery { grinderConfigRepository.getOrCreateDefaultConfig() } returns Result.success(
            GrinderConfiguration.DEFAULT_CONFIGURATION
        )
    }

    @After
    fun tearDown() {
        activeStores.forEach { it.clear() }
        activeStores.clear()
        Dispatchers.resetMain()
        unmockkStatic(SystemClock::class)
    }

    private fun createViewModel(
        useCase: RecordShotUseCase = recordShotUseCase,
        handle: SavedStateHandle = savedStateHandle,
        clearPrevious: Boolean = true
    ): ShotRecordingViewModel {
        if (clearPrevious) {
            activeStores.forEach { it.clear() }
            activeStores.clear()
        }
        val store = ViewModelStore()
        activeStores += store
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ShotRecordingViewModel(
                    recordShotUseCase = useCase,
                    getShotDetailsUseCase = getShotDetailsUseCase,
                    recordTasteFeedbackUseCase = recordTasteFeedbackUseCase,
                    calculateGrindAdjustmentUseCase = calculateGrindAdjustmentUseCase,
                    manageGrindRecommendationUseCase = manageGrindRecommendationUseCase,
                    beanRepository = beanRepository,
                    shotRepository = shotRepository,
                    domainErrorTranslator = domainErrorTranslator,
                    stringResourceProvider = stringResourceProvider,
                    validationStringProvider = validationStringProvider,
                    grinderConfigRepository = grinderConfigRepository,
                    basketConfigRepository = basketConfigRepository,
                    timerAlertPlayer = timerAlertPlayer,
                    context = context,
                    savedStateHandle = handle
                ) as T
            }
        }
        return ViewModelProvider(store, factory)[ShotRecordingViewModel::class.java]
    }

    private fun advance(millis: Long) {
        testDispatcher.scheduler.advanceTimeBy(millis)
        testDispatcher.scheduler.runCurrent()
    }

    @Test
    fun `timer state is preserved when ViewModel is recreated`() {
        var mockTime = 1000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()
        assertTrue("Timer should be running", viewModel.timerState.value.isRunning)
        assertEquals("Timer should start at mock time", mockTime, viewModel.timerState.value.startTime)

        mockTime += 5000L
        advance(5000L)

        assertTrue("Timer should still be running", viewModel.timerState.value.isRunning)
        assertEquals("Timer should show 5 seconds elapsed", 5, viewModel.timerState.value.elapsedTimeSeconds)

        val newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))

        assertTrue("Timer should be running after restoration", newViewModel.timerState.value.isRunning)
        assertEquals("Timer start time should be preserved", mockTime - 5000L, newViewModel.timerState.value.startTime)
        assertEquals("Timer elapsed time should be preserved", 5, newViewModel.timerState.value.elapsedTimeSeconds)
    }

    @Test
    fun `paused timer state is preserved across configuration changes`() {
        var mockTime = 2000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()

        mockTime += 3000L
        advance(3000L)

        viewModel.pauseTimer()
        assertFalse("Timer should be paused", viewModel.timerState.value.isRunning)
        assertEquals("Timer should show 3 seconds elapsed", 3, viewModel.timerState.value.elapsedTimeSeconds)

        val newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))

        assertFalse("Timer should remain paused after restoration", newViewModel.timerState.value.isRunning)
        assertEquals("Elapsed time should be preserved", 3, newViewModel.timerState.value.elapsedTimeSeconds)
    }

    @Test
    fun `reset timer state is preserved across configuration changes`() {
        var mockTime = 3000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()
        mockTime += 2000L
        advance(2000L)
        viewModel.resetTimer()

        assertFalse("Timer should be stopped after reset", viewModel.timerState.value.isRunning)
        assertEquals("Timer should show 0 seconds after reset", 0, viewModel.timerState.value.elapsedTimeSeconds)

        val newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))

        assertFalse("Timer should remain reset after restoration", newViewModel.timerState.value.isRunning)
        assertEquals(
            "Elapsed time should remain 0 after restoration",
            0,
            newViewModel.timerState.value.elapsedTimeSeconds
        )
    }

    @Test
    fun `timer accuracy is maintained across multiple configuration changes`() {
        var mockTime = 4000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()
        val originalStartTime = viewModel.timerState.value.startTime

        mockTime += 2000L
        advance(2000L)

        var newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))
        assertTrue("Timer should be running after first restoration", newViewModel.timerState.value.isRunning)
        assertEquals("Start time should be preserved", originalStartTime, newViewModel.timerState.value.startTime)
        assertEquals("Elapsed time should be 2 seconds", 2, newViewModel.timerState.value.elapsedTimeSeconds)

        mockTime += 3000L
        advance(3000L)

        newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))
        assertTrue("Timer should be running after second restoration", newViewModel.timerState.value.isRunning)
        assertEquals("Start time should still be preserved", originalStartTime, newViewModel.timerState.value.startTime)
        assertEquals("Elapsed time should be 5 seconds total", 5, newViewModel.timerState.value.elapsedTimeSeconds)
    }

    @Test
    fun `timer continues accurately after configuration change during running state`() {
        var mockTime = 5000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()

        mockTime += 4000L
        advance(4000L)

        val newViewModel = createViewModel(useCase = RecordShotUseCase(shotRepository))
        assertTrue("Timer should continue running after restoration", newViewModel.timerState.value.isRunning)
        assertEquals("Elapsed time should be 4 seconds", 4, newViewModel.timerState.value.elapsedTimeSeconds)

        mockTime += 2000L
        advance(2000L)
        assertEquals("Total elapsed time should be 6 seconds", 6, newViewModel.timerState.value.elapsedTimeSeconds)
    }

    @Test
    fun `timer alerts fire once at 25s and 30s without re-firing across pause, second VM, or reset`() {
        var mockTime = 10_000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()

        // Advance to 25s -> ENTER fires once
        mockTime += 25_000L
        advance(25_000L)
        verify(exactly = 1) { timerAlertPlayer.play(TimerAlertCue.ENTER_TARGET_WINDOW) }
        verify(exactly = 0) { timerAlertPlayer.play(TimerAlertCue.EXIT_TARGET_WINDOW) }

        // Pause and resume at 26s -> ENTER must not re-fire
        mockTime += 1_000L
        advance(1_000L)
        viewModel.pauseTimer()
        viewModel.startTimer()
        mockTime += 1_000L
        advance(1_000L)
        verify(exactly = 1) { timerAlertPlayer.play(TimerAlertCue.ENTER_TARGET_WINDOW) }

        // A second ViewModel sharing the singleton RecordShotUseCase must not re-fire ENTER
        val secondViewModel = createViewModel(
            useCase = recordShotUseCase,
            handle = SavedStateHandle(),
            clearPrevious = false
        )
        mockTime += 4_000L
        advance(4_000L)
        verify(exactly = 1) { timerAlertPlayer.play(TimerAlertCue.ENTER_TARGET_WINDOW) }
        verify(exactly = 1) { timerAlertPlayer.play(TimerAlertCue.EXIT_TARGET_WINDOW) }

        // Reset and run again -> both fire a second time
        secondViewModel.resetTimer()
        secondViewModel.startTimer()
        mockTime += 31_000L
        advance(31_000L)
        verify(exactly = 2) { timerAlertPlayer.play(TimerAlertCue.ENTER_TARGET_WINDOW) }
        verify(exactly = 2) { timerAlertPlayer.play(TimerAlertCue.EXIT_TARGET_WINDOW) }
    }

    @Test
    fun `late process-death restore past target window does not play stale cues`() {
        var mockTime = 1_000L
        every { SystemClock.elapsedRealtime() } answers { mockTime }

        val viewModel = createViewModel()
        viewModel.startTimer()

        // Save at 10s
        mockTime += 10_000L
        advance(10_000L)

        // Simulate process death: time advances to 90s before a fresh RecordShotUseCase restores state
        mockTime += 80_000L
        createViewModel(useCase = RecordShotUseCase(shotRepository))
        advance(1_000L)

        verify(exactly = 0) { timerAlertPlayer.play(any()) }
    }
}
