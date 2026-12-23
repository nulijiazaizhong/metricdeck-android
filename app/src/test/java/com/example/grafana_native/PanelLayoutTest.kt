package com.example.grafana_native

import com.example.grafana_native.domain.GridPosition
import com.example.grafana_native.domain.PanelSummary
import com.example.grafana_native.ui.PanelStatus
import com.example.grafana_native.ui.PanelUiState
import com.example.grafana_native.ui.groupPanelRows
import com.example.grafana_native.ui.visiblePanels
import org.junit.Assert.assertEquals
import org.junit.Test

class PanelLayoutTest {
    @Test
    fun collapsedRowHidesOnlyItsChildren() {
        val panels = listOf(panel("row-1", "row", 0), panel("a", "stat", 1), panel("row-2", "row", 2), panel("b", "stat", 3))

        assertEquals(listOf("row-1", "row-2", "b"), visiblePanels(panels, setOf("row-1")).map { it.panel.id })
    }

    @Test
    fun nestedRowDoesNotHideFollowingTopLevelPanel() {
        val header = panel("r", "row", 0)
        val nested = header.copy(panel = header.panel.copy(nestedPanelCount = 1))
        val panels = listOf(nested, panel("child", "stat", 1), panel("outside", "stat", 2))
        assertEquals(listOf("r", "outside"), visiblePanels(panels, setOf("r")).map { it.panel.id })
    }

    @Test
    fun wideLayoutGroupsByYAndSortsByX() {
        val panels = listOf(
            panel("right", "stat", 0, x = 12, width = 12),
            panel("left", "stat", 0, x = 0, width = 12),
            panel("next", "stat", 1),
        )

        val rows = groupPanelRows(panels, multiColumn = true)

        assertEquals(listOf("left", "right"), rows[0].map { it.panel.id })
        assertEquals(listOf("next"), rows[1].map { it.panel.id })
    }

    @Test
    fun defaultPositionsAndRowHeadersStaySeparateOnWideScreens() {
        val panels = listOf(panel("a", "stat", 0), panel("b", "stat", 0), panel("r", "row", 0), panel("c", "stat", 0))
        assertEquals(4, groupPanelRows(panels, true).size)
    }

    @Test
    fun visiblePanelsPrecedeOffscreenAndCollapsedOnes() {
        val panels = listOf(panel("r", "row", 0), panel("hidden", "stat", 1), panel("r2", "row", 2),
            panel("other", "stat", 3), panel("current", "stat", 4))
        val ordered = com.example.grafana_native.ui.queryOrder(panels, setOf("r"), setOf("current"))
        assertEquals(listOf("current", "other", "hidden"), ordered.filter { it.panel.type != "row" }.map { it.panel.id })
    }

    @Test
    fun compactMetricsRespectRowsAndKeepChartsFullWidth() {
        val target = com.example.grafana_native.domain.QueryTarget("A", "up", "test", "prometheus", true, false)
        val items = listOf(panel("a", "stat", 0, width = 12), panel("b", "stat", 0, 12, 12),
            panel("c", "stat", 2, width = 12), panel("d", "timeseries", 2, 12, 12))
            .map { it.copy(panel = it.panel.copy(targets = listOf(target))) }
        val rows = com.example.grafana_native.ui.compactRows(items)
        assertEquals(listOf(2, 1, 1), rows.map { it.size })
        assertEquals(items, rows.flatten())
    }

    private fun panel(id: String, type: String, y: Int, x: Int = 0, width: Int = 24) = PanelUiState(
        panel = PanelSummary(id, id, type, emptyList(), gridPosition = GridPosition(x, y, width, 8)),
        status = PanelStatus.SKIPPED,
        detail = "",
    )
}
