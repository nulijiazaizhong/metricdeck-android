package com.example.grafana_native

import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.renderer.readoutsAt
import com.example.grafana_native.renderer.splitTimeSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeSeriesGeometryTest {
    @Test
    fun nullAndNonFiniteValuesCreateGapsWithoutLosingZero() {
        val series = NumericSeries(
            refId = "A",
            name = "synthetic",
            values = listOf(1.0, null, 0.0, Double.NaN, 3.0),
            timestamps = listOf(1_000, 2_000, 3_000, 4_000, 5_000),
        )

        assertEquals(listOf(listOf(0), listOf(2), listOf(4)), splitTimeSeries(series))
    }

    @Test
    fun readoutUsesSameTimestampAndKeepsMissingValue() {
        val first = NumericSeries("A", "first", listOf(1.0, 0.0), listOf(1_000, 2_000))
        val second = NumericSeries("A", "second", listOf(5.0), listOf(1_000))

        val readouts = readoutsAt(listOf(first, second), 2_000)

        assertEquals(0.0, readouts[0].value!!, 0.0)
        assertNull(readouts[1].value)
    }

    @Test
    fun mismatchedTimeAndValueLengthsAreNotRendered() {
        val series = NumericSeries("A", "invalid", listOf(1.0), emptyList())

        assertTrue(splitTimeSeries(series).isEmpty())
    }
}
