package com.example.grafana_native.domain

data class NumericSeries(
    val refId: String,
    val name: String,
    val values: List<Double?>,
    val timestamps: List<Long> = emptyList(),
    val labels: Map<String, String> = emptyMap(),
)

private val legendToken = Regex("""\{\{\s*([a-zA-Z_][a-zA-Z0-9_]*)\s*\}\}""")

fun NumericSeries.displayName(): String {
    val clean = name.substringBefore('{').trim()
    if (clean.isNotBlank() && clean != "__auto" && clean != "Value" && clean != "Value #$refId") return clean
    return listOf("alias", "nodename", "hostname", "node", "instance", "device", "job", "__name__")
        .firstNotNullOfOrNull { labels[it]?.takeIf(String::isNotBlank) } ?: clean.takeUnless { it.isBlank() || it == "__auto" } ?: refId
}

fun NumericSeries.withLegend(template: String): NumericSeries {
    if (template.isBlank() || template == "__auto") return this
    val resolved = legendToken.replace(template) { labels[it.groupValues[1]].orEmpty() }.trim()
    return if (resolved.isBlank()) this else copy(name = resolved)
}

data class StatConfig(
    val calcs: List<String> = listOf("lastNotNull"),
    val unit: String = "",
    val decimals: Int? = null,
    val min: Double? = null,
    val max: Double? = null,
    val thresholds: List<StatThreshold> = emptyList(),
    val mappings: List<StatMapping> = emptyList(),
    val unsupportedReason: String? = null,
    val fixedColor: String? = null,
    val colorMode: String? = null,
    val overrides: List<FieldOverride> = emptyList(),
    val percentage: Boolean = false,
) {
    fun forField(name: String, displayName: String = name, refId: String? = null, type: String = "number"): StatConfig = overrides.fold(this) { config, rule ->
        if (!rule.matches(name, displayName, refId, type)) config else config.copy(
            min = rule.min ?: config.min,
            max = rule.max ?: config.max,
            percentage = rule.percentage ?: config.percentage,
            unit = rule.unit ?: config.unit,
            decimals = rule.decimals ?: config.decimals,
            thresholds = rule.thresholds ?: config.thresholds,
            colorMode = rule.colorMode ?: config.colorMode,
            fixedColor = if (rule.colorMode == null) config.fixedColor else rule.fixedColor,
            overrides = emptyList(),
        )
    }
}

data class FieldOverride(
    val name: String?,
    val regex: Regex?,
    val unit: String?,
    val decimals: Int?,
    val thresholds: List<StatThreshold>?,
    val colorMode: String?,
    val fixedColor: String?,
    val min: Double?,
    val max: Double?,
    val percentage: Boolean?,
    val refId: String?,
    val type: String?,
) {
    fun matches(field: String, display: String, source: String?, fieldType: String) = when {
        refId != null -> refId == source
        type != null -> type == fieldType
        regex != null -> regex.containsMatchIn(field) || regex.containsMatchIn(display)
        else -> name == field || name == display
    }
}

data class StatThreshold(
    val value: Double?,
    val color: String,
)

data class StatMapping(
    val type: String,
    val value: Double? = null,
    val from: Double? = null,
    val to: Double? = null,
    val text: String,
    val color: String? = null,
)
