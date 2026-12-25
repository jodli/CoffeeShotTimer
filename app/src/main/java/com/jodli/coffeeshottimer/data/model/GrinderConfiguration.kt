package com.jodli.coffeeshottimer.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.jodli.coffeeshottimer.domain.util.DecimalUtils
import java.time.LocalDateTime
import java.util.UUID

/**
 * GrinderConfiguration entity representing grinder scale settings in the database.
 * Stores the minimum and maximum values for the grinder scale range.
 */
@Entity(
    tableName = "grinder_configuration",
    indices = [
        androidx.room.Index(value = ["createdAt"])
    ]
)
data class GrinderConfiguration(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val scaleMin: Int,
    val scaleMax: Int,
    val stepSize: Double = DEFAULT_STEP_SIZE,
    val createdAt: LocalDateTime = LocalDateTime.now()
) {
    /**
     * Validates the grinder configuration according to business rules.
     * @return ValidationResult indicating if the configuration is valid and any error messages
     */
    fun validate(): ValidationResult {
        val errors = mutableListOf<String>()

        // Validate scale range
        if (scaleMin >= scaleMax) {
            errors.add("Minimum scale value must be less than maximum scale value")
        }

        // Validate reasonable range bounds
        if (scaleMin < 0) {
            errors.add("Minimum scale value cannot be negative")
        }

        if (scaleMax > MAX_SCALE_VALUE) {
            errors.add("Maximum scale value cannot exceed $MAX_SCALE_VALUE")
        }

        // Validate range size
        val rangeSize = scaleMax - scaleMin
        if (rangeSize < MIN_RANGE_SIZE) {
            errors.add("Scale range must have at least $MIN_RANGE_SIZE steps (current range: $rangeSize)")
        }

        if (rangeSize > MAX_RANGE_SIZE) {
            errors.add("Scale range cannot exceed $MAX_RANGE_SIZE steps (current range: $rangeSize)")
        }

        // Validate step size
        if (stepSize < MIN_STEP_SIZE) {
            errors.add("Step size must be at least $MIN_STEP_SIZE")
        }

        if (stepSize > MAX_STEP_SIZE) {
            errors.add("Step size cannot exceed $MAX_STEP_SIZE")
        }

        // Only allow 0.x steps (multiples of 0.1) when step size is below 1.0
        if (stepSize < 1.0 && !DecimalUtils.isMultipleOfTenth(stepSize)) {
            errors.add("Step size must be a multiple of 0.1")
        }

        // Check if step size makes sense for range
        if (stepSize > rangeSize) {
            errors.add("Step size cannot be larger than the range")
        }

        return ValidationResult(errors.isEmpty(), errors)
    }

    /**
     * Formats a grind value according to the step size precision.
     * @param value The grind value to format
     * @return Formatted string representation
     */
    fun formatGrindValue(value: Double): String {
        return DecimalUtils.formatGrindValue(value, stepSize)
    }

    companion object {
        private const val DEFAULT_STEP_SIZE = 0.5
        private const val MAX_SCALE_VALUE = 1000
        private const val MIN_RANGE_SIZE = 3
        private const val MAX_RANGE_SIZE = 100
        private const val MIN_STEP_SIZE = 0.01
        private const val MAX_STEP_SIZE = 10.0

        /**
         * Common preset configurations for popular grinder types.
         */
        val COMMON_PRESETS = listOf(
            GrinderConfiguration(scaleMin = 1, scaleMax = 10, stepSize = 0.5),
            GrinderConfiguration(scaleMin = 30, scaleMax = 80, stepSize = 1.0),
            GrinderConfiguration(scaleMin = 50, scaleMax = 60, stepSize = 0.1),
            GrinderConfiguration(scaleMin = 0, scaleMax = 100, stepSize = 1.0)
        )

        /**
         * Common step size presets.
         */
        val STEP_SIZE_PRESETS = listOf(0.1, 0.2, 0.5, 1.0)

        /**
         * Default configuration for new users.
         */
        val DEFAULT_CONFIGURATION = GrinderConfiguration(scaleMin = 1, scaleMax = 10, stepSize = DEFAULT_STEP_SIZE)
    }
}
