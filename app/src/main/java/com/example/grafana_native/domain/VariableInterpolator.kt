package com.example.grafana_native.domain

fun interpolateTemplate(
    input: String,
    definitions: List<VariableDefinition>,
    selections: Map<String, VariableSelection>,
    rangeMillis: Long,
    intervalMillis: Long = 15_000,
    promql: Boolean = false,
): String {
    val byName = definitions.associateBy { it.name }
    val output = StringBuilder()
    var quote: Char? = null
    var index = 0
    while (index < input.length) {
        val char = input[index]
        if (char != '$') {
            output.append(char)
            index++
            if (promql) {
                if (quote == null && char in "\"'`") quote = char
                else if (quote == char) quote = null
                else if (quote != null && quote != '`' && char == '\\' && index < input.length) output.append(input[index++])
            }
            continue
        }
        val dollar = index
        val start = dollar + 1
        if (start >= input.length) {
            output.append('$')
            break
        }
        val name: String
        val format: String
        val next: Int
        if (input[start] == '{') {
            val end = input.indexOf('}', start + 1)
            if (end < 0) throw IllegalArgumentException("变量表达式缺少结束符")
            val content = input.substring(start + 1, end)
            name = content.substringBefore(':')
            format = content.substringAfter(':', "")
            next = end + 1
        } else {
            var end = start + 1
            while (end < input.length && input[end].isVariablePart()) end += 1
            if (end == start + 1) {
                output.append('$')
                index = start
                continue
            }
            name = input.substring(start, end)
            format = ""
            next = end
        }
        val definition = byName[name]
        val effectiveFormat = if (promql && format.isEmpty() && (definition?.multi == true || definition?.includeAll == true)) "regex" else format
        val resolved = resolveVariable(name, effectiveFormat, byName, selections, rangeMillis, intervalMillis)
        val selection = selections[name]
        val value = if (promql && effectiveFormat == "regex" && definition != null && !definition.hasCustomAll(selection) &&
            (if (selection?.allSelected == true) definition.options.size else selection?.values?.size ?: 0) > 1
        ) "($resolved)" else resolved
        when {
            format == "raw" || quote == null -> output.append(value)
            quote == '`' -> {
                require('`' !in value) { "变量 $name 包含反引号" }
                output.append(value)
            }
            else -> output.append(value.replace("\\", "\\\\").replace(quote.toString(), "\\$quote")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"))
        }
        index = next
    }
    return output.toString()
}

private fun resolveVariable(
    name: String,
    format: String,
    definitions: Map<String, VariableDefinition>,
    selections: Map<String, VariableSelection>,
    rangeMillis: Long,
    intervalMillis: Long,
): String {
    when (name) {
        "__range" -> return "${rangeMillis / 1000}s"
        "__range_s" -> return (rangeMillis / 1000).toString()
        "__range_ms" -> return rangeMillis.toString()
        "__interval_ms" -> return intervalMillis.toString()
        "__interval" -> return "${intervalMillis / 1000}s"
        "__rate_interval" -> return "${maxOf(intervalMillis + 15_000, 60_000) / 1000}s"
    }
    val definition = definitions[name]
        ?: throw IllegalArgumentException("未解析变量：$name")
    val selection = selections[name]
        ?: throw IllegalArgumentException("变量尚未选择：$name")
    if (format == "text") {
        val texts = selection.texts.ifEmpty { selection.values }
        return texts.joinToString(", ").ifBlank { if (selection.allSelected) "All" else "" }
    }
    if (definition.hasCustomAll(selection)) return requireNotNull(definition.allValue)
    val values = if (selection.allSelected) {
        definition.options.map { it.value }.ifEmpty {
            throw IllegalArgumentException("变量 $name 的 All 没有可用选项")
        }
    } else {
        selection.values
    }
    if (values.isEmpty()) throw IllegalArgumentException("变量 $name 没有选中值")
    return when (format) {
        "" -> if (values.size == 1) values.single() else values.joinToString("|") { escapeRegex(it) }
        "raw" -> values.joinToString(",")
        "csv" -> values.joinToString(",")
        "regex" -> values.joinToString("|") { escapeRegex(it) }
        else -> throw IllegalArgumentException("变量 $name 不支持格式 $format")
    }
}

private fun escapeRegex(value: String): String = buildString {
    value.forEach { char ->
        if (char in "\\.^$|?*+()[]{}") append('\\')
        append(char)
    }
}
