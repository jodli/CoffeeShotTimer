package com.jodli.coffeeshottimer.domain.usecase

import com.jodli.coffeeshottimer.data.model.GrinderConfiguration
import com.jodli.coffeeshottimer.data.repository.GrinderConfigRepository
import com.jodli.coffeeshottimer.domain.exception.DomainException
import com.jodli.coffeeshottimer.domain.model.AdjustmentDirection
import com.jodli.coffeeshottimer.domain.model.ConfidenceLevel
import com.jodli.coffeeshottimer.domain.model.DomainErrorCode
import com.jodli.coffeeshottimer.domain.model.GrindAdjustmentRecommendation
import com.jodli.coffeeshottimer.domain.model.TastePrimary
import com.jodli.coffeeshottimer.domain.util.DecimalUtils
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Use case for calculating grind adjustment recommendations based on shot performance.
 *
 * This use case implements the core business logic for providing actionable grind advice
 * to users based on their taste feedback and extraction metrics. The recommendations
 * follow established espresso extraction principles:
 *
 * - Sour taste or fast extraction (< 25s) → Grind finer to increase extraction
 * - Bitter taste or slow extraction (> 30s) → Grind coarser to decrease extraction
 * - Perfect taste with optimal timing (25-30s) → No change needed
 *
 * The adjustment magnitude scales with the severity of the deviation, and all
 * recommendations respect the user's grinder configuration limits.
 */
@Singleton
class CalculateGrindAdjustmentUseCase @Inject constructor(
    private val grinderConfigRepository: GrinderConfigRepository
) {

    companion object {
        // Optimal extraction time range based on espresso brewing standards
        private const val OPTIMAL_MIN_TIME = 25
        private const val OPTIMAL_MAX_TIME = 30

        // Deviation thresholds for adjustment step calculation
        private const val MINOR_DEVIATION_THRESHOLD = 3
        private const val MODERATE_DEVIATION_THRESHOLD = 6

        // Step adjustment amounts
        private const val MINOR_ADJUSTMENT_STEPS = 1
        private const val MODERATE_ADJUSTMENT_STEPS = 2
        private const val MAJOR_ADJUSTMENT_STEPS = 3
    }

    /**
     * Calculate grind adjustment recommendation based on shot performance.
     *
     * @param currentGrindSetting The grind setting used for the current shot
     * @param extractionTimeSeconds The extraction time in seconds
     * @param tasteFeedback Optional taste feedback from the user
     * @return Result containing the grind adjustment recommendation or error
     */
    suspend fun calculateAdjustment(
        currentGrindSetting: String,
        extractionTimeSeconds: Int,
        tasteFeedback: TastePrimary?
    ): Result<GrindAdjustmentRecommendation> {
        return try {
            val grinderConfig = loadGrinderConfig().getOrElse { return Result.failure(it) }
            val currentValue = DecimalUtils.parseDouble(currentGrindSetting)
            when {
                currentValue == null -> Result.failure(
                    DomainException(
                        DomainErrorCode.INVALID_GRIND_SETTING,
                        "Invalid grind setting format: $currentGrindSetting"
                    )
                )
                extractionTimeSeconds < 0 -> Result.failure(
                    DomainException(
                        DomainErrorCode.INVALID_EXTRACTION_TIME,
                        "Extraction time cannot be negative: $extractionTimeSeconds"
                    )
                )
                else -> {
                    val timeDeviation = calculateTimeDeviation(extractionTimeSeconds)
                    val recommendation = determineRecommendation(
                        grinderConfig = grinderConfig,
                        currentGrindSetting = currentGrindSetting,
                        currentValue = currentValue,
                        extractionTimeSeconds = extractionTimeSeconds,
                        timeDeviation = timeDeviation,
                        tasteFeedback = tasteFeedback
                    )
                    Result.success(recommendation)
                }
            }
        } catch (exception: Exception) {
            Result.failure(
                DomainException(
                    DomainErrorCode.CALCULATION_ERROR,
                    "Failed to calculate grind adjustment",
                    exception
                )
            )
        }
    }

    private suspend fun loadGrinderConfig(): Result<GrinderConfiguration> {
        val configResult = grinderConfigRepository.getCurrentConfig()
        val config = configResult.getOrNull()
        return when {
            configResult.isFailure -> Result.failure(
                configResult.exceptionOrNull() ?: DomainException(
                    DomainErrorCode.GRINDER_CONFIG_NOT_FOUND,
                    "Failed to get grinder configuration"
                )
            )
            config == null -> Result.failure(
                DomainException(
                    DomainErrorCode.GRINDER_CONFIG_NOT_FOUND,
                    "No grinder configuration found"
                )
            )
            else -> Result.success(config)
        }
    }

    private fun determineRecommendation(
        grinderConfig: GrinderConfiguration,
        currentGrindSetting: String,
        currentValue: Double,
        extractionTimeSeconds: Int,
        timeDeviation: Int,
        tasteFeedback: TastePrimary?
    ): GrindAdjustmentRecommendation {
        return when {
            // First priority: Taste feedback (direct indicator of extraction quality)
            tasteFeedback == TastePrimary.BITTER -> {
                calculateCoarserAdjustment(grinderConfig, currentValue, timeDeviation, tasteFeedback)
            }
            tasteFeedback == TastePrimary.SOUR -> {
                calculateFinerAdjustment(grinderConfig, currentValue, timeDeviation, tasteFeedback)
            }
            // Second priority: Timing-based recommendations (when no taste feedback)
            extractionTimeSeconds < OPTIMAL_MIN_TIME -> {
                calculateFinerAdjustment(grinderConfig, currentValue, timeDeviation, tasteFeedback)
            }
            extractionTimeSeconds > OPTIMAL_MAX_TIME -> {
                calculateCoarserAdjustment(grinderConfig, currentValue, timeDeviation, tasteFeedback)
            }
            else -> {
                createNoChangeRecommendation(currentGrindSetting, extractionTimeSeconds, tasteFeedback)
            }
        }
    }

    /**
     * Calculate time deviation from optimal extraction range.
     * @param extractionTimeSeconds The actual extraction time
     * @return Deviation in seconds (negative = too fast, positive = too slow, 0 = optimal)
     */
    private fun calculateTimeDeviation(extractionTimeSeconds: Int): Int {
        return when {
            extractionTimeSeconds < OPTIMAL_MIN_TIME -> extractionTimeSeconds - OPTIMAL_MIN_TIME
            extractionTimeSeconds > OPTIMAL_MAX_TIME -> extractionTimeSeconds - OPTIMAL_MAX_TIME
            else -> 0
        }
    }

    /**
     * Calculate a finer grind adjustment recommendation.
     */
    private fun calculateFinerAdjustment(
        config: GrinderConfiguration,
        currentValue: Double,
        timeDeviation: Int,
        tasteFeedback: TastePrimary?
    ): GrindAdjustmentRecommendation {
        val adjustmentSteps = calculateAdjustmentSteps(abs(timeDeviation))
        val (newValue, actualSteps) = DecimalUtils.adjustGrindSetting(
            current = currentValue,
            steps = -adjustmentSteps,
            stepSize = config.stepSize,
            min = config.scaleMin.toDouble(),
            max = config.scaleMax.toDouble()
        )

        val confidence = calculateConfidence(timeDeviation, tasteFeedback)

        return GrindAdjustmentRecommendation(
            currentGrindSetting = config.formatGrindValue(currentValue),
            suggestedGrindSetting = config.formatGrindValue(newValue),
            adjustmentDirection = AdjustmentDirection.FINER,
            adjustmentSteps = actualSteps,
            extractionTimeDeviation = timeDeviation,
            tasteIssue = tasteFeedback,
            confidence = confidence
        )
    }

    /**
     * Calculate a coarser grind adjustment recommendation.
     */
    private fun calculateCoarserAdjustment(
        config: GrinderConfiguration,
        currentValue: Double,
        timeDeviation: Int,
        tasteFeedback: TastePrimary?
    ): GrindAdjustmentRecommendation {
        val adjustmentSteps = calculateAdjustmentSteps(abs(timeDeviation))
        val (newValue, actualSteps) = DecimalUtils.adjustGrindSetting(
            current = currentValue,
            steps = adjustmentSteps,
            stepSize = config.stepSize,
            min = config.scaleMin.toDouble(),
            max = config.scaleMax.toDouble()
        )

        val confidence = calculateConfidence(timeDeviation, tasteFeedback)

        return GrindAdjustmentRecommendation(
            currentGrindSetting = config.formatGrindValue(currentValue),
            suggestedGrindSetting = config.formatGrindValue(newValue),
            adjustmentDirection = AdjustmentDirection.COARSER,
            adjustmentSteps = actualSteps,
            extractionTimeDeviation = timeDeviation,
            tasteIssue = tasteFeedback,
            confidence = confidence
        )
    }

    /**
     * Create a no-change recommendation for optimal shots.
     */
    private fun createNoChangeRecommendation(
        currentGrindSetting: String,
        extractionTimeSeconds: Int,
        tasteFeedback: TastePrimary?
    ): GrindAdjustmentRecommendation {
        return GrindAdjustmentRecommendation(
            currentGrindSetting = currentGrindSetting,
            suggestedGrindSetting = currentGrindSetting,
            adjustmentDirection = AdjustmentDirection.NO_CHANGE,
            adjustmentSteps = 0,
            extractionTimeDeviation = calculateTimeDeviation(extractionTimeSeconds),
            tasteIssue = tasteFeedback,
            confidence = ConfidenceLevel.HIGH
        )
    }

    /**
     * Calculate the number of adjustment steps based on deviation magnitude.
     * @param deviationMagnitude Absolute value of the time deviation
     * @return Number of steps to adjust
     */
    private fun calculateAdjustmentSteps(deviationMagnitude: Int): Int {
        return when {
            deviationMagnitude <= MINOR_DEVIATION_THRESHOLD -> MINOR_ADJUSTMENT_STEPS
            deviationMagnitude <= MODERATE_DEVIATION_THRESHOLD -> MODERATE_ADJUSTMENT_STEPS
            else -> MAJOR_ADJUSTMENT_STEPS
        }
    }

    /**
     * Calculate confidence level based on available evidence.
     * @param timeDeviation Deviation from optimal extraction time
     * @param tasteFeedback User's taste feedback
     * @return Confidence level of the recommendation
     */
    private fun calculateConfidence(timeDeviation: Int, tasteFeedback: TastePrimary?): ConfidenceLevel {
        val hasStrongTimeEvidence = abs(timeDeviation) >= MINOR_DEVIATION_THRESHOLD
        val hasTasteEvidence = tasteFeedback != null && tasteFeedback != TastePrimary.PERFECT

        return when {
            hasStrongTimeEvidence && hasTasteEvidence -> ConfidenceLevel.HIGH
            hasStrongTimeEvidence || hasTasteEvidence -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }
    }
}
