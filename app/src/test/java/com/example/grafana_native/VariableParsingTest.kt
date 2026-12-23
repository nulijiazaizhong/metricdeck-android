package com.example.grafana_native

import com.example.grafana_native.data.remote.parseDashboardVariables
import com.example.grafana_native.domain.VariableKind
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.affectedVariableNames
import com.example.grafana_native.domain.buildVariableGraph
import com.example.grafana_native.domain.validateVariableSelection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VariableParsingTest {
    @Test
    fun stage5aParsesLocalAndQueryVariablesWithoutUsingSavedOptionsAsResults() {
        val variables = parseDashboardVariables(readDashboard("grafana-stage5-vars.json"))
        val byName = variables.associateBy { it.name }

        assertEquals(6, variables.size)
        assertEquals(VariableKind.CONSTANT, byName.getValue("base").kind)
        assertEquals(2, byName.getValue("base").hide)
        assertEquals(listOf("东区" to "1", "西区" to "2"), byName.getValue("site").options.map { it.text to it.value })
        assertEquals(VariableKind.TEXTBOX, byName.getValue("offset").kind)
        assertEquals("11", byName.getValue("node").currentValues.single())
        assertTrue(byName.getValue("node").options.isEmpty())
        assertTrue(byName.getValue("node").effectiveQuery.startsWith("query_result("))
        assertEquals(listOf("api.v1"), byName.getValue("svc").currentValues)
        assertEquals(".*", byName.getValue("scope").allValue)
    }

    @Test
    fun stage5aDependencyGraphPlacesSiteBeforeNode() {
        val graph = buildVariableGraph(parseDashboardVariables(readDashboard("grafana-stage5-vars.json")))

        assertTrue(graph.missing.isEmpty())
        assertTrue(graph.cyclic.isEmpty())
        assertTrue(graph.order.indexOf("site") < graph.order.indexOf("node"))
    }

    @Test
    fun stage5bCurrentAllArraysAndCascadeArePreserved() {
        val variables = parseDashboardVariables(readDashboard("grafana-stage5-live.json"))
        val byName = variables.associateBy { it.name }

        assertTrue(byName.getValue("job").allSelected)
        assertTrue(byName.getValue("instance").allSelected)
        assertEquals(listOf("${'$'}__all"), byName.getValue("instance").currentValues)
        assertEquals("label_values(up, job)", byName.getValue("job").effectiveQuery)
        val graph = buildVariableGraph(variables)
        assertTrue(graph.order.indexOf("job") < graph.order.indexOf("instance"))
    }

    @Test
    fun graphReportsMissingAndCyclicDependencies() {
        val variables = listOf(
            variable("a", "${'$'}b"),
            variable("b", "${'$'}a"),
            variable("c", "${'$'}missing"),
        )

        val graph = buildVariableGraph(variables)

        assertEquals(setOf("missing"), graph.missing)
        assertTrue(graph.cyclic.containsAll(listOf("a", "b")))
    }

    @Test
    fun parentChangeOnlyAffectsDescendantsAndInvalidChildFallsBack() {
        val variables = parseDashboardVariables(readDashboard("grafana-stage5-vars.json"))
        val node = variables.first { it.name == "node" }
        val options = listOf("21", "22").map { com.example.grafana_native.domain.VariableOption(it, it) }

        assertEquals(setOf("site", "node"), affectedVariableNames(variables, "site"))
        assertEquals(setOf("svc"), affectedVariableNames(variables, "svc"))
        assertEquals(listOf("21"), validateVariableSelection(node, VariableSelection(listOf("12")), options).values)
        assertEquals(listOf("22"), validateVariableSelection(node, VariableSelection(listOf("22")), options).values)
    }

    @Test
    fun emptyOptionsOnlyAllowExplicitCustomAll() {
        val variable = variable("country", "label_values(up, country)").copy(includeAll = true, allValue = ".*")
        val all = VariableSelection(emptyList(), allSelected = true)
        assertTrue(variable.hasCustomAll(all))
        assertTrue(!variable.hasCustomAll(VariableSelection(emptyList())))
        assertTrue(!variable.hasCustomAll(VariableSelection(listOf("old"))))
        assertTrue(!variable.copy(includeAll = false).hasCustomAll(all))
        assertTrue(!variable.copy(allValue = null).hasCustomAll(all))
        assertTrue(!variable.copy(allValue = "").hasCustomAll(all))
    }

    @Test
    fun multiServerDependenciesOnlyInvalidateDownstreamSelectors() {
        val roots = listOf("job", "provider", "region", "country", "city", "environment", "role")
        val leaves = listOf("mountpoint", "disk", "nic")
        val filters = (roots + "instance").joinToString(",") { "$it=~\"\$$it\"" }
        val variables = leaves.map { variable(it, "label_values(metric{$filters}, $it)") } +
            variable("instance", "label_values(up{job=~\"\$job\"}, instance)") +
            roots.map { variable(it, "label_values(up, $it)") }
        val graph = buildVariableGraph(variables)
        assertEquals(11, graph.order.size)
        assertTrue(graph.cyclic.isEmpty() && graph.missing.isEmpty())
        assertTrue(graph.order.indexOf("job") < graph.order.indexOf("instance"))
        assertTrue(leaves.all { graph.order.indexOf(it) > graph.order.indexOf("instance") })
        assertEquals(leaves.toSet() + "region", affectedVariableNames(variables, "region"))
        assertEquals(leaves.toSet() + "instance" + "job", affectedVariableNames(variables, "job"))
        assertEquals(setOf("nic"), affectedVariableNames(variables, "nic"))
    }

    private fun variable(name: String, query: String) = com.example.grafana_native.domain.VariableDefinition(
        name = name,
        label = name,
        kind = VariableKind.QUERY,
        hide = 0,
        currentValues = emptyList(),
        currentTexts = emptyList(),
        options = emptyList(),
        query = query,
        definition = query,
        datasourceUid = "prom",
        datasourceType = "prometheus",
        multi = false,
        includeAll = false,
        allValue = null,
        regex = "",
        sort = 0,
        refresh = 0,
    )

    private fun readDashboard(name: String): JsonObject = Json.parseToJsonElement(
        requireNotNull(javaClass.classLoader.getResource(name)).readText(),
    ).jsonObject
}
