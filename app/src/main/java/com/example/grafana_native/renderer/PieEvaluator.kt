package com.example.grafana_native.renderer

import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig

data class PieItem(
    val name: String,
    val value: Double?,
    val text: String,
    val proportion: Double? = null,
)

data class PieResult(
    val items: List<PieItem>,
    val total: Double,
    val error: String? = null,
)

fun evaluatePie(results: List<QuerySummary>, config: StatConfig): PieResult {
    val values = evaluateStat(results, config)
    if (values.isEmpty()) return PieResult(emptyList(), 0.0, "无数值序列")
    values.firstOrNull { it.error != null }?.let { return PieResult(emptyList(), 0.0, it.error) }
    if (values.any { it.rawValue != null && !it.rawValue.isFinite() }) {
        return PieResult(values.map { PieItem(it.seriesName, it.rawValue, it.text) }, 0.0, "含非有限数，无法计算占比")
    }
    if (values.any { (it.rawValue ?: 0.0) < 0.0 }) {
        return PieResult(values.map { PieItem(it.seriesName, it.rawValue, it.text) }, 0.0, "含负值，无法按饼图比例绘制")
    }
    val total = values.sumOf { it.rawValue ?: 0.0 }
    if (total == 0.0) {
        return PieResult(values.map { PieItem(it.seriesName, it.rawValue, it.text) }, total, "数值总和为 0 或无有效值，无法计算占比")
    }
    return PieResult(
        items = values.map {
            PieItem(it.seriesName, it.rawValue, it.text, (it.rawValue ?: 0.0) / total)
        },
        total = total,
    )
}
