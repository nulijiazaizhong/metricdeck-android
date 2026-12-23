package com.example.grafana_native

import com.example.grafana_native.domain.*
import com.example.grafana_native.renderer.geoPoints
import com.example.grafana_native.renderer.GeoPoint
import com.example.grafana_native.renderer.mapViewport
import com.example.grafana_native.renderer.mercatorY
import com.example.grafana_native.renderer.timeline
import org.junit.Assert.assertEquals
import org.junit.Test

class MonitoringPanelTest {
    private val panel = PanelSummary("1", "Test", "state-timeline", emptyList())

    @Test
    fun legendUsesOnlyRequestedLabelsAndPreservesRawMetadata() {
        val source = NumericSeries("A", "Value", emptyList(), labels = mapOf("job" to "api", "node" to "west", "zone" to "test"))
        assertEquals("west", source.displayName())
        assertEquals("CPU", source.withLegend("CPU").displayName())
        assertEquals("west / api", source.withLegend("{{ node }} / {{job}}").displayName())
        assertEquals(source.labels, source.withLegend("CPU").labels)
    }

    @Test
    fun timelineMergesAdjacentSamplesPreservesNullAndClipsToWindow() {
        val series = NumericSeries("A", "up", listOf(1.0, 1.0, null, 0.0, 1.0), listOf(0, 10, 20, 30, 40))
        val result = QuerySummary("A", 1, 5, series = listOf(series), fromMillis = 5, toMillis = 45)
        val data = timeline(listOf(result), panel)
        val spans = data.rows.single().spans
        assertEquals(listOf(5L, 20L, 30L, 40L), spans.map { it.start })
        assertEquals(listOf(20L, 30L, 40L, 45L), spans.map { it.end })
        assertEquals(listOf(1.0, null, 0.0, 1.0), spans.map { it.value })
        assertEquals(5, timeline(listOf(result), panel.copy(mergeStates = false)).rows.single().spans.size)
    }

    @Test
    fun mercatorUsesTileLatitudeAndRespectsConfiguredCenter() {
        assertEquals(0.5, mercatorY(0.0), 0.000001)
        assertEquals(0.25, mercatorY(66.513260443), 0.000001)
        assertEquals(0.75, mercatorY(-66.513260443), 0.000001)
        assertEquals(0.0, mercatorY(90.0), 0.000001)
        val points = listOf(GeoPoint(20.0, 130.0, "a"), GeoPoint(30.0, -120.0, "b"))
        val view = mapViewport(points, GeoView("zero", 25.0, 120.0, 1.0), 400.0, 220.0)
        assertEquals(200.0, view.x(120.0), 0.001)
        assertEquals(110.0, view.y(25.0), 0.001)
        assertEquals(512.0, view.world, 0.001)
        assertEquals(200.0 + 120.0 * 512 / 360, view.x(-120.0), 0.001)
    }

    @Test
    fun lowZoomLeavesSpaceForMarkersAtBothEdges() {
        val points = listOf(GeoPoint(25.0, -121.0, "a"), GeoPoint(25.0, 122.0, "b"))
        val view = mapViewport(points, GeoView("zero", 25.0, 0.0, 1.0), 355.0, 215.0)
        points.forEach { org.junit.Assert.assertTrue(view.x(it.lon) in 15.99..339.01) }
    }

    @Test
    fun fitKeepsDatelineNeighboursTogetherAndInsideCanvas() {
        val points = listOf(GeoPoint(64.0, 179.0, "a"), GeoPoint(71.0, -179.0, "b"))
        val view = mapViewport(points, GeoView(), 360.0, 220.0)
        for (point in points) {
            org.junit.Assert.assertTrue(view.x(point.lon) in 0.0..360.0 && view.y(point.lat) in 0.0..220.0)
        }
        org.junit.Assert.assertTrue(view.x(-179.0) > view.x(179.0))
    }

    @Test
    fun coordinatesKeepValidZeroAndRejectMissingOutOfBoundsAndNonFinite() {
        val frame = DataFrame("A", "table", listOf(
            DataField("y", "string", listOf("0", "-31.5", "95", "NaN", "3").map(::TextCell)),
            DataField("x", "number", listOf(NumberCell(0.0), NumberCell(-155.0), NumberCell(5.0), NumberCell(1.0), null)),
        ))
        val config = TableConfig(listOf(OrganizeConfig(rename = mapOf("y" to "latitude", "x" to "longitude")), ConvertNumbers(setOf("latitude"))))
        val data = geoPoints(listOf(QuerySummary("A", 1, 5, frames = listOf(frame))), panel.copy(tableConfig = config))
        assertEquals(listOf(0.0, -31.5), data.points.map { it.lat })
        assertEquals(3, data.invalid)
    }
}
