package com.example.grafana_native.renderer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import java.time.Instant
import java.time.format.DateTimeFormatter

internal fun logLines(results: List<QuerySummary>, forward: Boolean): List<Pair<Long, String>> {
    val lines = results.flatMap { it.frames }.flatMap { frame ->
        val times = frame.fields.firstOrNull { it.type == "time" } ?: return@flatMap emptyList()
        val text = frame.fields.firstOrNull { it.name.equals("line", true) } ?: return@flatMap emptyList()
        text.values.mapIndexedNotNull { index, cell ->
            val timestamp = (times.values.getOrNull(index) as? TimeCell)?.value ?: return@mapIndexedNotNull null
            timestamp to ((cell as? TextCell)?.value ?: return@mapIndexedNotNull null)
        }
    }
    return if (forward) lines.sortedBy { it.first } else lines.sortedByDescending { it.first }
}

@Composable
internal fun LogsPanel(results: List<QuerySummary>, forward: Boolean) {
    val lines = remember(results, forward) { logLines(results, forward) }
    if (lines.isEmpty()) {
        Text(if (results.any { it.pointCount > 0 }) "无法识别日志时间或正文" else "此时间范围内没有日志")
        return
    }
    val zone = LocalDashboardZone.current
    val formatter = remember(zone) { DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS").withZone(zone) }
    Text("${lines.size} 条日志")
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        items(lines) { (time, line) ->
            Column {
                Text(formatter.format(Instant.ofEpochMilli(time)), style = MaterialTheme.typography.labelSmall)
                Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
