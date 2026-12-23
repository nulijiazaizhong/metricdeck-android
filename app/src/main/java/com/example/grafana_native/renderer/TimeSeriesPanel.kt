package com.example.grafana_native.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.displayName
import java.time.Instant
import java.time.format.DateTimeFormatter

@Composable
fun TimeSeriesPanel(results: List<QuerySummary>, config: StatConfig) {
    val series = results.flatMap { it.series }
    if (series.isEmpty()) {
        Text("无数值序列")
        return
    }
    if (series.any { it.timestamps.size != it.values.size }) {
        Text("时间字段缺失或与数值长度不一致", color = MaterialTheme.colorScheme.error)
        return
    }
    val finitePoints = series.flatMap { item ->
        item.values.indices.filter { item.values[it]?.isFinite() == true }.map { item.timestamps[it] to item.values[it]!! }
    }
    if (finitePoints.isEmpty()) {
        Text("无有限数值")
        return
    }
    val fields = series.map { config.forField(it.name, it.displayName(), it.refId).withRange(it.values.asSequence()) }
    val colors = series.mapIndexed { index, item -> seriesColor(index, fields[index], item.values.lastOrNull { it != null }) }
    val minTime = finitePoints.minOf { it.first }
    val maxTime = finitePoints.maxOf { it.first }
    val minValue = finitePoints.minOf { it.second }
    val maxValue = finitePoints.maxOf { it.second }
    var selectedTime by remember(series) { mutableStateOf<Long?>(null) }
    val zone = LocalDashboardZone.current
    val timeFormatter = remember(zone) { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone) }

    val grid = MaterialTheme.colorScheme.outlineVariant
    val paths = remember(series) { series.map(::splitTimeSeries) }
    var shown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val reveal = remember { androidx.compose.animation.core.Animatable(if (shown) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!shown) {
            shown = true
            reveal.animateTo(1f, androidx.compose.animation.core.tween(360, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val axis = fields.singleOrNull() ?: config
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("最小 ${ValueFormatter.format(minValue, axis.unit, axis.decimals)}", color = muted, style = MaterialTheme.typography.bodySmall)
            Text("最大 ${ValueFormatter.format(maxValue, axis.unit, axis.decimals)}", color = muted, style = MaterialTheme.typography.bodySmall)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .testTag("timeSeriesCanvas")
                .pointerInput(series, minTime, maxTime) {
                    detectTapGestures { offset ->
                        if (size.width <= 16) return@detectTapGestures
                        val ratio = ((offset.x - 8f) / (size.width - 16f)).coerceIn(0f, 1f)
                        val target = minTime + ((maxTime - minTime) * ratio).toLong()
                        selectedTime = series.asSequence()
                            .flatMap { item -> item.timestamps.asSequence() }
                            .distinct()
                            .minByOrNull { kotlin.math.abs(it - target) }
                    }
                },
        ) {
            val width = size.width - 16f
            val height = size.height - 16f
            fun x(time: Long): Float = if (minTime == maxTime) 8f + width / 2 else {
                8f + ((time - minTime).toFloat() / (maxTime - minTime).toFloat()) * width
            }
            fun y(value: Double): Float = if (minValue == maxValue) 8f + height / 2 else {
                8f + ((maxValue - value).toFloat() / (maxValue - minValue).toFloat()) * height
            }
            for (step in 0..4) {
                val level = 8f + height * step / 4f
                drawLine(grid, Offset(8f, level), Offset(8f + width, level), 0.6.dp.toPx())
            }
            clipRect(right = size.width * reveal.value) {
                series.forEachIndexed { seriesIndex, item ->
                    val color = colors[seriesIndex]
                    paths[seriesIndex].forEach { segment ->
                        val first = segment.first()
                        val last = segment.last()
                        if (first == last) {
                            drawCircle(color, 2.dp.toPx(), Offset(x(item.timestamps[first]), y(item.values[first]!!)))
                        } else {
                            val line = Path().apply {
                                moveTo(x(item.timestamps[first]), y(item.values[first]!!))
                                for (i in 1 until segment.size) {
                                    val index = segment[i]
                                    lineTo(x(item.timestamps[index]), y(item.values[index]!!))
                                }
                            }
                            drawPath(line, color, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
                            if (series.size == 1) {
                                line.lineTo(x(item.timestamps[last]), height + 8f)
                                line.lineTo(x(item.timestamps[first]), height + 8f)
                                line.close()
                                drawPath(line, Brush.verticalGradient(listOf(color.copy(alpha = .18f), color.copy(alpha = .01f))))
                            }
                        }
                    }
                }
            }
            selectedTime?.let { timestamp ->
                val selectedX = x(timestamp)
                drawLine(muted, Offset(selectedX, 8f), Offset(selectedX, 8f + height), strokeWidth = 1.dp.toPx())
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeFormatter.format(Instant.ofEpochMilli(minTime)), color = muted, style = MaterialTheme.typography.bodySmall)
            Text(timeFormatter.format(Instant.ofEpochMilli(maxTime)), color = muted, style = MaterialTheme.typography.bodySmall)
        }
        series.take(if (expanded) series.size else 4).forEachIndexed { index, item ->
            val field = fields[index]
            val latest = item.values.lastOrNull()?.takeIf { it.isFinite() }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(colors[index], CircleShape))
                Text(item.displayName(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(latest?.let { ValueFormatter.format(it, field.unit, field.decimals) } ?: "—", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (series.size > 4 || series.any { it.displayName().length > 32 }) {
            androidx.compose.material3.TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起图例" else "完整图例（${series.size}）")
            }
        }
        selectedTime?.let { timestamp ->
            Text("读数 ${timeFormatter.format(Instant.ofEpochMilli(timestamp))}")
            readoutsAt(series, timestamp).forEachIndexed { index, readout ->
                val config = fields[index]
                val value = readout.value
                Text(
                    "${readout.name}：" + when {
                        value == null -> "空值"
                        !value.isFinite() -> "非有限数"
                        else -> ValueFormatter.format(value, config.unit, config.decimals)
                    },
                )
            }
        }
    }
}
