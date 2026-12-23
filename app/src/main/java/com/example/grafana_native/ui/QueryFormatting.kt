package com.example.grafana_native.ui

import com.example.grafana_native.domain.QuerySummary

internal fun formatQuerySummaries(results: List<QuerySummary>): String {
    if (results.isEmpty()) return "请求成功，但没有查询结果"
    return results.joinToString { result ->
        val base = "${result.refId}：${result.frameCount} 帧，${result.pointCount} 点"
        val minimum = result.minimumValue
        val maximum = result.maximumValue
        val values = if (minimum != null && maximum != null) {
            if (minimum == maximum) "数值均为 $minimum" else "数值范围 $minimum 至 $maximum"
        } else {
            "无有限数值"
        }
        val nulls = if (result.nullValueCount > 0) "，空值 ${result.nullValueCount}" else ""
        val nonFinite = if (result.nonFiniteValueCount > 0) "，非有限数 ${result.nonFiniteValueCount}" else ""
        base + "，" + values + nulls + nonFinite
    }
}
