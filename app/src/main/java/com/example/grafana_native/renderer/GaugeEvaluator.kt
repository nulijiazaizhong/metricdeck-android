package com.example.grafana_native.renderer

import com.example.grafana_native.domain.StatConfig

data class GaugeSegment(
    val from: Double,
    val to: Double,
    val color: String,
)

fun gaugePosition(value: Double, min: Double, max: Double): Float {
    require(min.isFinite() && max.isFinite() && min < max) { "Gauge 量程无效" }
    require(value.isFinite()) { "Gauge 当前值不是有限数" }
    return ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
}

fun gaugeSegments(config: StatConfig): List<GaugeSegment> {
    val min = config.min ?: 0.0
    val max = config.max ?: 100.0
    require(min.isFinite() && max.isFinite() && min < max) { "Gauge 量程无效" }
    var color = config.thresholds.firstOrNull { it.value == null }?.color ?: "primary"
    var start = min
    val segments = mutableListOf<GaugeSegment>()
    config.thresholds.filter { it.value != null }.sortedBy { it.value }.forEach { threshold ->
        val end = config.thresholdBoundary(threshold.value!!).coerceIn(min, max)
        if (end > start) segments += GaugeSegment(start, end, color)
        color = threshold.color
        start = end
    }
    if (start < max) segments += GaugeSegment(start, max, color)
    return segments.ifEmpty { listOf(GaugeSegment(min, max, color)) }
}
