package com.example.grafana_native

import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.StatMapping
import com.example.grafana_native.domain.StatThreshold
import com.example.grafana_native.renderer.ValueFormatter
import com.example.grafana_native.renderer.evaluateStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatEvaluatorTest {
    @Test
    fun lastNotNullReturnsZeroAndLastKeepsNull() {
        val values = listOf(12.0, 0.0, null)

        val lastNotNull = evaluate(values, StatConfig()).single()
        val last = evaluate(values, StatConfig(calcs = listOf("last"))).single()

        assertEquals(0.0, lastNotNull.rawValue!!, 0.0)
        assertEquals("0", lastNotNull.text)
        assertEquals("无值", last.text)
    }

    @Test
    fun allNullAndNonFiniteAreDistinct() {
        val empty = evaluate(listOf(null, null), StatConfig()).single()
        val nonFinite = evaluate(listOf(Double.NaN), StatConfig()).single()

        assertEquals("无值", empty.text)
        assertEquals("非有限数", nonFinite.text)
    }

    @Test
    fun valueMappingOverridesTextAndThresholdColor() {
        val config = StatConfig(
            mappings = listOf(StatMapping("value", value = 0.0, text = "离线", color = "red")),
            thresholds = listOf(StatThreshold(null, "green")),
        )

        val result = evaluate(listOf(0.0), config).single()

        assertEquals("离线", result.text)
        assertEquals("red", result.color)
    }

    @Test
    fun thresholdsUseRawValueBeforePercentFormatting() {
        val config = StatConfig(
            unit = "percentunit",
            decimals = 0,
            thresholds = listOf(
                StatThreshold(null, "green"),
                StatThreshold(0.5, "orange"),
                StatThreshold(0.8, "red"),
            ),
        )

        val result = evaluate(listOf(0.8), config).single()

        assertEquals("80%", result.text)
        assertEquals("red", result.color)
    }

    @Test
    fun percentageThresholdsUseRawBoundsAndIncludeExactBoundary() {
        val config = StatConfig(min = -100.0, max = 100.0, percentage = true, decimals = 0,
            thresholds = listOf(StatThreshold(null, "green"), StatThreshold(75.0, "red")))
        val below = evaluate(listOf(49.99), config).single()
        assertEquals("50", below.text)
        assertEquals("green", below.color)
        assertEquals("red", evaluate(listOf(50.0), config).single().color)
        assertEquals(50.0, com.example.grafana_native.renderer.gaugeSegments(config).last().from, 0.0)
        val inferred = config.copy(min = null, max = null)
        assertEquals("green", evaluate(listOf(100.0, null, 200.0, 170.0), inferred).single().color)
    }

    @Test
    fun unsupportedCalculationIsAnError() {
        val result = evaluate(listOf(1.0), StatConfig(calcs = listOf("unknown"))).single()

        assertTrue(result.error?.contains("unknown") == true)
    }

    @Test
    fun commonUnitsUseCorrectScaleAndSuffix() {
        assertEquals("1 KiB", ValueFormatter.format(1024.0, "bytes", 0))
        assertEquals("50%", ValueFormatter.format(0.5, "percentunit", 0))
        assertEquals("1 KiB/s", ValueFormatter.format(1024.0, "Bps", 0))
        assertEquals("2 Kpps", ValueFormatter.format(2000.0, "pps", 0))
        assertEquals("$12.5", ValueFormatter.format(12.5, "currencyUSD", 1))
    }

    private fun evaluate(values: List<Double?>, config: StatConfig) = evaluateStat(
        listOf(
            QuerySummary(
                refId = "A",
                frameCount = 1,
                pointCount = values.size,
                series = listOf(NumericSeries("A", "synthetic", values)),
            ),
        ),
        config,
    )
}
