package com.jodli.coffeeshottimer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jodli.coffeeshottimer.R
import com.jodli.coffeeshottimer.data.model.Bean
import com.jodli.coffeeshottimer.data.model.PaginatedResult
import com.jodli.coffeeshottimer.data.model.PaginationConfig
import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.data.util.MemoryOptimizer
import com.jodli.coffeeshottimer.domain.usecase.AggregateQualityAnalysis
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for the Shot History screen.
 * Manages shot history data, filtering, and UI state.
 */
@HiltViewModel
class ShotHistoryViewModel @Inject constructor(
    private val getShotHistoryUseCase: GetShotHistoryUseCase,
    private val getActiveBeansUseCase: GetActiveBeansUseCase,
    private val getShotStatisticsUseCase: GetShotStatisticsUseCase,
    private val getShotQualityAnalysisUseCase: GetShotQualityAnalysisUseCase,
    private val memoryOptimizer: MemoryOptimizer,
    private val stringResourceProvider: StringResourceProvider,
    private val domainErrorTranslator: DomainErrorTranslator
) : ViewModel() {

    private val insightsCalculator = ShotHistoryInsightsCalculator(
        getShotQualityAnalysisUseCase = getShotQualityAnalysisUseCase,
        stringResourceProvider = stringResourceProvider
    )

    private val _uiState = MutableStateFlow(ShotHistoryUiState())
    val uiState: StateFlow<ShotHistoryUiState> = _uiState.asStateFlow()

    private val _currentFilter = MutableStateFlow(ShotHistoryFilter())
    val currentFilter: StateFlow<ShotHistoryFilter> = _currentFilter.asStateFlow()

    // Pagination state
    private var currentPaginationConfig = PaginationConfig()
    private var isLoadingMore = false
    private var hasMoreData = true
    private var reactiveCollectionJob: Job? = null
    private var analysisJob: Job? = null

    companion object {
        private const val COMPONENT_ID = "ShotHistoryViewModel"
        private const val TREND_WINDOW_DAYS = 30
        private const val MAX_CACHED_SHOTS = 200
        private const val TRIMMED_SHOT_COUNT = 100
    }

    init {
        loadAvailableBeans()

        // Per-shot quality scores computed against each shot's whole bean
        // history — the same context Shot Details uses.
        observeQualityScores()

        memoryOptimizer.scheduleMemoryCleanup(COMPONENT_ID) {
            if (!_uiState.value.showAnalysis) {
                clearAnalysisMetrics()
            }

            val currentShots = _uiState.value.shots
            if (currentShots.size > MAX_CACHED_SHOTS) {
                val trimmedShots = currentShots.take(TRIMMED_SHOT_COUNT)
                _uiState.value = _uiState.value.copy(shots = trimmedShots)
                currentPaginationConfig = PaginationConfig()
                isLoadingMore = false
                hasMoreData = true
            }

            memoryOptimizer.performMemoryCleanup()
        }
    }

    private fun observeQualityScores() {
        viewModelScope.launch {
            getShotHistoryUseCase.getAllShots()
                .catch { /* scores stay missing; rows show a spacer */ }
                .collect { result ->
                    result.onSuccess { allShots ->
                        val byBean = allShots.groupBy { it.beanId }
                        _uiState.value = _uiState.value.copy(
                            qualityScores = allShots.associate { shot ->
                                shot.id to getShotQualityAnalysisUseCase.calculateShotQualityScore(
                                    shot,
                                    byBean[shot.beanId].orEmpty()
                                )
                            }
                        )
                    }
                }
        }
    }

    private fun loadAvailableBeans() {
        viewModelScope.launch {
            getActiveBeansUseCase.execute()
                .catch { error ->
                    _uiState.value = _uiState.value.copy(
                        error = domainErrorTranslator.translateError(error)
                    )
                }
                .collect { result ->
                    result.fold(
                        onSuccess = { beans ->
                            _uiState.value = _uiState.value.copy(availableBeans = beans)
                        },
                        onFailure = { error ->
                            _uiState.value = _uiState.value.copy(
                                error = domainErrorTranslator.translateError(error)
                            )
                        }
                    )
                }
        }
    }

    private suspend fun loadPage(
        filter: ShotHistoryFilter,
        config: PaginationConfig
    ): Result<PaginatedResult<Shot>> = if (filter.hasFilters()) {
        getShotHistoryUseCase.getFilteredShotsPaginated(
            beanId = filter.beanId,
            startDate = filter.startDate,
            endDate = filter.endDate,
            paginationConfig = config
        )
    } else {
        getShotHistoryUseCase.getShotsPaginated(config)
    }

    private fun shotsFlow(filter: ShotHistoryFilter): Flow<Result<List<Shot>>> =
        if (filter.hasFilters()) {
            getShotHistoryUseCase.getFilteredShots(filter)
        } else {
            getShotHistoryUseCase.getAllShots()
        }

    private fun loadShotHistory() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            currentPaginationConfig = PaginationConfig()
            hasMoreData = true
            isLoadingMore = false

            try {
                val filter = _currentFilter.value
                val paginatedResult = loadPage(filter, currentPaginationConfig).getOrThrow()
                val insights = insightsCalculator.calculateCoachingInsights(
                    shots = paginatedResult.items,
                    beanId = filter.beanId,
                    beanName = filter.beanId?.let(::getBeanName)
                )
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    shots = paginatedResult.items,
                    error = null,
                    hasMorePages = paginatedResult.hasNextPage,
                    coachingInsights = insights
                )
                hasMoreData = paginatedResult.hasNextPage
            } catch (e: CancellationException) {
                throw e
            } catch (exception: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = domainErrorTranslator.translateError(exception)
                )
            }
        }
    }

    /**
     * Start reactive collection of shot history updates for real-time updates
     * and full chronological history for trend charts.
     */
    private fun startReactiveShotHistoryCollection() {
        reactiveCollectionJob?.cancel()
        reactiveCollectionJob = viewModelScope.launch {
            val filter = _currentFilter.value
            shotsFlow(filter)
                .map { result ->
                    result.map { shots ->
                        val chronologicalShots = shots.sortedBy { it.timestamp }
                        val currentPageSize =
                            (currentPaginationConfig.page + 1) * currentPaginationConfig.pageSize
                        val paginatedShots = shots.take(currentPageSize)
                        val hasMore = shots.size > paginatedShots.size
                        val insights = insightsCalculator.calculateCoachingInsights(
                            shots = paginatedShots,
                            beanId = filter.beanId,
                            beanName = filter.beanId?.let(::getBeanName)
                        )
                        ReactiveShotUpdate(
                            paginatedShots = paginatedShots,
                            chronologicalShots = chronologicalShots,
                            hasMore = hasMore,
                            insights = insights
                        )
                    }
                }
                .catch { error ->
                    if (!_uiState.value.isLoading) {
                        _uiState.value = _uiState.value.copy(
                            error = stringResourceProvider.getString(
                                R.string.error_failed_to_load_shot_history,
                                error.message ?: ""
                            )
                        )
                    }
                }
                .collect { result ->
                    result.fold(
                        onSuccess = { update ->
                            if (!_uiState.value.isLoading) {
                                _uiState.value = _uiState.value.copy(
                                    shots = update.paginatedShots,
                                    analysisShots = update.chronologicalShots,
                                    hasMorePages = update.hasMore,
                                    error = null,
                                    coachingInsights = update.insights
                                )
                                hasMoreData = update.hasMore
                            } else {
                                _uiState.value = _uiState.value.copy(
                                    analysisShots = update.chronologicalShots
                                )
                            }
                        },
                        onFailure = { error ->
                            if (!_uiState.value.isLoading) {
                                _uiState.value = _uiState.value.copy(
                                    error = domainErrorTranslator.translateError(error)
                                )
                            }
                        }
                    )
                }
        }
    }

    fun applyFilter(filter: ShotHistoryFilter) {
        _currentFilter.value = filter
        clearAnalysisMetrics()
        loadShotHistory()
        startReactiveShotHistoryCollection()
        if (_uiState.value.showAnalysis) {
            loadAnalysisData()
        }
    }

    fun clearFilters() {
        _currentFilter.value = ShotHistoryFilter()
        clearAnalysisMetrics()
        loadShotHistory()
        startReactiveShotHistoryCollection()
        if (_uiState.value.showAnalysis) {
            loadAnalysisData()
        }
    }

    private fun clearAnalysisMetrics() {
        analysisJob?.cancel()
        _uiState.value = _uiState.value.copy(
            overallStatistics = null,
            shotTrends = null,
            brewRatioAnalysis = null,
            extractionTimeAnalysis = null,
            grinderSettingAnalysis = null,
            aggregateQualityAnalysis = null
        )
    }

    fun refreshData() {
        loadShotHistory()
        startReactiveShotHistoryCollection()
    }

    fun refreshOnResume() {
        if (_uiState.value.shots.isEmpty() && _uiState.value.error == null && !_uiState.value.isLoading) {
            loadShotHistory()
            startReactiveShotHistoryCollection()
        }
    }

    fun getBeanName(beanId: String): String {
        return _uiState.value.availableBeans.find { it.id == beanId }?.name
            ?: stringResourceProvider.getString(R.string.text_inactive_bean)
    }

    fun toggleAnalysisView() {
        val currentShowAnalysis = _uiState.value.showAnalysis
        _uiState.value = _uiState.value.copy(showAnalysis = !currentShowAnalysis)

        if (!currentShowAnalysis) {
            if (reactiveCollectionJob?.isActive != true) {
                startReactiveShotHistoryCollection()
            }
            if (!_uiState.value.hasAnalysisData) {
                loadAnalysisData()
            }
        }
    }

    private fun loadAnalysisData() {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(analysisLoading = true)

            try {
                val filter = _currentFilter.value
                val currentBeanId = filter.beanId

                val overallStats = getShotStatisticsUseCase.getOverallStatistics().getOrNull()
                val trends = getShotStatisticsUseCase
                    .getShotTrends(beanId = currentBeanId, days = TREND_WINDOW_DAYS)
                    .getOrNull()
                val brewRatioAnalysis = getShotStatisticsUseCase
                    .getBrewRatioAnalysis(beanId = currentBeanId)
                    .getOrNull()
                val extractionTimeAnalysis = getShotStatisticsUseCase
                    .getExtractionTimeAnalysis(beanId = currentBeanId)
                    .getOrNull()
                val grinderAnalysis = if (currentBeanId != null) {
                    getShotStatisticsUseCase.getGrinderSettingAnalysis(currentBeanId).getOrNull()
                } else {
                    null
                }

                val filteredShots = shotsFlow(filter).firstOrNull()?.getOrNull().orEmpty()
                val aggregateAnalysis = if (filteredShots.isEmpty()) {
                    null
                } else {
                    getShotQualityAnalysisUseCase.calculateAggregateQualityAnalysis(
                        shots = filteredShots,
                        allShots = filteredShots
                    )
                }

                _uiState.value = _uiState.value.copy(
                    analysisLoading = false,
                    overallStatistics = overallStats,
                    shotTrends = trends,
                    brewRatioAnalysis = brewRatioAnalysis,
                    extractionTimeAnalysis = extractionTimeAnalysis,
                    grinderSettingAnalysis = grinderAnalysis,
                    aggregateQualityAnalysis = aggregateAnalysis
                )
            } catch (e: CancellationException) {
                throw e
            } catch (exception: Exception) {
                _uiState.value = _uiState.value.copy(
                    analysisLoading = false,
                    error = stringResourceProvider.getString(
                        R.string.error_failed_to_load_analysis,
                        exception.message ?: ""
                    )
                )
            }
        }
    }

    fun loadMore() {
        if (isLoadingMore || !hasMoreData) return

        viewModelScope.launch {
            isLoadingMore = true
            _uiState.value = _uiState.value.copy(isLoadingMore = true)

            try {
                currentPaginationConfig = currentPaginationConfig.copy(
                    page = currentPaginationConfig.page + 1
                )

                loadPage(_currentFilter.value, currentPaginationConfig).fold(
                    onSuccess = { page ->
                        val newShots = _uiState.value.shots + page.items
                        _uiState.value = _uiState.value.copy(
                            shots = newShots,
                            hasMorePages = page.hasNextPage,
                            isLoadingMore = false,
                            error = null
                        )
                        hasMoreData = page.hasNextPage
                    },
                    onFailure = { error ->
                        _uiState.value = _uiState.value.copy(
                            isLoadingMore = false,
                            error = domainErrorTranslator.translateError(error)
                        )
                        currentPaginationConfig = currentPaginationConfig.copy(
                            page = currentPaginationConfig.page - 1
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (exception: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoadingMore = false,
                    error = stringResourceProvider.getString(
                        R.string.error_failed_to_load_more_shots,
                        exception.message ?: ""
                    )
                )
                currentPaginationConfig = currentPaginationConfig.copy(
                    page = currentPaginationConfig.page - 1
                )
            } finally {
                isLoadingMore = false
            }
        }
    }

    fun getAchievementForShot(shot: Shot): Achievement? =
        insightsCalculator.getAchievementForShot(
            shot = shot,
            allShots = _uiState.value.shots,
            beanName = getBeanName(shot.beanId)
        )

    override fun onCleared() {
        super.onCleared()
        memoryOptimizer.cancelMemoryCleanup(COMPONENT_ID)
    }
}

private data class ReactiveShotUpdate(
    val paginatedShots: List<Shot>,
    val chronologicalShots: List<Shot>,
    val hasMore: Boolean,
    val insights: CoachingInsights?
)

/**
 * UI state for the Shot History screen
 */
data class ShotHistoryUiState(
    val isLoading: Boolean = false,
    val shots: List<Shot> = emptyList(),
    // Full unpaginated shot history for the active filter in chronological order (oldest first)
    val analysisShots: List<Shot> = emptyList(),
    val availableBeans: List<Bean> = emptyList(),
    val error: String? = null,
    val showAnalysis: Boolean = false,
    val analysisLoading: Boolean = false,
    val overallStatistics: OverallStatistics? = null,
    val shotTrends: ShotTrends? = null,
    val brewRatioAnalysis: BrewRatioAnalysis? = null,
    val extractionTimeAnalysis: ExtractionTimeAnalysis? = null,
    val grinderSettingAnalysis: GrinderSettingAnalysis? = null,
    // Pagination state
    val isLoadingMore: Boolean = false,
    val hasMorePages: Boolean = true,
    // Coaching insights
    val coachingInsights: CoachingInsights? = null,
    // Canonical quality score per shot, computed against the whole bean history
    val qualityScores: Map<String, Int> = emptyMap(),
    // Aggregate quality analysis (Epic 5)
    val aggregateQualityAnalysis: AggregateQualityAnalysis? = null
) {
    val isEmpty: Boolean
        get() = shots.isEmpty() && !isLoading

    val hasAnalysisData: Boolean
        get() = overallStatistics != null || shotTrends != null || brewRatioAnalysis != null
}

/**
 * Coaching insights for the current bean or filtered view.
 * Provides retrospective analysis to help users understand their brewing journey.
 */
data class CoachingInsights(
    val beanId: String?, // null if showing all beans
    val beanName: String?, // null if showing all beans
    val recentTrend: RecentTrend?,
    val dialInStatus: DialInStatus?
)

/**
 * Recent trend analysis for the last 3-5 shots with a specific bean.
 * Helps users understand their recent brewing patterns.
 */
data class RecentTrend(
    val shotCount: Int, // Number of recent shots analyzed (3-5)
    val perfectShotCount: Int, // How many were perfect
    val goodShotCount: Int, // How many were good (within range)
    val averageQualityScore: Int, // Average quality score (0-100)
    val consistencyMessage: String // E.g., "Your last 3 shots were consistently good!"
)

/**
 * Dial-in status for a specific bean.
 * Tracks the journey to finding optimal settings.
 */
data class DialInStatus(
    val isDialedIn: Boolean, // Has the user found good settings?
    val shotCount: Int, // Total shots with this bean
    val shotsToDialIn: Int?, // How many shots it took to dial in (null if not yet dialed in)
    val statusMessage: String // E.g., "Dialed in Fazenda in 5 shots!"
)

/**
 * Achievement for a specific shot with a specific bean.
 * Represents a milestone or notable accomplishment in the brewing journey.
 */
data class Achievement(
    val type: AchievementType,
    val label: String, // Translatable label text
    val beanId: String, // Bean this achievement is tied to
    val beanName: String // Bean name for display
)

/**
 * Type of achievement to determine display color and significance.
 */
enum class AchievementType {
    FIRST_PERFECT, // First perfect shot with this bean
    DIALED_IN, // Successfully dialed in the bean
    CONSISTENCY // Consistency streak with the bean
}
