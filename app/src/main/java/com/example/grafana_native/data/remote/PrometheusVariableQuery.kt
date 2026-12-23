package com.example.grafana_native.data.remote

sealed interface PrometheusVariableQuery {
    data class LabelValues(val metric: String?, val label: String) : PrometheusVariableQuery
    data class QueryResult(val expression: String) : PrometheusVariableQuery
}

fun parsePrometheusVariableQuery(input: String): PrometheusVariableQuery {
    val query = input.trim()
    return when {
        query.startsWith("label_values(") && query.endsWith(")") -> {
            val arguments = splitTopLevel(query.substring(13, query.length - 1))
            when (arguments.size) {
                1 -> PrometheusVariableQuery.LabelValues(null, arguments[0].trim())
                2 -> PrometheusVariableQuery.LabelValues(arguments[0].trim(), arguments[1].trim())
                else -> throw IllegalArgumentException("label_values 参数数量无效")
            }
        }
        query.startsWith("query_result(") && query.endsWith(")") ->
            PrometheusVariableQuery.QueryResult(query.substring(13, query.length - 1))
        else -> throw IllegalArgumentException("不支持的变量查询类型")
    }
}

private fun splitTopLevel(input: String): List<String> {
    val parts = mutableListOf<String>()
    var start = 0
    var depth = 0
    var quote: Char? = null
    var index = 0
    while (index < input.length) {
        val char = input[index]
        if (quote != null) {
            if (quote != '`' && char == '\\') index += 1 else if (char == quote) quote = null
        } else {
            when (char) {
                '\'', '"', '`' -> quote = char
                '(', '[', '{' -> depth += 1
                ')', ']', '}' -> depth -= 1
                ',' -> if (depth == 0) {
                    parts += input.substring(start, index)
                    start = index + 1
                }
            }
        }
        index += 1
    }
    if (quote != null || depth != 0) throw IllegalArgumentException("变量查询括号或引号不匹配")
    parts += input.substring(start)
    return parts
}

internal fun postProcessVariableValues(values: List<String>, regex: String, sort: Int): List<String> {
    val filtered = if (regex.isBlank()) values else {
        val expression = regex.trim().let {
            if (it.length >= 2 && it.startsWith('/') && it.endsWith('/')) it.substring(1, it.length - 1) else it
        }
        val pattern = Regex(expression)
        values.mapNotNull { value ->
            val match = pattern.find(value) ?: return@mapNotNull null
            if (match.groupValues.size > 1) match.groupValues[1] else match.value
        }
    }.distinct()
    return when (sort) {
        1 -> filtered.sorted()
        2 -> filtered.sortedDescending()
        3 -> filtered.sortedBy { it.toDoubleOrNull() ?: Double.MAX_VALUE }
        4 -> filtered.sortedByDescending { it.toDoubleOrNull() ?: Double.MIN_VALUE }
        5 -> filtered.sortedBy { it.lowercase() }
        6 -> filtered.sortedByDescending { it.lowercase() }
        else -> filtered
    }
}
