package com.example.grafana_native.domain

data class GrafanaServerInfo(
    val version: String,
)

data class DashboardSummary(
    val uid: String,
    val title: String,
    val folderUid: String? = null,
    val folderTitle: String? = null,
    val description: String? = null,
)

data class DashboardDetail(
    val uid: String,
    val title: String,
    val panelCount: Int,
    val panels: List<PanelSummary> = emptyList(),
    val variables: List<VariableDefinition> = emptyList(),
    val importInputs: List<ImportInput> = emptyList(),
    val refresh: String = "",
    val timeFrom: String = "now-15m",
    val timeTo: String = "now",
    val timezone: String = "browser",
)

data class GridPosition(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

data class GeoView(
    val id: String = "fit",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val zoom: Double? = null,
)

data class GeoConfig(
    val latitude: String = "latitude",
    val longitude: String = "longitude",
    val label: String? = null,
    val color: String? = null,
    val mode: String = "auto",
    val view: GeoView = GeoView(),
)

data class PanelSummary(
    val id: String,
    val title: String,
    val type: String,
    val targets: List<QueryTarget>,
    val statConfig: StatConfig = StatConfig(),
    val tableConfig: TableConfig = TableConfig(),
    val barStacking: String = "none",
    val repeatVariable: String? = null,
    val repeatedOption: VariableOption? = null,
    val collapsed: Boolean = false,
    val nestedPanelCount: Int = 0,
    val gridPosition: GridPosition = GridPosition(0, 0, 24, 8),
    val geo: GeoConfig = GeoConfig(),
    val mergeStates: Boolean = true,
    val description: String? = null,
)

data class QueryTarget(
    val refId: String,
    val expression: String,
    val datasourceUid: String?,
    val datasourceType: String?,
    val instant: Boolean,
    val hidden: Boolean,
    val legendFormat: String = "",
    val format: String = "time_series",
    val maxLines: Int = 1000,
    val direction: String = "backward",
)

data class DataSourceSummary(
    val uid: String,
    val name: String,
    val type: String,
)

data class QuerySummary(
    val refId: String,
    val frameCount: Int,
    val pointCount: Int,
    val numericValueCount: Int = 0,
    val minimumValue: Double? = null,
    val maximumValue: Double? = null,
    val nullValueCount: Int = 0,
    val nonFiniteValueCount: Int = 0,
    val series: List<NumericSeries> = emptyList(),
    val frames: List<DataFrame> = emptyList(),
    val fromMillis: Long? = null,
    val toMillis: Long? = null,
)

fun QueryTarget.unresolvedVariables(): Set<String> =
    findVariableNames(expression) + findVariableNames(datasourceUid.orEmpty())

fun findVariableNames(input: String): Set<String> {
    val variables = mutableSetOf<String>()
    var index = 0
    while (index < input.length) {
        val dollar = input.indexOf('$', index)
        if (dollar < 0 || dollar + 1 >= input.length) break
        val start = dollar + 1
        when {
            input[start] == '{' -> {
                val end = input.indexOf('}', start + 1)
                if (end < 0) {
                    index = start + 1
                } else {
                    val name = input.substring(start + 1, end).substringBefore(':')
                    if (name.isValidVariableName()) variables += name
                    index = end + 1
                }
            }
            input[start].isVariableStart() -> {
                var end = start + 1
                while (end < input.length && input[end].isVariablePart()) end += 1
                variables += input.substring(start, end)
                index = end
            }
            else -> index = start + 1
        }
    }
    return variables
}

private fun String.isValidVariableName(): Boolean =
    isNotEmpty() && first().isVariableStart() && all { it.isVariablePart() }

private fun Char.isVariableStart(): Boolean = this == '_' || this in 'a'..'z' || this in 'A'..'Z'

internal fun Char.isVariablePart(): Boolean = isVariableStart() || this in '0'..'9'

