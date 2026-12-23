package com.example.grafana_native

import com.example.grafana_native.data.remote.parseDashboardVariables
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.interpolateTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class Stage5CasesTest(
    private val id: String,
    private val set: Map<String, List<String>>,
    private val rangeSeconds: Long,
    private val expected: List<Double>,
) {
    @Test
    fun interpolatedQueriesProduceExpectedSyntheticValues() {
        val definitions = parseDashboardVariables(dashboard)
        val selections = definitions.associate { definition ->
            val values = set[definition.name] ?: definition.currentValues
            definition.name to VariableSelection(
                values = values,
                texts = values.map { value ->
                    definition.options.firstOrNull { it.value == value }?.text ?: value
                },
                allSelected = values == listOf(ALL),
            )
        }
        val panels = dashboard["panels"]!!.jsonArray
        val actual = panels.map { panelElement ->
            val panel = panelElement.jsonObject
            val target = panel["targets"]!!.jsonArray.single().jsonObject
            val original = target["expr"]!!.jsonPrimitive.content
            val interpolated = interpolateTemplate(
                original,
                definitions,
                selections,
                rangeSeconds * 1000,
                promql = true,
            )
            evaluateSynthetic(original, interpolated)
        }

        assertEquals(id, expected, actual)
    }

    private fun evaluateSynthetic(original: String, interpolated: String): Double {
        if (interpolated.contains('`')) {
            val regex = Regex("`([^`]+)`").find(interpolated)!!.groupValues[1]
            val pattern = Regex(regex)
            return WEIGHTS.findAll(original).map { match ->
                val label = match.groupValues[2]
                val weight = match.groupValues[1].toDouble()
                if (pattern.matches(label)) weight else 0.0
            }.sum().let { if (it == 0.0) 0.0 else it }
        }
        return ExpressionParser(interpolated.removePrefix("vector(").removeSuffix(")")).parse()
    }

    companion object {
        private const val ALL = "\$__all"
        private val WEIGHTS = Regex("""vector\((\d+)\), "svc", "([^"]+)"""")
        private val dashboard: JsonObject = Json.parseToJsonElement(
            requireNotNull(Stage5CasesTest::class.java.classLoader)
                .getResource("grafana-stage5-vars.json")!!.readText(),
        ).jsonObject

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): Collection<Array<Any>> {
            val root = Json.parseToJsonElement(
                requireNotNull(Stage5CasesTest::class.java.classLoader)
                    .getResource("stage5-cases.json")!!.readText(),
            ).jsonObject
            val defaults = root["defaults"]!!.jsonObject
            val defaultRange = defaults["rangeSeconds"]!!.jsonPrimitive.content.toLong()
            return root["cases"]!!.jsonArray.map { element ->
                val test = element.jsonObject
                val set = test["set"]!!.jsonObject.mapValues { (_, value) -> value.toStringList() }
                val range = (set["rangeSeconds"]?.firstOrNull()?.toLong()
                    ?: test["set"]!!.jsonObject["rangeSeconds"]?.jsonPrimitive?.contentOrNull?.toLong()
                    ?: defaultRange)
                arrayOf(
                    test["id"]!!.jsonPrimitive.content,
                    set,
                    range,
                    test["expected"]!!.jsonArray.map { it.jsonPrimitive.content.toDouble() },
                )
            }
        }

        private fun JsonElement.toStringList(): List<String> = when (this) {
            is JsonArray -> map { it.jsonPrimitive.content }
            else -> listOf(jsonPrimitive.content)
        }
    }
}

private class ExpressionParser(expression: String) {
    private val input = expression.filterNot { it.isWhitespace() }
    private var index = 0

    fun parse(): Double {
        val result = expression()
        require(index == input.length) { "Unexpected expression: $input" }
        return result
    }

    private fun expression(): Double {
        var value = term()
        while (index < input.length) {
            when (input[index]) {
                '+' -> { index += 1; value += term() }
                '-' -> { index += 1; value -= term() }
                else -> return value
            }
        }
        return value
    }

    private fun term(): Double {
        var value = factor()
        while (index < input.length) {
            when (input[index]) {
                '*' -> { index += 1; value *= factor() }
                '/' -> { index += 1; value /= factor() }
                else -> return value
            }
        }
        return value
    }

    private fun factor(): Double {
        if (input[index] == '(') {
            index += 1
            val value = expression()
            require(input[index] == ')')
            index += 1
            return value
        }
        val start = index
        while (index < input.length &&
            (input[index].isDigit() || input[index] == '.' || (input[index] == '-' && index == start))
        ) index += 1
        require(start < index) { "Missing number" }
        return input.substring(start, index).toDouble()
    }
}
