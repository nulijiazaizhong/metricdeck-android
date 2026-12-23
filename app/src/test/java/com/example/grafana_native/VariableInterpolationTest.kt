package com.example.grafana_native

import com.example.grafana_native.data.remote.parseDashboardVariables
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.withOptions
import com.example.grafana_native.domain.interpolateTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VariableInterpolationTest {
    private val definitions = parseDashboardVariables(
        Json.parseToJsonElement(
            requireNotNull(javaClass.classLoader).getResource("grafana-stage5-vars.json")!!.readText(),
        ).jsonObject,
    )

    @Test
    fun localVariablesUseValuesAndDisplayTexts() {
        val result = interpolateTemplate(
            "${'$'}{site:text} / ${'$'}site / ${'$'}{base} / ${'$'}{offset}",
            definitions,
            defaults(),
            900_000,
        )

        assertEquals("东区 / 1 / 7 / 3", result)
    }

    @Test
    fun regexEscapesEverySelectedValueAndCsvKeepsCommas() {
        val selections = defaults() + mapOf(
            "svc" to VariableSelection(listOf("api.v1", "web")),
        )

        assertEquals("api\\.v1|web", interpolateTemplate("${'$'}{svc:regex}", definitions, selections, 900_000))
        assertEquals("api.v1,web", interpolateTemplate("${'$'}{svc:csv}", definitions, selections, 900_000))
    }

    @Test
    fun defaultAllUsesOptionsAndCustomAllPreservesExpression() {
        val selections = defaults() + mapOf(
            "svc" to VariableSelection(emptyList(), allSelected = true),
            "scope" to VariableSelection(emptyList(), allSelected = true),
        )

        assertEquals("api\\.v1|web|db", interpolateTemplate("${'$'}{svc:regex}", definitions, selections, 900_000))
        assertEquals(".*", interpolateTemplate("${'$'}{scope:regex}", definitions, selections, 900_000))
    }

    @Test
    fun timeMacrosUseCurrentRange() {
        val result = interpolateTemplate(
            "${'$'}{__range_s}/${'$'}{__range_ms}/${'$'}{__interval}/${'$'}{__rate_interval}",
            definitions,
            defaults(),
            300_000,
        )

        assertEquals("300/300000/15s/60s", result)
    }

    @Test
    fun allUsesLiveOptionsAndEscapesPromqlQuotedRegexOnlyOnce() {
        val options = listOf(com.example.grafana_native.domain.VariableOption("a.b", "a.b"))
        val current = definitions.withOptions(mapOf("svc" to options))
        val selection = mapOf("svc" to VariableSelection(emptyList(), allSelected = true))
        assertEquals("a\\.b", interpolateTemplate("\${svc:regex}", current, selection, 900000))
        assertEquals("up{svc=~\"a\\\\.b\"}", interpolateTemplate("up{svc=~\"\${svc:regex}\"}", current, selection, 900000, promql = true))
        assertEquals("`a\\.b`", interpolateTemplate("`\${svc:regex}`", current, selection, 900000, promql = true))
    }

    @Test
    fun replacementsAreNotRecursivelyEvaluated() {
        val selections = defaults() + mapOf(
            "site" to VariableSelection(listOf("${'$'}base")),
        )

        assertEquals("${'$'}base", interpolateTemplate("${'$'}site", definitions, selections, 900_000))
    }

    @Test
    fun unknownVariablesAndEmptyAllAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            interpolateTemplate("${'$'}unknown", definitions, defaults(), 900_000)
        }
        val empty = definitions.filter { it.name == "svc" }.map { it.copy(options = emptyList()) }
        val selections = mapOf("svc" to VariableSelection(emptyList(), allSelected = true))
        assertThrows(IllegalArgumentException::class.java) {
            interpolateTemplate("${'$'}{svc:regex}", empty, selections, 900_000)
        }
    }

    private fun defaults(): Map<String, VariableSelection> = definitions.associate { definition ->
        definition.name to VariableSelection(
            values = definition.currentValues,
            texts = definition.currentTexts,
            allSelected = definition.allSelected,
        )
    }
}
