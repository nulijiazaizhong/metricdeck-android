package com.example.grafana_native.renderer

import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.displayName

data class SeriesReadout(
    val name: String,
    val value: Double?,
)

fun splitTimeSeries(series: NumericSeries): List<List<Int>> {
    if (series.timestamps.size != series.values.size) return emptyList()
    val segments = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    series.values.forEachIndexed { index, value ->
        if (value != null && value.isFinite()) {
            current += index
        } else {
            if (current.isNotEmpty()) segments += current
            current = mutableListOf()
        }
    }
    if (current.isNotEmpty()) segments += current
    return segments
}

fun readoutsAt(series: List<NumericSeries>, timestamp: Long): List<SeriesReadout> = series.map { item ->
    val index = item.timestamps.indexOf(timestamp)
    SeriesReadout(item.displayName(), if (index >= 0) item.values[index] else null)
}
