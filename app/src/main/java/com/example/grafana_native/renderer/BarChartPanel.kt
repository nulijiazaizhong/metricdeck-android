package com.example.grafana_native.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig

@Composable
fun BarChartPanel(results: List<QuerySummary>, config: StatConfig, stacking: String) {
    val data = buildBarChartData(results, LocalDashboardZone.current)
    if (data.categories.isEmpty() || data.series.isEmpty()) {
        Text("无可用分类或数值序列")
        return
    }
    if (stacking !in setOf("none", "normal")) {
        Text("不支持的堆叠模式：$stacking", color = MaterialTheme.colorScheme.error)
        return
    }
    val fields = data.series.map { config.forField(it.name, refId = it.refId).withRange(it.values.asSequence()) }
    val colors = data.series.mapIndexed { index, item -> seriesColor(index, fields[index], item.values.lastOrNull { it != null }) }
    val axis = fields.singleOrNull() ?: config
    val range = barValueRange(data, stacking)
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (stacking == "normal") "堆叠" else "分组", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        data.series.forEachIndexed { index, series ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).background(colors[index], CircleShape))
                Text(series.name, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(ValueFormatter.format(range.min, axis.unit, axis.decimals))
            Text(ValueFormatter.format(range.max, axis.unit, axis.decimals))
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(240.dp).testTag("barChartCanvas")) {
            val width = size.width
            val height = size.height
            fun y(value: Double): Float = if (range.min == range.max) height / 2 else {
                ((range.max - value) / (range.max - range.min)).toFloat() * height
            }
            val zeroY = y(0.0)
            for (step in 0..4) {
                val level = height * step / 4f
                drawLine(grid, Offset(0f, level), Offset(width, level), 0.6.dp.toPx())
            }
            drawLine(Color.Gray, Offset(0f, zeroY), Offset(width, zeroY))
            val groupWidth = width / data.categories.size
            if (stacking == "none") {
                val barWidth = groupWidth * 0.7f / data.series.size
                data.categories.indices.forEach { categoryIndex ->
                    data.series.forEachIndexed { seriesIndex, series ->
                        val value = series.values.getOrNull(categoryIndex)
                        if (value != null && value.isFinite()) {
                            val valueY = y(value)
                            drawRect(
                                color = colors[seriesIndex],
                                topLeft = Offset(
                                    categoryIndex * groupWidth + seriesIndex * barWidth + groupWidth * 0.15f,
                                    minOf(valueY, zeroY),
                                ),
                                size = Size(barWidth, kotlin.math.abs(valueY - zeroY)),
                            )
                        }
                    }
                }
            } else {
                data.categories.indices.forEach { categoryIndex ->
                    var positive = 0.0
                    var negative = 0.0
                    data.series.forEachIndexed { seriesIndex, series ->
                        val value = series.values.getOrNull(categoryIndex)
                        if (value != null && value.isFinite()) {
                            val start = if (value > 0) positive else negative
                            val end = start + value
                            if (value > 0) positive = end else negative = end
                            val startY = y(start)
                            val endY = y(end)
                            drawRect(
                                color = colors[seriesIndex],
                                topLeft = Offset(categoryIndex * groupWidth + groupWidth * 0.2f, minOf(startY, endY)),
                                size = Size(groupWidth * 0.6f, kotlin.math.abs(endY - startY)),
                            )
                        }
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (data.categories.size <= 6) {
                data.categories.forEach { name ->
                    Text(name, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text(data.categories.first(), style = MaterialTheme.typography.bodySmall)
                Text(data.categories.last(), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
