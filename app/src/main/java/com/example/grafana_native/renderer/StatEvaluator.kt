package com.example.grafana_native.renderer

import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.StatMapping
import com.example.grafana_native.domain.displayName

data class StatValue(
    val seriesName: String,
    val rawValue: Double?,
    val text: String,
    val color: String,
    val error: String? = null,
    val fieldConfig: StatConfig? = null,
)

fun evaluateStat(results: List<QuerySummary>, config: StatConfig): List<StatValue> {
    val series = results.flatMap { it.series }
    if (config.unsupportedReason != null) {
        return listOf(StatValue("配置", null, "无法计算", "error", config.unsupportedReason))
    }
    if (config.calcs.size != 1) {
        return listOf(StatValue("配置", null, "无法计算", "error", "Stat 暂不支持多个归约值"))
    }
    val calc = config.calcs.single()
    return series.map { item ->
        val config = config.forField(item.name, item.displayName(), item.refId).withRange(item.values.asSequence())
        try {
            val raw = reduce(item.values, calc)
            when {
                raw == null -> {
                    val special = config.mappings.find { it.type == "special" }
                    StatValue(
                        item.displayName(),
                        null,
                        special?.text ?: "无值",
                        special?.color ?: baseColor(config),
                    )
                }
                !raw.isFinite() -> StatValue(item.displayName(), raw, "非有限数", baseColor(config))
                else -> {
                    val mapping = config.mappings.find { it.matches(raw) }
                    StatValue(
                        item.displayName(),
                        raw,
                        mapping?.text ?: ValueFormatter.format(raw, config.unit, config.decimals),
                        mapping?.color ?: thresholdColor(config, raw),
                        fieldConfig = config,
                    )
                }
            }
        } catch (exception: IllegalArgumentException) {
            StatValue(item.displayName(), null, "无法计算", "error", exception.message ?: "归约失败")
        }
    }
}

internal fun reduce(values: List<Double?>, calc: String): Double? {
    val finite = values.filterNotNull().filter { it.isFinite() }
    return when (calc) {
        "last" -> values.lastOrNull()
        "lastNotNull" -> values.lastOrNull { it != null }
        "first" -> values.firstOrNull()
        "firstNotNull" -> values.firstOrNull { it != null }
        "mean" -> finite.takeIf { it.isNotEmpty() }?.average()
        "min" -> finite.minOrNull()
        "max" -> finite.maxOrNull()
        "sum" -> finite.takeIf { it.isNotEmpty() }?.sum()
        else -> throw IllegalArgumentException("不支持的归约：$calc")
    }
}

internal fun StatMapping.matches(value: Double): Boolean = when (type) {
    "value" -> this.value == value
    "range" -> from != null && to != null && value >= from && value <= to
    else -> false
}

private fun baseColor(config: StatConfig): String =
    config.fixedColor ?: config.thresholds.firstOrNull { it.value == null }?.color ?: "primary"

internal fun StatConfig.withRange(values: Sequence<Double?>): StatConfig {
    if (!percentage || min != null && max != null) return this
    var low = Double.POSITIVE_INFINITY
    var high = Double.NEGATIVE_INFINITY
    for (value in values) {
        if (value == null || !value.isFinite()) continue
        low = minOf(low, value)
        high = maxOf(high, value)
    }
    val start = min ?: low
    val end = max ?: high
    return if (start < end) copy(min = start, max = end) else this
}

internal fun StatConfig.thresholdBoundary(step: Double): Double {
    if (!percentage) return step
    val start = min ?: 0.0
    return start + ((max ?: 100.0) - start) * (step / 100.0)
}

internal fun thresholdColor(config: StatConfig, value: Double): String =
    config.fixedColor ?: config.thresholds.filter { it.value == null || value >= config.thresholdBoundary(it.value) }
        .maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }?.color ?: "primary"
