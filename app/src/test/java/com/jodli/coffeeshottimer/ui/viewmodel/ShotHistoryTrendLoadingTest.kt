package com.jodli.coffeeshottimer.ui.viewmodel

import com.jodli.coffeeshottimer.data.model.PaginatedResult
import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.data.util.MemoryOptimizer
import com.jodli.coffeeshottimer.domain.usecase.BrewRatioAnalysis
import com.jodli.coffeeshottimer.domain.usecase.ExtractionTimeAnalysis
import com.jodli.coffeeshottimer.domain.usecase.GetActiveBeansUseCase
import com.jodli.coffeeshottimer.domain.usecase.GetShotHistoryUseCase
import com.jodli.coffeeshottimer.domain.usecase.GetShotQualityAnalysisUseCase
import com.jodli.coffeeshottimer.domain.usecase.GetShotStatisticsUseCase
import com.jodli.coffeeshottimer.domain.usecase.GrinderSettingAnalysis
import com.jodli.coffeeshottimer.domain.usecase.OverallStatistics
import com.jodli.coffeeshottimer.domain.usecase.ShotHistoryFilter
import com.jodli.coffeeshottimer.domain.usecase.ShotTrends
import com.jodli.coffeeshottimer.ui.util.DomainErrorTranslator
import com.jodli.coffeeshottimer.ui.util.StringResourceProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class ShotHistoryTrendLoadingTest {

    private val getShotHistoryUseCase = mockk<GetShotHistoryUseCase>()
    private val getActiveBeansUseCase = mockk<GetActiveBeansUseCase>()
    private val getShotStatisticsUseCase = mockk<GetShotStatisticsUseCase>()
    private val getShotQualityAnalysisUseCase = mockk<GetShotQualityAnalysisUseCase>(relaxed = true)
    private val memoryOptimizer = mockk<MemoryOptimizer>(relaxed = true)
    private val stringResourceProvider = mockk<StringResourceProvider>(relaxed = true)
    private val domainErrorTranslator = mockk<DomainErrorTranslator>(relaxed = true)
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { getActiveBeansUseCase.execute() } returns flowOf(Result.success(emptyList()))
        every { getShotHistoryUseCase.getAllShots() } returns flowOf(Result.success(emptyList()))
        every { getShotHistoryUseCase.getFilteredShots(any()) } returns flowOf(Result.success(emptyList()))
        coEvery { getShotHistoryUseCase.getShotsPaginated(any()) } returns Result.success(
            PaginatedResult(emptyList(), 0, 0, 20, false, false)
        )
        coEvery { getShotHistoryUseCase.getFilteredShotsPaginated(any(), any(), any(), any()) } returns Result.success(
            PaginatedResult(emptyList(), 0, 0, 20, false, false)
        )
        coEvery { getShotStatisticsUseCase.getOverallStatistics() } returns Result.success(OverallStatistics.empty())
        coEvery { getShotStatisticsUseCase.getShotTrends(any(), any()) } returns Result.success(ShotTrends.empty())
        coEvery {
            getShotStatisticsUseCase.getBrewRatioAnalysis(any())
        } returns Result.success(BrewRatioAnalysis.empty())
        coEvery {
            getShotStatisticsUseCase.getExtractionTimeAnalysis(any())
        } returns Result.success(ExtractionTimeAnalysis.empty())
        coEvery {
            getShotStatisticsUseCase.getGrinderSettingAnalysis(any())
        } returns Result.success(GrinderSettingAnalysis.empty())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = ShotHistoryViewModel(
        getShotHistoryUseCase,
        getActiveBeansUseCase,
        getShotStatisticsUseCase,
        getShotQualityAnalysisUseCase,
        memoryOptimizer,
        stringResourceProvider,
        domainErrorTranslator
    )

    private fun makeShot(id: String, beanId: String, dayOffset: Long) = Shot(
        id = id,
        beanId = beanId,
        coffeeWeightIn = 18.0,
        coffeeWeightOut = 36.0,
        extractionTimeSeconds = 27,
        grinderSetting = "10.4",
        timestamp = LocalDateTime.of(2026, 3, 1, 8, 0).plusDays(dayOffset)
    )

    @Test
    fun `filtered bean loads full unpaginated shot history in chronological order for analysis`() = runTest {
        val beanId = "bean-ethiopia"
        val newestFirst = (24 downTo 0).map { day -> makeShot("shot-$day", beanId, day.toLong()) }
        val firstPage = newestFirst.take(20)
        val filter = ShotHistoryFilter(beanId = beanId)

        coEvery {
            getShotHistoryUseCase.getFilteredShotsPaginated(beanId, null, null, any())
        } returns Result.success(PaginatedResult(firstPage, 25, 0, 20, true, false))
        every { getShotHistoryUseCase.getFilteredShots(filter) } returns flowOf(Result.success(newestFirst))

        val viewModel = createViewModel()
        viewModel.applyFilter(filter)
        viewModel.toggleAnalysisView()

        val state = viewModel.uiState.value
        assertEquals(20, state.shots.size)
        assertEquals(25, state.analysisShots.size)
        assertEquals("shot-0", state.analysisShots.first().id)
        assertEquals("shot-24", state.analysisShots.last().id)
        assertTrue(
            state.analysisShots.zipWithNext().all { (earlier, later) ->
                !earlier.timestamp.isAfter(later.timestamp)
            }
        )
    }

    @Test
    fun `empty filtered result keeps analysisShots empty instead of falling back to paginated shots`() = runTest {
        val beanId = "bean-ethiopia"
        val nonOptimalShot = makeShot("slow-1", beanId, 1).copy(extractionTimeSeconds = 40)
        val filter = ShotHistoryFilter(beanId = beanId, onlyOptimalExtractionTime = true)

        coEvery {
            getShotHistoryUseCase.getFilteredShotsPaginated(beanId, null, null, any())
        } returns Result.success(PaginatedResult(listOf(nonOptimalShot), 1, 0, 20, false, false))
        every { getShotHistoryUseCase.getFilteredShots(filter) } returns flowOf(Result.success(emptyList()))

        val viewModel = createViewModel()
        viewModel.applyFilter(filter)
        viewModel.toggleAnalysisView()

        assertTrue(viewModel.uiState.value.analysisShots.isEmpty())
        assertNull(viewModel.uiState.value.aggregateQualityAnalysis)
    }

    @Test
    fun `rapid filter switch cancels stale analysis load so bean A cannot overwrite bean B`() = runTest {
        val filterA = ShotHistoryFilter(beanId = "bean-a")
        val filterB = ShotHistoryFilter(beanId = "bean-b")
        val shotsA = listOf(makeShot("a-1", "bean-a", 1))
        val shotsB = listOf(makeShot("b-1", "bean-b", 1), makeShot("b-2", "bean-b", 2))
        val gateA = CompletableDeferred<Unit>()

        every { getShotHistoryUseCase.getFilteredShots(filterA) } returns flow {
            gateA.await()
            emit(Result.success(shotsA))
        }
        every { getShotHistoryUseCase.getFilteredShots(filterB) } returns flowOf(Result.success(shotsB))
        coEvery { getShotStatisticsUseCase.getBrewRatioAnalysis("bean-a") } coAnswers {
            gateA.await()
            Result.success(BrewRatioAnalysis.empty().copy(typicalRatioPercentage = 10.0))
        }
        coEvery { getShotStatisticsUseCase.getBrewRatioAnalysis("bean-b") } returns Result.success(
            BrewRatioAnalysis.empty().copy(typicalRatioPercentage = 90.0)
        )

        val viewModel = createViewModel()
        viewModel.toggleAnalysisView()
        viewModel.applyFilter(filterA)
        viewModel.applyFilter(filterB)
        // Release bean A after bean B has already completed
        gateA.complete(Unit)

        assertEquals(listOf("b-1", "b-2"), viewModel.uiState.value.analysisShots.map { it.id })
        assertEquals(90.0, viewModel.uiState.value.brewRatioAnalysis?.typicalRatioPercentage ?: 0.0, 0.001)
    }

    @Test
    fun `changing filter in list view clears stale analysis metrics so reopening reloads for new bean`() = runTest {
        val filterA = ShotHistoryFilter(beanId = "bean-a")
        val filterB = ShotHistoryFilter(beanId = "bean-b")

        coEvery { getShotStatisticsUseCase.getBrewRatioAnalysis("bean-a") } returns Result.success(
            BrewRatioAnalysis.empty().copy(typicalRatioPercentage = 40.0)
        )
        coEvery { getShotStatisticsUseCase.getBrewRatioAnalysis("bean-b") } returns Result.success(
            BrewRatioAnalysis.empty().copy(typicalRatioPercentage = 85.0)
        )

        val viewModel = createViewModel()
        viewModel.applyFilter(filterA)
        viewModel.toggleAnalysisView()
        assertEquals(40.0, viewModel.uiState.value.brewRatioAnalysis?.typicalRatioPercentage ?: 0.0, 0.001)

        // Return to list view, switch to bean B, then reopen analysis
        viewModel.toggleAnalysisView()
        viewModel.applyFilter(filterB)
        assertNull(viewModel.uiState.value.brewRatioAnalysis)

        viewModel.toggleAnalysisView()
        assertEquals(85.0, viewModel.uiState.value.brewRatioAnalysis?.typicalRatioPercentage ?: 0.0, 0.001)
    }
}
