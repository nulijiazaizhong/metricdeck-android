package com.example.grafana_native.data.remote

import com.example.grafana_native.domain.ImportInput
import com.example.grafana_native.domain.VariableDefinition
import com.example.grafana_native.domain.VariableKind
import com.example.grafana_native.domain.VariableOption
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

fun parseDashboardVariables(dashboard: JsonObject): List<VariableDefinition> {
    val templating = dashboard["templating"] as? JsonObject ?: return emptyList()
    return (templating["list"] as? JsonArray).orEmpty().mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val current = item["current"] as? JsonObject
        val dataSource = item["datasource"] as? JsonObject
        VariableDefinition(
            name = name,
            label = item["label"]?.jsonPrimitive?.contentOrNull ?: name,
            kind = when (item["type"]?.jsonPrimitive?.contentOrNull) {
                "constant" -> VariableKind.CONSTANT
                "custom" -> VariableKind.CUSTOM
                "textbox" -> VariableKind.TEXTBOX
                "query" -> VariableKind.QUERY
                else -> VariableKind.UNKNOWN
            },
            hide = item["hide"]?.jsonPrimitive?.intOrNull ?: 0,
            currentValues = stringValues(current?.get("value")),
            currentTexts = stringValues(current?.get("text")),
            options = parseOptions(item["options"] as? JsonArray),
            query = queryText(item["query"]),
            definition = item["definition"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            datasourceUid = dataSource?.get("uid")?.jsonPrimitive?.contentOrNull,
            datasourceType = dataSource?.get("type")?.jsonPrimitive?.contentOrNull,
            multi = item["multi"]?.jsonPrimitive?.booleanOrNull == true,
            includeAll = item["includeAll"]?.jsonPrimitive?.booleanOrNull == true,
            allValue = item["allValue"]?.jsonPrimitive?.contentOrNull,
            regex = item["regex"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sort = item["sort"]?.jsonPrimitive?.intOrNull ?: 0,
            refresh = item["refresh"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }
}

fun parseDashboardInputs(dashboard: JsonObject): List<ImportInput> =
    (dashboard["__inputs"] as? JsonArray).orEmpty().mapNotNull { element ->
        val input = element as? JsonObject ?: return@mapNotNull null
        val name = input["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        ImportInput(name, input["pluginId"]?.jsonPrimitive?.contentOrNull.orEmpty())
    }

private fun parseOptions(options: JsonArray?): List<VariableOption> = options.orEmpty().mapNotNull { element ->
    val option = element as? JsonObject ?: return@mapNotNull null
    val text = stringValues(option["text"]).firstOrNull() ?: return@mapNotNull null
    val value = stringValues(option["value"]).firstOrNull() ?: text
    VariableOption(text, value)
}

private fun queryText(query: JsonElement?): String = when (query) {
    null, JsonNull -> ""
    is JsonObject -> query["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
    else -> query.jsonPrimitive.contentOrNull.orEmpty()
}

private fun stringValues(element: JsonElement?): List<String> = when (element) {
    null, JsonNull -> emptyList()
    is JsonArray -> element.mapNotNull { it.jsonPrimitive.contentOrNull }
    else -> listOfNotNull(element.jsonPrimitive.contentOrNull)
}
