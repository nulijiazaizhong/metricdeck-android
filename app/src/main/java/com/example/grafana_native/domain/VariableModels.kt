package com.example.grafana_native.domain

enum class VariableKind {
    CONSTANT, CUSTOM, TEXTBOX, QUERY, UNKNOWN
}

data class VariableOption(
    val text: String,
    val value: String,
)

data class VariableDefinition(
    val name: String,
    val label: String,
    val kind: VariableKind,
    val hide: Int,
    val currentValues: List<String>,
    val currentTexts: List<String>,
    val options: List<VariableOption>,
    val query: String,
    val definition: String,
    val datasourceUid: String?,
    val datasourceType: String?,
    val multi: Boolean,
    val includeAll: Boolean,
    val allValue: String?,
    val regex: String,
    val sort: Int,
    val refresh: Int,
) {
    val effectiveQuery: String get() = query.ifBlank { definition }
    val allSelected: Boolean get() = includeAll && currentValues == listOf("\$__all")
    fun hasCustomAll(selection: VariableSelection?) = includeAll && selection?.allSelected == true && !allValue.isNullOrBlank()
}

data class VariableSelection(
    val values: List<String>,
    val texts: List<String> = values,
    val allSelected: Boolean = false,
)

data class ImportInput(
    val name: String,
    val pluginId: String,
)

data class VariableGraph(
    val order: List<String>,
    val missing: Set<String>,
    val cyclic: Set<String>,
)

fun List<VariableDefinition>.withOptions(options: Map<String, List<VariableOption>>) = map { variable ->
    val current = options[variable.name]
    if (current == null || current === variable.options) variable else variable.copy(options = current)
}

fun initialVariableSelections(definitions: List<VariableDefinition>): Map<String, VariableSelection> =
    definitions.associate { definition ->
        definition.name to VariableSelection(
            values = definition.currentValues,
            texts = definition.currentTexts,
            allSelected = definition.allSelected,
        )
    }

fun affectedVariableNames(definitions: List<VariableDefinition>, root: String): Set<String> {
    val result = mutableSetOf(root)
    var changed: Boolean
    do {
        changed = false
        definitions.filter { definition ->
            definition.name !in result && findVariableNames(definition.effectiveQuery).any { it in result }
        }.forEach { if (result.add(it.name)) changed = true }
    } while (changed)
    return result
}

fun validateVariableSelection(
    definition: VariableDefinition,
    selection: VariableSelection,
    options: List<VariableOption>,
): VariableSelection {
    if (selection.allSelected && definition.includeAll) return selection
    val validValues = options.map { it.value }.toSet()
    val retained = selection.values.filter { it in validValues }
    val preferred = if (retained.isNotEmpty()) retained else definition.currentValues.filter { it in validValues }
    val values = preferred.ifEmpty { listOfNotNull(options.firstOrNull()?.value) }
    return VariableSelection(
        values = values,
        texts = values.map { value -> options.firstOrNull { it.value == value }?.text ?: value },
        allSelected = false,
    )
}

fun buildVariableGraph(definitions: List<VariableDefinition>): VariableGraph {
    val known = definitions.map { it.name }.toSet()
    val dependencies = definitions.associate { definition ->
        definition.name to (findVariableNames(definition.effectiveQuery) - setOf(
            "__range", "__range_s", "__range_ms", "__interval", "__interval_ms", "__rate_interval",
        ))
    }
    val missing = dependencies.values.flatten().filterNot { it in known }.toSet()
    val state = mutableMapOf<String, Int>()
    val order = mutableListOf<String>()
    val cyclic = mutableSetOf<String>()
    fun visit(name: String, path: List<String>) {
        when (state[name]) {
            1 -> {
                cyclic += path.drop(path.indexOf(name)) + name
                return
            }
            2 -> return
        }
        state[name] = 1
        dependencies[name].orEmpty().forEach { dependency ->
            if (dependency in known) visit(dependency, path + name)
        }
        state[name] = 2
        if (name !in order) order += name
    }
    definitions.forEach { visit(it.name, emptyList()) }
    return VariableGraph(order, missing, cyclic)
}
