package com.example.grafana_native.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun GaugePanel(results: List<QuerySummary>, config: StatConfig) {
    val values = evaluateStat(results, config)
    if (values.isEmpty()) {
        Text("无数值序列")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        values.forEach { value ->
            val field = value.fieldConfig ?: config
            val min = field.min ?: 0.0
            val max = field.max ?: 100.0
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (values.size > 1) Text(value.seriesName, style = MaterialTheme.typography.labelMedium)
                Text(value.text, style = MaterialTheme.typography.headlineMedium, color = panelColor(value.color))
                value.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val raw = value.rawValue
                if (value.error == null && raw != null && raw.isFinite()) {
                    val segments = try {
                        gaugeSegments(field)
                    } catch (exception: IllegalArgumentException) {
                        null
                    }
                    if (segments == null) {
                        Text("量程无效", color = MaterialTheme.colorScheme.error)
                    } else {
                        val position = gaugePosition(raw, min, max)
                        val segmentColors = segments.map { panelColor(it.color) }
                        val indicatorColor = panelColor(value.color)
                        Canvas(
                            modifier = Modifier.fillMaxWidth().height(160.dp).testTag("gaugeCanvas"),
                        ) {
                            val stroke = 8.dp.toPx()
                            val diameter = minOf(size.width - stroke, (size.height - stroke) / .854f).coerceAtLeast(0f)
                            val center = Offset(size.width / 2, size.height / 2 + diameter * .073f)
                            val topLeft = Offset(center.x - diameter / 2, center.y - diameter / 2)
                            segments.forEachIndexed { index, segment ->
                                val start = 135f + 270f * gaugePosition(segment.from, min, max)
                                val end = 135f + 270f * gaugePosition(segment.to, min, max)
                                drawArc(
                                    color = segmentColors[index],
                                    startAngle = start,
                                    sweepAngle = end - start,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = Size(diameter, diameter),
                                    style = Stroke(width = stroke, cap = StrokeCap.Butt),
                                )
                            }
                            val angle = Math.toRadians((135f + 270f * position).toDouble())
                            drawLine(
                                color = indicatorColor,
                                start = center,
                                end = Offset(
                                    center.x + (diameter * 0.36f * cos(angle)).toFloat(),
                                    center.y + (diameter * 0.36f * sin(angle)).toFloat(),
                                ),
                                strokeWidth = 6f,
                            )
                        }
                        if (raw < min || raw > max) Text("超量程，指针定位到边界")
                    }
                }
            }
        }
    }
}
