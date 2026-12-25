package com.jodli.coffeeshottimer.ui.components.analytics

import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.domain.model.TastePrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TrendLineGraphTest {

    private fun sampleShot(
        id: String,
        daysAgo: Long,
        timeSeconds: Int = 27,
        weightIn: Double = 18.0,
        weightOut: Double = 36.0,
        grinderSetting: String = "10.4",
        taste: TastePrimary? = null
    ) = Shot(
        id = id,
        beanId = "bean-1",
        coffeeWeightIn = weightIn,
        coffeeWeightOut = weightOut,
        extractionTimeSeconds = timeSeconds,
        grinderSetting = grinderSetting,
        timestamp = LocalDateTime.of(2026, 3, 20, 8, 0).minusDays(daysAgo),
        tastePrimary = taste
    )

    @Test
    fun `buildTrendPoints preserves chronological order for score and skips ungraded shots`() {
        val shots = listOf(
            sampleShot("s1", daysAgo = 3),
            sampleShot("s2", daysAgo = 2),
            sampleShot("s3", daysAgo = 1)
        )
        val scores = mapOf("s1" to 65, "s3" to 90)

        val points = buildTrendPoints(shots, scores, TrendMetric.SCORE)

        assertEquals(2, points.size)
        assertEquals(65f, points[0].value, 0.001f)
        assertEquals(90f, points[1].value, 0.001f)
        assertTrue(points[0].date.isBefore(points[1].date))
    }

    @Test
    fun `buildTrendPoints extracts time and ratio with taste overlay`() {
        val shots = listOf(
            sampleShot(
                id = "s1",
                daysAgo = 2,
                timeSeconds = 22,
                weightIn = 18.0,
                weightOut = 32.4,
                taste = TastePrimary.SOUR
            ),
            sampleShot(
                id = "s2",
                daysAgo = 1,
                timeSeconds = 28,
                weightIn = 18.0,
                weightOut = 39.6,
                taste = TastePrimary.PERFECT
            ),
            sampleShot(
                id = "s3",
                daysAgo = 0,
                timeSeconds = 34,
                weightIn = 18.0,
                weightOut = 45.0,
                taste = null
            )
        )

        val timePoints = buildTrendPoints(shots, emptyMap(), TrendMetric.TIME)
        assertEquals(listOf(22f, 28f, 34f), timePoints.map { it.value })
        assertEquals(listOf(TastePrimary.SOUR, TastePrimary.PERFECT, null), timePoints.map { it.taste })

        val ratioPoints = buildTrendPoints(shots, emptyMap(), TrendMetric.RATIO)
        assertEquals(listOf(1.8f, 2.2f, 2.5f), ratioPoints.map { it.value })
        assertEquals(listOf(TastePrimary.SOUR, TastePrimary.PERFECT, null), ratioPoints.map { it.taste })
    }

    @Test
    fun `buildTrendPoints for grind parses dot and comma decimals and skips non-numeric settings`() {
        val shots = listOf(
            sampleShot("s1", daysAgo = 4, grinderSetting = "10.2", taste = TastePrimary.SOUR),
            sampleShot("s2", daysAgo = 3, grinderSetting = "medium-fine", taste = TastePrimary.PERFECT),
            sampleShot("s3", daysAgo = 2, grinderSetting = "10,4", taste = TastePrimary.PERFECT),
            sampleShot("s4", daysAgo = 1, grinderSetting = "click 5", taste = TastePrimary.BITTER),
            sampleShot("s5", daysAgo = 0, grinderSetting = "10.6", taste = null)
        )

        val points = buildTrendPoints(shots, emptyMap(), TrendMetric.GRIND)

        assertEquals(3, points.size)
        assertEquals(10.2f, points[0].value, 0.001f)
        assertEquals(10.4f, points[1].value, 0.001f)
        assertEquals(10.6f, points[2].value, 0.001f)
        assertEquals(listOf(TastePrimary.SOUR, TastePrimary.PERFECT, null), points.map { it.taste })
    }

    @Test
    fun `computeYAxisScale includes 25-30s target band for time`() {
        val scale = computeYAxisScale(TrendMetric.TIME, listOf(18f, 20f, 21f))

        assertNotNull(scale.targetBand)
        assertEquals(25f, scale.targetBand!!.start, 0.001f)
        assertEquals(30f, scale.targetBand!!.endInclusive, 0.001f)
        assertTrue(scale.min <= 18f)
        assertTrue(scale.max >= 30f)
    }

    @Test
    fun `computeYAxisScale snaps ratio bounds to exact 0_5 steps matching tick labels`() {
        val inBand = computeYAxisScale(TrendMetric.RATIO, listOf(2.0f, 2.2f, 2.4f))

        assertNotNull(inBand.targetBand)
        assertEquals(2.0f, inBand.targetBand!!.start, 0.001f)
        assertEquals(2.5f, inBand.targetBand!!.endInclusive, 0.001f)
        assertEquals(1.5f, inBand.min, 0.001f)
        assertEquals(3.0f, inBand.max, 0.001f)
        assertEquals(
            listOf("1:1.5", "1:2.0", "1:2.5", "1:3.0"),
            inBand.ticks.map { formatMetricValue(TrendMetric.RATIO, it) }
        )
    }

    @Test
    fun `computeYAxisScale uses real min and max ticks for grind and clamps lower bound at zero`() {
        val varying = computeYAxisScale(TrendMetric.GRIND, listOf(10.2f, 10.4f, 10.6f))
        assertNull(varying.targetBand)
        assertTrue(varying.min < 10.2f)
        assertTrue(varying.max > 10.6f)
        assertEquals(
            listOf("10.2", "10.4", "10.6"),
            varying.ticks.map { formatMetricValue(TrendMetric.GRIND, it) }
        )

        val lowConstant = computeYAxisScale(TrendMetric.GRIND, listOf(0.5f, 0.5f, 0.5f))
        assertEquals(0f, lowConstant.min, 0.001f)
        assertEquals(1.5f, lowConstant.max, 0.001f)
        assertEquals(
            listOf("0.5"),
            lowConstant.ticks.map { formatMetricValue(TrendMetric.GRIND, it) }
        )
    }

    @Test
    fun `formatTooltipText includes taste on non-score metrics only`() {
        val point = TrendDataPoint(LocalDate.of(2026, 3, 20), 28f, TastePrimary.PERFECT)

        assertEquals("28", formatTooltipText(TrendMetric.SCORE, point, "Perfect"))
        assertEquals("28s · Perfect", formatTooltipText(TrendMetric.TIME, point, "Perfect"))
        assertEquals("28s", formatTooltipText(TrendMetric.TIME, point.copy(taste = null), null))

        val ratioPoint = TrendDataPoint(LocalDate.of(2026, 3, 20), 2.1f, TastePrimary.SOUR)
        assertEquals("1:2.1 · Sour", formatTooltipText(TrendMetric.RATIO, ratioPoint, "Sour"))

        val grindPoint = TrendDataPoint(LocalDate.of(2026, 3, 20), 10.4f, TastePrimary.BITTER)
        assertEquals("10.4 · Bitter", formatTooltipText(TrendMetric.GRIND, grindPoint, "Bitter"))
    }
}
