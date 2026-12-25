package com.jodli.coffeeshottimer.domain.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Centralized locale-aware decimal parsing, formatting, and exact step arithmetic.
 *
 * Accepts both `.` and `,` as decimal separators so non-US locales (German, Italian, etc.)
 * parse reliably, and performs step arithmetic in [BigDecimal] so fractional increments
 * (0.1 g weights, 0.2 grind steps) never drift or truncate.
 */
object DecimalUtils {

    private val DECIMAL_PATTERN = Regex("^[+-]?(\\d+(\\.\\d*)?|\\.\\d+)$")
    private val TENTH = BigDecimal("0.1")
    private const val WEIGHT_SCALE = 1

    /**
     * Parses a user-entered decimal string, accepting both `.` and `,` as decimal separators.
     * Returns null for blank, malformed, or non-finite values.
     */
    fun parseDouble(input: String): Double? {
        val normalized = input.trim().replace(',', '.')
        if (!DECIMAL_PATTERN.matches(normalized)) return null
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /**
     * Parses a user-entered decimal string as a [Float], accepting both `.` and `,`.
     */
    fun parseFloat(input: String): Float? {
        return parseDouble(input)?.toFloat()?.takeIf { it.isFinite() }
    }

    /**
     * Rounds [value] to [scale] decimal places using half-up rounding.
     */
    fun roundToScale(value: Double, scale: Int = WEIGHT_SCALE): Double {
        if (!value.isFinite()) return value
        return BigDecimal.valueOf(value)
            .setScale(scale, RoundingMode.HALF_UP)
            .toDouble()
    }

    /**
     * Steps [current] by [delta] using exact decimal arithmetic, clamped to [min]..[max]
     * and rounded to [scale] decimal places.
     */
    fun stepBy(
        current: Double,
        delta: Double,
        min: Double,
        max: Double,
        scale: Int = WEIGHT_SCALE
    ): Double {
        val bdMin = BigDecimal.valueOf(min)
        val bdMax = BigDecimal.valueOf(max)
        val next = BigDecimal.valueOf(current)
            .add(BigDecimal.valueOf(delta))
            .setScale(scale, RoundingMode.HALF_UP)
            .coerceIn(bdMin, bdMax)
        return next.toDouble()
    }

    /**
     * Snaps [value] onto the nearest discrete step starting from [min] in increments of [stepSize],
     * clamped to [min]..[max]. Uses exact [BigDecimal] math so float slider noise never drifts.
     */
    fun snapToStep(
        value: Double,
        min: Double,
        max: Double,
        stepSize: Double
    ): Double {
        val bdMin = BigDecimal.valueOf(min)
        val bdMax = BigDecimal.valueOf(max)
        val bdStep = BigDecimal.valueOf(stepSize)
        if (bdStep <= BigDecimal.ZERO) return value.coerceIn(min, max)

        val clamped = BigDecimal.valueOf(value).coerceIn(bdMin, bdMax)
        val stepIndex = clamped.subtract(bdMin)
            .divide(bdStep, 0, RoundingMode.HALF_UP)
        val snapped = bdMin.add(stepIndex.multiply(bdStep))
        return snapped.coerceIn(bdMin, bdMax).toDouble()
    }

    /**
     * Returns the exact number of [stepSize] intervals that fit between [min] and [max].
     */
    fun countStepIntervals(min: Double, max: Double, stepSize: Double): Int {
        val bdMin = BigDecimal.valueOf(min)
        val bdMax = BigDecimal.valueOf(max)
        val bdStep = BigDecimal.valueOf(stepSize)
        if (bdStep <= BigDecimal.ZERO || bdMax <= bdMin) return 0
        return bdMax.subtract(bdMin).divideToIntegralValue(bdStep).toInt()
    }

    /**
     * Returns the Compose `Slider` `steps` parameter (intermediate tick count, excluding endpoints).
     */
    fun sliderSteps(min: Double, max: Double, stepSize: Double): Int {
        return (countStepIntervals(min, max, stepSize) - 1).coerceAtLeast(0)
    }

    /**
     * Adjusts a grind setting by [steps] increments of [stepSize] (negative for finer, positive for coarser),
     * clamped to [min]..[max], returning both the new setting and the actual number of steps moved.
     */
    fun adjustGrindSetting(
        current: Double,
        steps: Int,
        stepSize: Double,
        min: Double,
        max: Double
    ): Pair<Double, Int> {
        val bdCurrent = BigDecimal.valueOf(current)
        val bdStep = BigDecimal.valueOf(stepSize)
        val bdMin = BigDecimal.valueOf(min)
        val bdMax = BigDecimal.valueOf(max)
        val delta = bdStep.multiply(BigDecimal.valueOf(steps.toLong()))
        val newValue = bdCurrent.add(delta).coerceIn(bdMin, bdMax)
        val actualSteps = newValue.subtract(bdCurrent).abs()
            .divide(bdStep, 0, RoundingMode.HALF_UP)
            .toInt()
        return newValue.toDouble() to actualSteps
    }

    /**
     * Returns true when [value] is an exact multiple of 0.1.
     */
    fun isMultipleOfTenth(value: Double): Boolean {
        if (!value.isFinite()) return false
        return BigDecimal.valueOf(value).remainder(TENTH).compareTo(BigDecimal.ZERO) == 0
    }

    /**
     * Formats a gram weight for display in [locale]: whole numbers omit `.0` (e.g. `18`),
     * fractional weights show one decimal place (e.g. `18.2` in en, `18,2` in de/it).
     */
    fun formatWeight(grams: Double, locale: Locale = Locale.getDefault()): String {
        val rounded = BigDecimal.valueOf(grams).setScale(WEIGHT_SCALE, RoundingMode.HALF_UP)
        val normalized = rounded.stripTrailingZeros()
        val pattern = if (normalized.scale() <= 0) "0" else "0.0"
        return DecimalFormat(pattern, DecimalFormatSymbols(locale)).format(rounded)
    }

    /**
     * Formats a gram weight in canonical dot-decimal form for internal state/storage
     * (`18` for 18.0, `18.2` for 18.2).
     */
    fun formatWeightCanonical(grams: Double): String {
        return formatWeight(grams, Locale.ROOT)
    }

    /**
     * Formats a grind value according to [stepSize] decimal precision (e.g. `1.0` -> integer,
     * `0.2` or `1.5` -> 1 decimal, `1.25` -> 2 decimals).
     */
    fun formatGrindValue(value: Double, stepSize: Double, locale: Locale = Locale.ROOT): String {
        val scale = BigDecimal.valueOf(stepSize).stripTrailingZeros().scale().coerceAtLeast(0)
        val rounded = BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP)
        val pattern = if (scale == 0) "0" else "0." + "0".repeat(scale)
        return DecimalFormat(pattern, DecimalFormatSymbols(locale)).format(rounded)
    }
}
