package com.example.grafana_native.renderer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig

@Composable
fun StatPanel(results: List<QuerySummary>, config: StatConfig) {
    val values = evaluateStat(results, config)
    if (values.isEmpty()) {
        Text("无数值序列", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        values.forEach { value ->
            Column {
                if (values.size == 1) {
                    val ink = panelColor(value.color)
                    androidx.compose.animation.Crossfade(value.text, animationSpec = androidx.compose.animation.core.tween(160), label = "指标读数") { reading ->
                        Text(reading, style = if (reading.length > 8) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, color = ink)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(value.seriesName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value.text, Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleLarge, color = panelColor(value.color))
                    }
                }
                value.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
internal fun panelColor(name: String): Color = when (name.removePrefix("semi-dark-").removePrefix("semi-light-").removePrefix("light-")) {
    "primary" -> MaterialTheme.colorScheme.onSurface
    "error" -> MaterialTheme.colorScheme.error
    "green", "dark-green" -> paletteColor(0)
    "red", "dark-red" -> paletteColor(4)
    "yellow", "dark-yellow" -> paletteColor(7)
    "blue", "dark-blue" -> paletteColor(1)
    "super-light-blue", "super-dark-blue" -> paletteColor(1)
    "orange", "dark-orange" -> paletteColor(2)
    "purple", "dark-purple" -> paletteColor(3)
    else -> parseHexColor(name) ?: MaterialTheme.colorScheme.onSurface
}

private fun parseHexColor(value: String): Color? {
    if (!value.startsWith('#')) return null
    return try {
        Color(android.graphics.Color.parseColor(value))
    } catch (_: IllegalArgumentException) {
        null
    }
}
