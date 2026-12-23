package com.example.grafana_native.renderer

import com.example.grafana_native.domain.BarChartData
import com.example.grafana_native.domain.BarSeries
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.displayName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class BarValueRange(val min: Double, val max: Double)

fun buildBarChartData(results: List<QuerySummary>, zone: ZoneId = ZoneId.systemDefault()): BarChartData {
    val frames = results.flatMap { it.frames }
    val categories = mutableListOf<String>()
    val refs = mutableMapOf<String, String>()
    val series = linkedMapOf<String, MutableMap<String, Double?>>()
    frames.forEach { frame ->
        val categoryField = frame.fields.firstOrNull { field -> field.values.any { it is TextCell } }
        if (categoryField == null) return@forEach
        val numericFields = frame.fields.filter { field -> field.values.any { it is NumberCell } }
        if (numericFields.isEmpty()) return@forEach
        val rowCount = categoryField.values.size
        val rowCategories = categoryField.values.map { (it as? TextCell)?.value ?: "空值" }
        categories += rowCategories.filter { it !in categories }
        numericFields.forEach { field ->
            val key = if (field.name in series) "${frame.name}.${field.name}" else field.name
            refs[key] = frame.refId
            val values = series.getOrPut(key) { mutableMapOf() }
            for (row in 0 until rowCount) {
                val value = (field.values[row] as? NumberCell)?.value
                values.putIfAbsent(rowCategories[row], value)
            }
        }
    }
    if (categories.isNotEmpty() && series.isNotEmpty()) {
        return BarChartData(
            categories = categories,
            series = series.map { (name, values) -> BarSeries(name, categories.map { values[it] }, refs[name]) },
        )
    }

    val numericSeries = results.flatMap { it.series }.filter { it.timestamps.size == it.values.size }
    val times = numericSeries.flatMap { it.timestamps }.distinct().sorted()
    val formatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone)
    return BarChartData(
        categories = times.map { formatter.format(Instant.ofEpochMilli(it)) },
        series = numericSeries.map { item ->
            val valuesByTime = item.timestamps.indices.associate { index -> item.timestamps[index] to item.values[index] }
            BarSeries(item.displayName(), times.map { valuesByTime[it] }, item.refId)
        },
    )
}

fun barValueRange(data: BarChartData, stacking: String): BarValueRange {
    val values = if (stacking == "normal") {
        data.categories.indices.flatMap { index ->
            val totals = stackedTotals(data, index)
            listOf(totals.first, totals.second)
        }
    } else {
        data.series.flatMap { it.values.filterNotNull().filter { value -> value.isFinite() } }
    }
    return BarValueRange(minOf(0.0, values.minOrNull() ?: 0.0), maxOf(0.0, values.maxOrNull() ?: 0.0))
}

fun stackedTotals(data: BarChartData, categoryIndex: Int): Pair<Double, Double> {
    var positive = 0.0
    var negative = 0.0
    data.series.forEach { series ->
        val value = series.values.getOrNull(categoryIndex)
        if (value != null && value.isFinite()) {
            if (value > 0) positive += value else if (value < 0) negative += value
        }
    }
    return positive to negative
}
