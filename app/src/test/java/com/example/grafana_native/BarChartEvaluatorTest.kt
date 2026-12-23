package com.example.grafana_native

import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.renderer.barValueRange
import com.example.grafana_native.renderer.buildBarChartData
import com.example.grafana_native.renderer.stackedTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarChartEvaluatorTest {
    @Test
    fun dashboardZoneOverridesDeviceAndTracksDaylightSaving() {
        val device = java.time.ZoneId.of("Asia/Shanghai")
        fun zone(name: String) = com.example.grafana_native.renderer.dashboardZone(name, device)
        assertEquals(device, zone("browser"))
        assertEquals(device, zone("Invalid/Zone"))
        val times = listOf("2026-03-08T06:59:59Z", "2026-03-08T07:00:00Z").map { java.time.Instant.parse(it).toEpochMilli() }
        val data = listOf(QuerySummary("A", 1, 2, series = listOf(NumericSeries("A", "x", listOf(1.0, 2.0), times))))
        assertEquals(listOf("06:59:59", "07:00:00"), buildBarChartData(data, zone("utc")).categories)
        assertEquals(listOf("01:59:59", "03:00:00"), buildBarChartData(data, zone("America/New_York")).categories)
    }

    @Test
    fun categoricalFieldsKeepPositiveNegativeZeroAndNull() {
        val data = buildBarChartData(listOf(categoricalQuery()))

        assertEquals(listOf("a", "b", "c"), data.categories)
        assertEquals(listOf("positive", "negative"), data.series.map { it.name })
        assertEquals(0.0, data.series[0].values[1]!!, 0.0)
        assertNull(data.series[0].values[2])
        assertEquals(-1.0, barValueRange(data, "none").min, 0.0)
        assertEquals(3.0, barValueRange(data, "none").max, 0.0)
    }

    @Test
    fun stackingAccumulatesPositiveAndNegativeSeparately() {
        val data = buildBarChartData(listOf(categoricalQuery()))

        assertEquals(2.0 to -1.0, stackedTotals(data, 0))
        assertEquals(3.0 to 0.0, stackedTotals(data, 2))
        assertEquals(-1.0, barValueRange(data, "normal").min, 0.0)
        assertEquals(3.0, barValueRange(data, "normal").max, 0.0)
    }

    @Test
    fun timeSeriesAreAlignedByTimestamp() {
        val first = NumericSeries("A", "first", listOf(1.0, 2.0), listOf(1_000, 2_000))
        val second = NumericSeries("A", "second", listOf(5.0), listOf(2_000))

        val data = buildBarChartData(listOf(timeQuery(first), timeQuery(second)))

        assertEquals(2, data.categories.size)
        assertNull(data.series[1].values[0])
        assertEquals(5.0, data.series[1].values[1]!!, 0.0)
    }

    private fun categoricalQuery(): QuerySummary {
        val frame = DataFrame(
            "A", "categorical",
            listOf(
                DataField("label", "string", listOf(TextCell("a"), TextCell("b"), TextCell("c"))),
                DataField("positive", "number", listOf(NumberCell(2.0), NumberCell(0.0), null)),
                DataField("negative", "number", listOf(NumberCell(-1.0), NumberCell(1.0), NumberCell(3.0))),
            ),
        )
        return QuerySummary("A", 1, 3, frames = listOf(frame))
    }

    private fun timeQuery(series: NumericSeries) = QuerySummary("A", 1, series.values.size, series = listOf(series))
}
