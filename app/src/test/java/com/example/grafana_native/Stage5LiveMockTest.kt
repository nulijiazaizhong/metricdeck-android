package com.example.grafana_native

import com.example.grafana_native.data.remote.parseDashboardVariables
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.interpolateTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class Stage5LiveMockTest {
    private val samples = listOf(
        Sample("edge.a", "a.test:9100", 1),
        Sample("edge.a", "b.test:9100", 0),
        Sample("edgeXa", "c.test:9100", 1),
    )

    @Test
    fun liveMockMatchesExpectedCounts() {
        val root = readCases()
        val expectedCases = root["liveMock"]!!.jsonObject["cases"]!!.jsonArray
        expectedCases.forEach { testCase ->
            val jobs = testCase.jsonObject["job"]!!.jsonArray.map { it.jsonPrimitive.content }
            val instances = testCase.jsonObject["instance"]!!.jsonArray.map { it.jsonPrimitive.content }
            val expected = testCase.jsonObject["expected01to04"]!!.jsonArray.map { it.jsonPrimitive.content.toInt() }
            val jobSelection = selection(jobs)
            val instanceSelection = selection(instances)
            val jobRegex = interpolateTemplate(
                "${'$'}{job:regex}",
                definitions,
                mapOf("job" to jobSelection),
                900_000,
            )
            val instanceRegex = interpolateTemplate(
                "${'$'}{instance:regex}",
                definitions,
                mapOf("instance" to instanceSelection),
                900_000,
            )
            val byJob = samples.filter { Regex(jobRegex).matches(it.job) }
            val byBoth = byJob.filter { Regex(instanceRegex).matches(it.instance) }
            val actual = listOf(samples.size, byJob.size, byBoth.size, byBoth.count { it.value == 1 })

            assertEquals(expected, actual)
        }
    }

    private val definitions = parseDashboardVariables(
        Json.parseToJsonElement(
            requireNotNull(javaClass.classLoader).getResource("grafana-stage5-live.json")!!.readText(),
        ).jsonObject,
    ).map { definition ->
        val options = when (definition.name) {
            "job" -> samples.map { it.job }
            "instance" -> samples.map { it.instance }
            else -> emptyList()
        }.distinct().map { com.example.grafana_native.domain.VariableOption(it, it) }
        definition.copy(options = options)
    }

    private fun selection(values: List<String>) = VariableSelection(
        values = values,
        allSelected = values == listOf(ALL),
    )

    private fun readCases() = Json.parseToJsonElement(
        requireNotNull(javaClass.classLoader).getResource("stage5-cases.json")!!.readText(),
    ).jsonObject

    private data class Sample(val job: String, val instance: String, val value: Int)

    private companion object {
        const val ALL = "\$__all"
    }
}
