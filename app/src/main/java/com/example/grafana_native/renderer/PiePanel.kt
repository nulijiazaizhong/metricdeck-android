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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig

@Composable
fun PiePanel(results: List<QuerySummary>, config: StatConfig) {
    val result = evaluatePie(results, config)
    val series = results.flatMap { it.series }
    val colors = result.items.mapIndexed { index, item ->
        val source = series[index]
        val field = config.forField(source.name, item.name, source.refId).withRange(source.values.asSequence())
        seriesColor(index, field, item.value)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        result.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (result.error == null) {
            Canvas(modifier = Modifier.fillMaxWidth().height(220.dp).testTag("pieCanvas")) {
                var start = -90f
                result.items.forEachIndexed { index, item ->
                    val proportion = item.proportion ?: 0.0
                    val sweep = (proportion * 360.0).toFloat()
                    if (sweep > 0f) {
                        drawArc(
                            color = colors[index],
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = true,
                            size = androidx.compose.ui.geometry.Size(size.minDimension, size.minDimension),
                            topLeft = androidx.compose.ui.geometry.Offset((size.width - size.minDimension) / 2, (size.height - size.minDimension) / 2),
                        )
                    }
                    start += sweep
                }
            }
        }
        result.items.forEachIndexed { index, item ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(colors[index], CircleShape))
                Text(
                    item.name + "：" + item.text + (item.proportion?.let {
                        " · " + ValueFormatter.format(it * 100, "percent", 2)
                    }.orEmpty()),
                )
            }
        }
    }
}
