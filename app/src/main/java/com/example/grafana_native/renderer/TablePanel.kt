package com.example.grafana_native.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import com.example.grafana_native.domain.NumericSeries
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.BooleanCell
import com.example.grafana_native.domain.CellValue
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.TableConfig
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import java.time.Instant
import java.time.format.DateTimeFormatter

@Composable
fun TablePanel(results: List<QuerySummary>, config: TableConfig, valueConfig: StatConfig) {
    val result = evaluateTables(results, config)
    result.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        return
    }
    if (result.tables.isEmpty()) {
        Text("无数据帧")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        result.tables.forEach { table ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (result.tables.size > 1) Text(table.name, style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .testTag("tableHorizontalScroll"),
                ) {
                    Column {
                        Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                            table.fields.forEach { field ->
                                Text(
                                    field.name,
                                    modifier = Modifier.width(140.dp).padding(8.dp),
                                    textAlign = if (field.type == "number") TextAlign.End else TextAlign.Start,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        val configs = table.fields.map { field ->
                            valueConfig.forField(field.name, refId = table.refId, type = field.type)
                                .withRange(field.values.asSequence().map { (it as? NumberCell)?.value })
                        }
                        val rowCount = table.fields.maxOfOrNull { it.values.size } ?: 0
                        repeat(rowCount) { rowIndex ->
                            val fill = if (rowIndex % 2 == 0) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background
                            Row(Modifier.background(fill)) {
                                table.fields.forEachIndexed { index, field ->
                                    val cell = field.values.getOrNull(rowIndex)
                                    val style = configs[index]
                                    Column(Modifier.width(140.dp).padding(8.dp),
                                        horizontalAlignment = if (field.type == "number") Alignment.End else Alignment.Start) {
                                        Text(
                                            formatCell(cell, style), style = MaterialTheme.typography.bodyMedium,
                                            color = if (cell is NumberCell && (style.fixedColor != null || style.thresholds.isNotEmpty())) {
                                                panelColor(thresholdColor(style, cell.value))
                                            } else androidx.compose.material3.LocalContentColor.current,
                                        )
                                        if (cell is NumberCell && cell.trend != null) TrendLine(cell.trend)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun formatCell(cell: CellValue?, config: StatConfig): String = when (cell) {
    null -> "—"
    is NumberCell -> ValueFormatter.format(cell.value, config.unit, config.decimals)
    is TimeCell -> DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
        .withZone(LocalDashboardZone.current)
        .format(Instant.ofEpochMilli(cell.value))
    is TextCell -> cell.value
    is BooleanCell -> cell.value.toString()
}

@Composable
private fun TrendLine(series: NumericSeries) {
    val values = series.values.filterNotNull().filter { it.isFinite() }
    val low = values.minOrNull() ?: return
    val range = values.max() - low
    val start = series.timestamps.firstOrNull() ?: return
    val duration = (series.timestamps.last() - start).coerceAtLeast(1)
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(126.dp, 30.dp)) {
        fun point(i: Int) = Offset(
            2f + (size.width - 4f) * (series.timestamps[i] - start).toFloat() / duration,
            if (range == 0.0) size.height / 2 else 2f + (size.height - 4f) * (1 - (series.values[i]!! - low) / range).toFloat(),
        )
        for (segment in splitTimeSeries(series)) {
            if (segment.size == 1) drawCircle(color, 2f, point(segment.first()))
            segment.zipWithNext { a, b -> drawLine(color, point(a), point(b), 2f) }
        }
    }
}
