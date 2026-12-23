package com.example.grafana_native

import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.renderer.evaluatePie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PieEvaluatorTest {
    @Test
    fun labelsValuesAndProportionsStayAligned() {
        val result = evaluatePie(listOf(query(listOf(50.0, 30.0, 20.0))), StatConfig())

        assertEquals(100.0, result.total, 0.0)
        assertEquals(listOf(0.5, 0.3, 0.2), result.items.map { it.proportion })
        assertEquals(listOf("50", "30", "20"), result.items.map { it.text })
        assertEquals(listOf("A-0", "A-1", "A-2"), result.items.map { it.name })
    }

    @Test
    fun zeroSumDoesNotProducePercentages() {
        val result = evaluatePie(listOf(query(listOf(0.0, null))), StatConfig())

        assertTrue(result.error?.contains("总和为 0") == true)
        assertTrue(result.items.all { it.proportion == null })
    }

    @Test
    fun negativeValuesAreNotConvertedToAbsoluteValues() {
        val result = evaluatePie(listOf(query(listOf(-1.0, 2.0))), StatConfig())

        assertTrue(result.error?.contains("负值") == true)
        assertEquals(-1.0, result.items.first().value!!, 0.0)
    }

    @Test
    fun nonFiniteValuesAreRejected() {
        val result = evaluatePie(listOf(query(listOf(Double.NaN, 1.0))), StatConfig())

        assertTrue(result.error?.contains("非有限数") == true)
    }

    @Test
    fun allNullValuesHaveNoPie() {
        val result = evaluatePie(listOf(query(listOf(null, null))), StatConfig())

        assertTrue(result.error != null)
    }

    private fun query(values: List<Double?>): QuerySummary = QuerySummary(
        refId = "A",
        frameCount = values.size,
        pointCount = values.size,
        series = values.mapIndexed { index, value ->
            NumericSeries("A", "A-$index", listOf(value))
        },
    )
}
