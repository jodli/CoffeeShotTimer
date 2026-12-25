package com.jodli.coffeeshottimer.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DecimalUtilsTest {

    @Test
    fun `parseDouble accepts dot and comma decimal separators`() {
        assertEquals(18.2, DecimalUtils.parseDouble("18.2")!!, 0.0)
        assertEquals(18.2, DecimalUtils.parseDouble("18,2")!!, 0.0)
        assertEquals(0.5, DecimalUtils.parseDouble(".5")!!, 0.0)
        assertEquals(0.5, DecimalUtils.parseDouble(",5")!!, 0.0)
        assertEquals(18.0, DecimalUtils.parseDouble(" 18 ")!!, 0.0)
        assertEquals(18.0, DecimalUtils.parseDouble("18.")!!, 0.0)
        assertEquals(18.0, DecimalUtils.parseDouble("18,")!!, 0.0)
        assertEquals(-2.5, DecimalUtils.parseDouble("-2,5")!!, 0.0)
    }

    @Test
    fun `parseDouble rejects blank, malformed, and non-finite inputs`() {
        assertNull(DecimalUtils.parseDouble(""))
        assertNull(DecimalUtils.parseDouble("   "))
        assertNull(DecimalUtils.parseDouble("abc"))
        assertNull(DecimalUtils.parseDouble("18.2.3"))
        assertNull(DecimalUtils.parseDouble("18,2,3"))
        assertNull(DecimalUtils.parseDouble("18.2,3"))
        assertNull(DecimalUtils.parseDouble("NaN"))
        assertNull(DecimalUtils.parseDouble("Infinity"))
        assertNull(DecimalUtils.parseDouble("1e5"))
        assertNull(DecimalUtils.parseDouble("18f"))
    }

    @Test
    fun `parseFloat accepts comma decimals`() {
        assertEquals(18.5f, DecimalUtils.parseFloat("18,5")!!, 0.0f)
        assertNull(DecimalUtils.parseFloat("bad"))
    }

    @Test
    fun `stepBy avoids floating point drift on 0_1 increments`() {
        var weight = 18.0
        repeat(10) {
            weight = DecimalUtils.stepBy(weight, 0.1, min = 5.0, max = 30.0)
        }
        assertEquals(19.0, weight, 0.0)

        assertEquals(37.5, DecimalUtils.stepBy(36.5, 1.0, min = 10.0, max = 55.0), 0.0)
        assertEquals(35.5, DecimalUtils.stepBy(36.5, -1.0, min = 10.0, max = 55.0), 0.0)
        assertEquals(55.0, DecimalUtils.stepBy(54.8, 1.0, min = 10.0, max = 55.0), 0.0)
        assertEquals(10.0, DecimalUtils.stepBy(10.2, -1.0, min = 10.0, max = 55.0), 0.0)
    }

    @Test
    fun `snapToStep prevents uneven 0_2 grind step jumps`() {
        // Reproduces issue #59: float noise around 10.4 (e.g. 10.3999996f) must snap to 10.4, not 10.3
        assertEquals(10.6, DecimalUtils.snapToStep(10.6, min = 0.0, max = 20.0, stepSize = 0.2), 0.0)
        assertEquals(10.4, DecimalUtils.snapToStep(10.399999618530273, min = 0.0, max = 20.0, stepSize = 0.2), 0.0)
        assertEquals(10.2, DecimalUtils.snapToStep(10.199999809265137, min = 0.0, max = 20.0, stepSize = 0.2), 0.0)

        // Walk the full 0..20 range in 0.2 steps using Float slider arithmetic
        val intervals = DecimalUtils.countStepIntervals(0.0, 20.0, 0.2)
        assertEquals(100, intervals)
        assertEquals(99, DecimalUtils.sliderSteps(0.0, 20.0, 0.2))
        for (i in 0..intervals) {
            val floatSliderValue = (0f + i * 0.2f).toDouble()
            val expected = i * 2 / 10.0
            assertEquals(expected, DecimalUtils.snapToStep(floatSliderValue, 0.0, 20.0, 0.2), 0.0)
        }
    }

    @Test
    fun `adjustGrindSetting computes exact steps without drift`() {
        val (finer, finerSteps) = DecimalUtils.adjustGrindSetting(
            current = 10.6,
            steps = -1,
            stepSize = 0.2,
            min = 0.0,
            max = 20.0
        )
        assertEquals(10.4, finer, 0.0)
        assertEquals(1, finerSteps)

        val (clamped, clampedSteps) = DecimalUtils.adjustGrindSetting(
            current = 1.2,
            steps = -3,
            stepSize = 0.2,
            min = 1.0,
            max = 10.0
        )
        assertEquals(1.0, clamped, 0.0)
        assertEquals(1, clampedSteps)
    }

    @Test
    fun `isMultipleOfTenth handles exact decimal multiples`() {
        assertTrue(DecimalUtils.isMultipleOfTenth(0.1))
        assertTrue(DecimalUtils.isMultipleOfTenth(0.2))
        assertTrue(DecimalUtils.isMultipleOfTenth(0.3))
        assertTrue(DecimalUtils.isMultipleOfTenth(0.5))
        assertFalse(DecimalUtils.isMultipleOfTenth(0.25))
        assertFalse(DecimalUtils.isMultipleOfTenth(0.15))
    }

    @Test
    fun `formatWeight omits trailing zero and respects locale`() {
        assertEquals("18", DecimalUtils.formatWeight(18.0, Locale.US))
        assertEquals("18", DecimalUtils.formatWeight(18.0, Locale.GERMAN))
        assertEquals("18", DecimalUtils.formatWeight(18.0, Locale.ITALIAN))

        assertEquals("18.2", DecimalUtils.formatWeight(18.2, Locale.US))
        assertEquals("18,2", DecimalUtils.formatWeight(18.2, Locale.GERMAN))
        assertEquals("18,2", DecimalUtils.formatWeight(18.2, Locale.ITALIAN))

        assertEquals("36.5", DecimalUtils.formatWeightCanonical(36.5))
        assertEquals("36", DecimalUtils.formatWeightCanonical(36.0))
    }

    @Test
    fun `slider ticks cover every value without skipping for 0_1 and 0_2 steps`() {
        val cases = listOf(
            Triple(1.0, 10.0, 0.2),
            Triple(1.0, 10.0, 0.1),
            Triple(0.0, 20.0, 0.2)
        )
        for ((min, max, step) in cases) {
            val steps = DecimalUtils.sliderSteps(min, max, step)
            val tickCount = steps + 2 // endpoints + intermediate steps
            val expectedCount = DecimalUtils.countStepIntervals(min, max, step) + 1
            assertEquals(expectedCount, tickCount)

            val reached = (0 until tickCount).map { i ->
                val fraction = i.toFloat() / (tickCount - 1).toFloat()
                val sliderFloatValue = min.toFloat() + fraction * (max.toFloat() - min.toFloat())
                val snapped = DecimalUtils.snapToStep(sliderFloatValue.toDouble(), min, max, step)
                DecimalUtils.formatGrindValue(snapped, step)
            }
            assertEquals(expectedCount, reached.distinct().size)
        }
    }

    @Test
    fun `formatGrindValue preserves step precision including fractional steps above 1`() {
        assertEquals("10", DecimalUtils.formatGrindValue(10.0, 1.0))
        assertEquals("10", DecimalUtils.formatGrindValue(9.99999, 1.0))
        assertEquals("4", DecimalUtils.formatGrindValue(4.0, 2.0))
        assertEquals("10.4", DecimalUtils.formatGrindValue(10.4, 0.2))
        assertEquals("10.0", DecimalUtils.formatGrindValue(10.0, 0.5))
        assertEquals("1.5", DecimalUtils.formatGrindValue(1.5, 1.5))
        assertEquals("3.0", DecimalUtils.formatGrindValue(3.0, 1.5))
        assertEquals("1.25", DecimalUtils.formatGrindValue(1.25, 1.25))
    }
}
