package com.example.grafana_native.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import com.example.grafana_native.BuildConfig
import com.example.grafana_native.domain.PanelSummary

internal fun LazyListScope.panelGrid(state: DashboardUiState, width: androidx.compose.ui.unit.Dp, viewModel: DashboardViewModel) {
    val visible = visiblePanels(state.panels, state.collapsedRows)
    val rows = if (width >= 360.dp && width < 600.dp) compactRows(visible) else groupPanelRows(visible, width >= 600.dp).flatMap { row ->
        val minWidth = if (row.all { it.panel.type == "stat" }) 180.dp else 276.dp
        val limit = ((width - 12.dp) / (minWidth + 12.dp)).toInt().coerceAtLeast(1)
        row.chunked(limit)
    }
    val zone = com.example.grafana_native.renderer.dashboardZone(state.detail?.timezone.orEmpty())
    items(rows, key = { row -> row.joinToString(",", prefix = "panel:") { it.panel.id } }) { row ->
        val group = row.size > 1 && row.all { it.panel.type == "stat" }
        val background = if (group) Modifier.background(androidx.compose.material3.MaterialTheme.colorScheme.surface,
            androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) else Modifier
        Row(horizontalArrangement = Arrangement.spacedBy(if (group) 0.dp else 12.dp), modifier = Modifier.fillMaxWidth().then(background).animateItem(
            fadeInSpec = androidx.compose.animation.core.tween(180), placementSpec = androidx.compose.animation.core.tween(240),
            fadeOutSpec = androidx.compose.animation.core.tween(100))) {
            row.forEachIndexed { index, item ->
                if (group && index > 0) androidx.compose.material3.VerticalDivider(
                    Modifier.padding(top = 16.dp).height(64.dp), color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant)
                val id = item.panel.id
                val size = Modifier.weight(if (width < 600.dp) 1f else item.panel.gridPosition.width.toFloat())
                Box(if (BuildConfig.DEBUG && item.status == PanelStatus.SUCCESS) size.onGloballyPositioned {
                    if (!it.boundsInWindow().isEmpty) viewModel.recordFirstVisible(state.selectedUid)
                } else size) {
                    androidx.compose.runtime.CompositionLocalProvider(com.example.grafana_native.renderer.LocalDashboardZone provides zone) {
                        PanelCard(item, onRetry = { viewModel.retryPanel(id) }, onRowClick = { viewModel.toggleRow(id) },
                            collapsed = id in state.collapsedRows)
                    }
                }
            }
        }
    }
}

internal fun compactRows(panels: List<PanelUiState>): List<List<PanelUiState>> {
    val rows = mutableListOf<List<PanelUiState>>()
    fun compact(item: PanelUiState) = item.panel.type == "stat" && item.panel.gridPosition.width <= 12 &&
        item.panel.targets.count { !it.hidden } == 1 && item.panel.tableConfig.operations.isEmpty() && item.panel.title.length <= 24
    for (item in groupPanelRows(panels, false).flatten()) {
        val previous = rows.lastOrNull()?.singleOrNull()
        if (previous != null && compact(previous) && compact(item) && previous.panel.gridPosition.y == item.panel.gridPosition.y) {
            rows[rows.lastIndex] = listOf(previous, item)
        } else rows.add(listOf(item))
    }
    return rows
}

internal fun DashboardUiState.expandRepeats(): List<PanelSummary> =
    detail?.panels.orEmpty().flatMap { panel ->
        val name = panel.repeatVariable
        if (name == null || panel.type != "stat" || name in variablesLoading || name in variableErrors) return@flatMap listOf(panel)
        val selection = variableSelections[name] ?: return@flatMap listOf(panel)
        variableOptions[name].orEmpty().mapIndexedNotNull { index, option ->
            if (selection.allSelected || option.value in selection.values) {
                panel.copy(id = "${panel.id}:$index", repeatedOption = option)
            } else null
        }.ifEmpty { listOf(panel) }
    }

internal fun queryOrder(panels: List<PanelUiState>, collapsed: Set<String>, viewport: Set<String>): List<PanelUiState> {
    val expanded = visiblePanels(panels, collapsed).map { it.panel.id }.toSet()
    return panels.sortedBy { item ->
        when (item.panel.id) {
            !in expanded -> 2
            in viewport -> 0
            else -> 1
        }
    }
}

internal fun visiblePanels(panels: List<PanelUiState>, collapsedRows: Set<String>): List<PanelUiState> {
    var hiddenThrough = -1
    var hideFlatRow = false
    return panels.filterIndexed { index, item ->
        val panel = item.panel
        when {
            index <= hiddenThrough -> false
            panel.type != "row" -> !hideFlatRow
            else -> {
                val collapsed = panel.id in collapsedRows
                hideFlatRow = collapsed && panel.nestedPanelCount == 0
                if (collapsed) hiddenThrough = index + panel.nestedPanelCount
                true
            }
        }
    }
}

internal fun groupPanelRows(panels: List<PanelUiState>, multiColumn: Boolean): List<List<PanelUiState>> {
    val rows = mutableListOf<MutableList<PanelUiState>>()
    val section = mutableListOf<PanelUiState>()
    fun flush() {
        for (item in section.sortedWith(compareBy({ it.panel.gridPosition.y }, { it.panel.gridPosition.x }))) {
            val last = rows.lastOrNull()?.lastOrNull()?.panel
            val pos = item.panel.gridPosition
            if (multiColumn && last != null && last.type != "row" && last.gridPosition.y == pos.y &&
                last.gridPosition.x + last.gridPosition.width <= pos.x && pos.x + pos.width <= 24
            ) rows.last().add(item) else rows.add(mutableListOf(item))
        }
        section.clear()
    }
    for (item in panels) {
        if (item.panel.type == "row") {
            flush()
            rows.add(mutableListOf(item))
        } else section.add(item)
    }
    flush()
    return rows
}
