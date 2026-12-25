@file:Suppress("MagicNumber") // Canvas drawing coordinates and graph calculations require literal values

package com.jodli.coffeeshottimer.ui.components.analytics

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jodli.coffeeshottimer.R
import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.domain.model.TastePrimary
import com.jodli.coffeeshottimer.domain.usecase.QualityTier
import com.jodli.coffeeshottimer.domain.util.DecimalUtils
import com.jodli.coffeeshottimer.ui.components.ValidationUtils
import com.jodli.coffeeshottimer.ui.theme.CoffeeShotTimerTheme
import com.jodli.coffeeshottimer.ui.theme.LocalSpacing
import com.jodli.coffeeshottimer.ui.theme.ZoneColors
import com.jodli.coffeeshottimer.ui.theme.zoneColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Minimum points before the trend graph renders a curve. */
internal const val MIN_POINTS_FOR_TREND = 5

/** Metrics supported by the trend line graph. */
enum class TrendMetric {
    SCORE,
    TIME,
    RATIO,
    GRIND
}

@StringRes
fun TrendMetric.labelRes(): Int = when (this) {
    TrendMetric.SCORE -> R.string.trend_metric_score
    TrendMetric.TIME -> R.string.trend_metric_time
    TrendMetric.RATIO -> R.string.trend_metric_ratio
    TrendMetric.GRIND -> R.string.trend_metric_grind
}

/**
 * Single data point on [TrendLineGraph].
 *
 * @param date Date of the shot
 * @param value Numeric metric value (score 0-100, seconds, brew ratio, or grind setting)
 * @param taste Optional primary taste feedback used to colour dots on non-score metrics
 */
data class TrendDataPoint(
    val date: LocalDate,
    val value: Float,
    val taste: TastePrimary? = null
)

/** Computed Y-axis bounds, tick positions, and optional target band or dashed tick lines. */
internal data class YAxisScale(
    val min: Float,
    val max: Float,
    val ticks: List<Float>,
    val targetBand: ClosedFloatingPointRange<Float>? = null,
    val drawDashedTicks: Boolean = false
)

/**
 * Builds chronologically ordered [TrendDataPoint]s from chronologically ordered [shots].
 * Non-numeric grind settings are skipped cleanly on [TrendMetric.GRIND].
 */
internal fun buildTrendPoints(
    shots: List<Shot>,
    qualityScores: Map<String, Int>,
    metric: TrendMetric
): List<TrendDataPoint> = shots.mapNotNull { shot ->
    val value = when (metric) {
        TrendMetric.SCORE -> qualityScores[shot.id]?.toFloat()
        TrendMetric.TIME -> shot.extractionTimeSeconds.toFloat()
        TrendMetric.RATIO -> shot.brewRatio.toFloat()
        TrendMetric.GRIND -> DecimalUtils.parseDouble(shot.grinderSetting)?.toFloat()
    } ?: return@mapNotNull null

    TrendDataPoint(
        date = shot.timestamp.toLocalDate(),
        value = value,
        taste = shot.tastePrimary
    )
}

/** Computes Y-axis range, ticks, and reference markers for [metric]. */
internal fun computeYAxisScale(metric: TrendMetric, values: List<Float>): YAxisScale = when (metric) {
    TrendMetric.SCORE -> YAxisScale(
        min = 0f,
        max = 100f,
        ticks = listOf(QualityTier.GOOD_MIN_SCORE.toFloat(), QualityTier.EXCELLENT_MIN_SCORE.toFloat()),
        drawDashedTicks = true
    )
    TrendMetric.TIME -> {
        val bandMin = ValidationUtils.OPTIMAL_EXTRACTION_TIME_MIN.toFloat()
        val bandMax = ValidationUtils.OPTIMAL_EXTRACTION_TIME_MAX.toFloat()
        val dataMin = minOf(values.min(), bandMin)
        val dataMax = maxOf(values.max(), bandMax)
        val pad = ((dataMax - dataMin) * 0.15f).coerceAtLeast(3f)
        val yMin = (floor((dataMin - pad) / 5f) * 5f).coerceAtLeast(0f)
        val yMax = ceil((dataMax + pad) / 5f) * 5f
        YAxisScale(
            min = yMin,
            max = yMax,
            ticks = buildBandTicks(yMin, yMax, bandMin, bandMax),
            targetBand = bandMin..bandMax
        )
    }
    TrendMetric.RATIO -> {
        val bandMin = ValidationUtils.OPTIMAL_BREW_RATIO_MIN.toFloat()
        val bandMax = ValidationUtils.OPTIMAL_BREW_RATIO_MAX.toFloat()
        val dataMin = minOf(values.min(), bandMin)
        val dataMax = maxOf(values.max(), bandMax)
        val pad = ((dataMax - dataMin) * 0.15f).coerceAtLeast(0.25f)
        // Snap to 0.5 steps so Y-axis ticks match %.1f labels (1:1.5, 1:2.0, 1:2.5, 1:3.0)
        val yMin = (floor((dataMin - pad) / 0.5f) * 0.5f).coerceAtLeast(0.5f)
        val yMax = ceil((dataMax + pad) / 0.5f) * 0.5f
        YAxisScale(
            min = yMin,
            max = yMax,
            ticks = buildBandTicks(yMin, yMax, bandMin, bandMax),
            targetBand = bandMin..bandMax
        )
    }
    TrendMetric.GRIND -> {
        val rawMin = values.min()
        val rawMax = values.max()
        val isFlat = rawMax - rawMin < 1e-4f
        val (yMin, yMax) = if (isFlat) {
            (rawMin - 1f).coerceAtLeast(0f) to (rawMax + 1f)
        } else {
            val pad = (rawMax - rawMin) * 0.12f
            (rawMin - pad).coerceAtLeast(0f) to (rawMax + pad)
        }
        val ticks = if (isFlat) {
            listOf(rawMin)
        } else {
            listOf(rawMin, (rawMin + rawMax) / 2f, rawMax)
        }
        YAxisScale(
            min = yMin,
            max = yMax,
            ticks = ticks
        )
    }
}

private fun buildBandTicks(yMin: Float, yMax: Float, bandMin: Float, bandMax: Float): List<Float> {
    val span = (yMax - yMin).coerceAtLeast(1e-4f)
    val minSeparation = span * 0.15f
    return buildList {
        if (bandMin - yMin >= minSeparation) add(yMin)
        add(bandMin)
        add(bandMax)
        if (yMax - bandMax >= minSeparation) add(yMax)
    }
}

/** Formats a numeric value for Y-axis ticks and tooltips. */
internal fun formatMetricValue(metric: TrendMetric, value: Float): String = when (metric) {
    TrendMetric.SCORE -> value.roundToInt().toString()
    TrendMetric.TIME -> "${value.roundToInt()}s"
    TrendMetric.RATIO -> "1:${String.format(Locale.ROOT, "%.1f", value)}"
    TrendMetric.GRIND -> DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT))
        .format(value.toDouble())
}

/** Formats the tap tooltip label, appending the taste label on non-score metrics. */
internal fun formatTooltipText(
    metric: TrendMetric,
    point: TrendDataPoint,
    tasteLabel: String?
): String {
    val base = formatMetricValue(metric, point.value)
    return if (metric != TrendMetric.SCORE && tasteLabel != null) {
        "$base · $tasteLabel"
    } else {
        base
    }
}

/**
 * Multi-metric trend line chart in the app's control-chart language:
 * one ink line and axes, dashed reference lines (Score) or shaded target band (Time, Ratio),
 * and dots coloured by quality tier (Score) or taste feedback (Time, Ratio, Grind).
 */
@Composable
fun TrendLineGraph(
    dataPoints: List<TrendDataPoint>,
    modifier: Modifier = Modifier,
    metric: TrendMetric = TrendMetric.SCORE
) {
    val spacing = LocalSpacing.current
    var selectedIndex by remember(metric, dataPoints) { mutableStateOf<Int?>(null) }

    if (dataPoints.size < MIN_POINTS_FOR_TREND) {
        val emptyMessageRes = if (metric == TrendMetric.GRIND) {
            R.string.analytics_trend_insufficient_grind_data
        } else {
            R.string.analytics_trend_insufficient_data
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(200.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(emptyMessageRes, MIN_POINTS_FOR_TREND),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val scale = remember(metric, dataPoints) {
        computeYAxisScale(metric, dataPoints.map { it.value })
    }
    val metricLabel = stringResource(metric.labelRes())
    val graphDescription = stringResource(R.string.cd_trend_graph, metricLabel, dataPoints.size)
    val tasteLabels = mapOf(
        TastePrimary.SOUR to stringResource(R.string.taste_sour),
        TastePrimary.PERFECT to stringResource(R.string.taste_perfect),
        TastePrimary.BITTER to stringResource(R.string.taste_bitter)
    )
    val selectedTooltipText = selectedIndex?.let { idx ->
        val point = dataPoints[idx]
        formatTooltipText(metric, point, point.taste?.let(tasteLabels::get))
    }

    val textMeasurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelSmall
        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val tooltipStyle = MaterialTheme.typography.labelMedium
        .copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
    val inkColor = MaterialTheme.colorScheme.onSurface
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val tooltipBgColor = MaterialTheme.colorScheme.surface
    val zones = MaterialTheme.zoneColors

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(240.dp)
            .padding(vertical = spacing.small)
            .semantics {
                contentDescription = graphDescription
                if (selectedTooltipText != null) {
                    stateDescription = selectedTooltipText
                }
            }
            .pointerInput(metric, dataPoints) {
                detectTapGestures { offset ->
                    val left = Y_AXIS_LEFT_DP.dp.toPx()
                    val right = size.width - GRAPH_RIGHT_DP.dp.toPx()
                    val plotWidth = (right - left).coerceAtLeast(1f)
                    val pointSpacing = plotWidth / (dataPoints.size - 1)
                    val index = ((offset.x - left) / pointSpacing)
                        .roundToInt()
                        .coerceIn(0, dataPoints.lastIndex)
                    selectedIndex = if (selectedIndex == index) null else index
                }
            }
    ) {
        val plot = Rect(
            left = Y_AXIS_LEFT_DP.dp.toPx(),
            top = GRAPH_TOP_DP.dp.toPx(),
            right = size.width - GRAPH_RIGHT_DP.dp.toPx(),
            bottom = size.height - GRAPH_BOTTOM_DP.dp.toPx()
        )

        scale.targetBand?.let { band ->
            drawTargetBand(band, scale, zones, plot)
        }
        if (scale.drawDashedTicks) {
            drawDashedTickLines(scale, gridColor, plot)
        }
        drawYAxisTicks(scale, metric, textMeasurer, textStyle, plot)
        drawAxes(inkColor, plot)
        drawTrendSeries(
            dataPoints = dataPoints,
            metric = metric,
            scale = scale,
            selectedIndex = selectedIndex,
            inkColor = inkColor,
            zones = zones,
            textMeasurer = textMeasurer,
            textStyle = textStyle,
            plot = plot
        )
        if (selectedIndex != null && selectedTooltipText != null) {
            val index = selectedIndex!!
            drawTooltip(
                index = index,
                totalCount = dataPoints.size,
                value = dataPoints[index].value,
                scale = scale,
                tooltipText = selectedTooltipText,
                tooltipStyle = tooltipStyle,
                tooltipBgColor = tooltipBgColor,
                inkColor = inkColor,
                textMeasurer = textMeasurer,
                plot = plot
            )
        }
    }
}

private const val Y_AXIS_LEFT_DP = 44f
private const val GRAPH_TOP_DP = 16f
private const val GRAPH_RIGHT_DP = 12f
private const val GRAPH_BOTTOM_DP = 24f

private fun xFor(index: Int, totalCount: Int, plot: Rect): Float =
    plot.left + index * (plot.width / (totalCount - 1))

private fun valueToY(value: Float, scale: YAxisScale, plot: Rect): Float {
    val span = (scale.max - scale.min).coerceAtLeast(1e-4f)
    val fraction = ((value - scale.min) / span).coerceIn(0f, 1f)
    return plot.bottom - fraction * plot.height
}

private fun dotColorFor(
    metric: TrendMetric,
    point: TrendDataPoint,
    zones: ZoneColors,
    inkColor: Color
): Color = when (metric) {
    TrendMetric.SCORE -> zones.forScore(point.value.roundToInt())
    TrendMetric.TIME, TrendMetric.RATIO, TrendMetric.GRIND -> when (point.taste) {
        TastePrimary.SOUR -> zones.fast
        TastePrimary.PERFECT -> zones.ideal
        TastePrimary.BITTER -> zones.slow
        null -> inkColor
    }
}

private fun DrawScope.drawTargetBand(
    band: ClosedFloatingPointRange<Float>,
    scale: YAxisScale,
    zones: ZoneColors,
    plot: Rect
) {
    val topY = valueToY(band.endInclusive, scale, plot)
    val bottomY = valueToY(band.start, scale, plot)
    drawRect(
        color = zones.idealContainer,
        topLeft = Offset(plot.left, topY),
        size = Size(plot.width, (bottomY - topY).coerceAtLeast(0f))
    )
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    drawLine(
        color = zones.ideal,
        start = Offset(plot.left, topY),
        end = Offset(plot.right, topY),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dash
    )
    drawLine(
        color = zones.ideal,
        start = Offset(plot.left, bottomY),
        end = Offset(plot.right, bottomY),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dash
    )
}

private fun DrawScope.drawDashedTickLines(
    scale: YAxisScale,
    gridColor: Color,
    plot: Rect
) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
    scale.ticks.forEach { value ->
        val y = valueToY(value, scale, plot)
        drawLine(
            color = gridColor,
            start = Offset(plot.left, y),
            end = Offset(plot.right, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dash
        )
    }
}

private fun DrawScope.drawYAxisTicks(
    scale: YAxisScale,
    metric: TrendMetric,
    textMeasurer: TextMeasurer,
    textStyle: TextStyle,
    plot: Rect
) {
    val tickRight = plot.left - 6.dp.toPx()
    scale.ticks.forEach { value ->
        val y = valueToY(value, scale, plot)
        val label = formatMetricValue(metric, value)
        val layout = textMeasurer.measure(label, textStyle, maxLines = 1)
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(
                x = (tickRight - layout.size.width).coerceAtLeast(0f),
                y = y - layout.size.height / 2f
            )
        )
    }
}

private fun DrawScope.drawAxes(inkColor: Color, plot: Rect) {
    val stroke = 1.5.dp.toPx()
    drawLine(inkColor, Offset(plot.left, plot.bottom), Offset(plot.left, plot.top), strokeWidth = stroke)
    drawLine(inkColor, Offset(plot.left, plot.bottom), Offset(plot.right, plot.bottom), strokeWidth = stroke)
}

@Suppress("LongParameterList")
private fun DrawScope.drawTrendSeries(
    dataPoints: List<TrendDataPoint>,
    metric: TrendMetric,
    scale: YAxisScale,
    selectedIndex: Int?,
    inkColor: Color,
    zones: ZoneColors,
    textMeasurer: TextMeasurer,
    textStyle: TextStyle,
    plot: Rect
) {
    val count = dataPoints.size
    val pointSpacing = plot.width / (count - 1)
    val path = Path()
    val dateFormatter = DateTimeFormatter.ofPattern("MMM dd")
    val labelGapPx = 6.dp.toPx()
    var lastLabelledDate: LocalDate? = null
    var lastLabelRight = Float.NEGATIVE_INFINITY

    dataPoints.forEachIndexed { index, point ->
        val x = xFor(index, count, plot)
        val y = valueToY(point.value, scale, plot)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)

        if (point.date != lastLabelledDate) {
            val dateLayout = textMeasurer.measure(point.date.format(dateFormatter), textStyle, maxLines = 1)
            val labelX = (x - dateLayout.size.width / 2f)
                .coerceIn(0f, (size.width - dateLayout.size.width).coerceAtLeast(0f))
            if (labelX >= lastLabelRight + labelGapPx) {
                lastLabelledDate = point.date
                lastLabelRight = labelX + dateLayout.size.width
                drawText(
                    textLayoutResult = dateLayout,
                    topLeft = Offset(x = labelX, y = plot.bottom + 4.dp.toPx())
                )
            }
        }
    }

    drawPath(
        path = path,
        color = inkColor,
        style = Stroke(width = 1.5.dp.toPx())
    )

    // Scale dot size and thin dense series so long histories stay legible instead of turning into a blob
    val dotRadius = minOf(4.dp.toPx(), (pointSpacing * 0.35f).coerceAtLeast(1.5.dp.toPx()))
    val drawRing = pointSpacing >= 10.dp.toPx()
    val dotStep = ceil(6.dp.toPx() / pointSpacing.coerceAtLeast(0.5f)).toInt().coerceAtLeast(1)
    val dotStroke = Stroke(width = 1.5.dp.toPx())

    dataPoints.forEachIndexed { index, point ->
        val isSelected = selectedIndex == index
        val shouldDrawDot = isSelected || index == 0 || index == dataPoints.lastIndex || index % dotStep == 0
        if (!shouldDrawDot) return@forEachIndexed

        val x = xFor(index, count, plot)
        val y = valueToY(point.value, scale, plot)
        val dotColor = dotColorFor(metric, point, zones, inkColor)

        if (isSelected) {
            drawCircle(
                color = dotColor,
                radius = 9.dp.toPx(),
                center = Offset(x, y),
                alpha = 0.25f
            )
        }
        drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
        if (drawRing || isSelected) {
            drawCircle(color = inkColor, radius = dotRadius, center = Offset(x, y), style = dotStroke)
        }
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawTooltip(
    index: Int,
    totalCount: Int,
    value: Float,
    scale: YAxisScale,
    tooltipText: String,
    tooltipStyle: TextStyle,
    tooltipBgColor: Color,
    inkColor: Color,
    textMeasurer: TextMeasurer,
    plot: Rect
) {
    val x = xFor(index, totalCount, plot)
    val y = valueToY(value, scale, plot)
    val layout = textMeasurer.measure(tooltipText, tooltipStyle, maxLines = 1)
    val hPad = 6.dp.toPx()
    val vPad = 4.dp.toPx()
    val boxWidth = layout.size.width + hPad * 2
    val boxHeight = layout.size.height + vPad * 2
    val gap = 8.dp.toPx()

    val boxLeft = (x - boxWidth / 2f).coerceIn(0f, (size.width - boxWidth).coerceAtLeast(0f))
    val aboveTop = y - boxHeight - gap
    val boxTop = if (aboveTop >= 0f) aboveTop else (y + gap).coerceAtMost(plot.bottom - boxHeight)

    drawRect(
        color = tooltipBgColor,
        topLeft = Offset(boxLeft, boxTop),
        size = Size(boxWidth, boxHeight)
    )
    drawRect(
        color = inkColor,
        topLeft = Offset(boxLeft, boxTop),
        size = Size(boxWidth, boxHeight),
        style = Stroke(width = 1.dp.toPx())
    )
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(boxLeft + hPad, boxTop + vPad)
    )
}

@Suppress("UnusedPrivateMember") // Preview function
@Preview(showBackground = true)
@Composable
private fun TrendLineGraphPreview() {
    CoffeeShotTimerTheme {
        val sampleData = listOf(
            TrendDataPoint(LocalDate.now().minusDays(20), 65f),
            TrendDataPoint(LocalDate.now().minusDays(18), 70f),
            TrendDataPoint(LocalDate.now().minusDays(15), 75f),
            TrendDataPoint(LocalDate.now().minusDays(12), 72f),
            TrendDataPoint(LocalDate.now().minusDays(10), 80f),
            TrendDataPoint(LocalDate.now().minusDays(7), 85f),
            TrendDataPoint(LocalDate.now().minusDays(5), 82f),
            TrendDataPoint(LocalDate.now().minusDays(3), 88f),
            TrendDataPoint(LocalDate.now().minusDays(1), 90f),
            TrendDataPoint(LocalDate.now(), 92f)
        )

        TrendLineGraph(
            dataPoints = sampleData,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
