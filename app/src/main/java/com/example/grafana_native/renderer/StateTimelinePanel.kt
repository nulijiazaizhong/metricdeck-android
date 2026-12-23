package com.example.grafana_native.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.PanelSummary
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.displayName
import java.time.Instant
import java.time.format.DateTimeFormatter

internal data class StateSpan(val start: Long, val end: Long, val value: Double?, val text: String, val color: String?)
internal data class StateRow(val name: String, val spans: List<StateSpan>)
internal data class Timeline(val start: Long, val end: Long, val rows: List<StateRow>)

internal fun timeline(results: List<QuerySummary>, panel: PanelSummary): Timeline {
    val series = results.flatMap { it.series }.filter { it.timestamps.isNotEmpty() && it.timestamps.size == it.values.size }
    if (series.isEmpty()) return Timeline(0, 1, emptyList())
    val start = results.mapNotNull { it.fromMillis }.minOrNull() ?: series.minOf { it.timestamps.min() }
    val end = results.mapNotNull { it.toMillis }.maxOrNull() ?: series.maxOf { it.timestamps.max() } + 1
    if (end <= start) return Timeline(0, 1, emptyList())
    val rows = series.mapNotNull { item ->
        val style = panel.statConfig.forField(item.name, item.displayName(), item.refId).withRange(item.values.asSequence())
        val points = item.timestamps.zip(item.values).toMap().toSortedMap().entries.toList()
        val spans = mutableListOf<StateSpan>()
        points.forEachIndexed { index, point ->
            val left = maxOf(start, point.key)
            val right = minOf(end, points.getOrNull(index + 1)?.key ?: end)
            if (right <= left) return@forEachIndexed
            val value = point.value?.takeIf { it.isFinite() }
            val previous = spans.lastOrNull()
            if (panel.mergeStates && previous != null && previous.value == value && previous.end == left) {
                spans[spans.lastIndex] = previous.copy(end = right)
            } else {
                val mapping = style.mappings.find { if (value == null) it.type == "special" else it.matches(value) }
                val text = mapping?.text?.takeIf { it.isNotBlank() } ?: value?.let { ValueFormatter.format(it, style.unit, style.decimals) } ?: "无数据"
                val color = mapping?.color ?: value?.let { thresholdColor(style, it) }
                spans += StateSpan(left, right, value, text, color)
            }
        }
        if (spans.isEmpty()) null else StateRow(item.displayName(), spans)
    }
    return Timeline(start, end, rows)
}

@Composable
internal fun StateTimelinePanel(results: List<QuerySummary>, panel: PanelSummary) {
    val data = remember(results, panel) { timeline(results, panel) }
    if (data.rows.isEmpty()) {
        Text("没有带时间戳的状态序列", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val zone = LocalDashboardZone.current
    val duration = data.end - data.start
    val format = remember(zone, duration) {
        DateTimeFormatter.ofPattern(if (duration >= 86400000) "MM-dd HH:mm" else "HH:mm:ss").withZone(zone)
    }
    fun time(at: Long) = format.format(Instant.ofEpochMilli(at))
    var cursor by remember(data) { mutableStateOf<Long?>(null) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val indicator = MaterialTheme.colorScheme.onSurface
    Column(Modifier.testTag("stateTimeline"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        data.rows.forEach { row ->
            val active = cursor?.let { at -> row.spans.find { at >= it.start && at < it.end } } ?: if (cursor == null) row.spans.last() else null
            val colors = row.spans.map { span -> span.color?.let { panelColor(it) } ?: empty }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(active?.text ?: "无数据", style = MaterialTheme.typography.labelLarge, color = active?.color?.let { panelColor(it) } ?: muted)
            }
            Canvas(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = "${row.name}，${row.spans.size} 个状态区间" }
                .pointerInput(data) {
                    detectTapGestures { tap ->
                        val at = data.start + ((tap.x / size.width).toDouble() * duration).toLong().coerceIn(0, duration - 1)
                        cursor = if (at == cursor) null else at
                    }
                }) {
                fun x(t: Long) = (t - data.start).toFloat() / duration * size.width
                drawRect(empty, Offset(0f, 4.dp.toPx()), Size(size.width, 32.dp.toPx()))
                row.spans.forEachIndexed { i, span ->
                    val width = x(span.end) - x(span.start)
                    val gap = if (panel.mergeStates || width < 3f) 0f else 1f
                    drawRect(colors[i], Offset(x(span.start), 4.dp.toPx()), Size((width - gap).coerceAtLeast(0f), 32.dp.toPx()))
                }
                cursor?.let { drawLine(indicator, Offset(x(it), 0f), Offset(x(it), size.height), 2.dp.toPx()) }
            }
            if (cursor != null && active != null) Text("${time(active.start)} – ${time(active.end)}", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(data.start), style = MaterialTheme.typography.bodySmall, color = muted)
            cursor?.let { Text(time(it), style = MaterialTheme.typography.labelMedium) }
            Text(time(data.end), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            data.rows.flatMap { it.spans }.distinctBy { it.text to it.color }.forEach { state ->
                Text(state.text, color = state.color?.let { panelColor(it) } ?: muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
