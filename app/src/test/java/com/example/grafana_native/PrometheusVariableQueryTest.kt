package com.example.grafana_native

import com.example.grafana_native.data.remote.PrometheusVariableQuery
import com.example.grafana_native.data.remote.parsePrometheusVariableQuery
import com.example.grafana_native.data.remote.postProcessVariableValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PrometheusVariableQueryTest {
    @Test
    fun labelValuesSupportsMetricAndSelector() {
        val simple = parsePrometheusVariableQuery("label_values(up, job)") as PrometheusVariableQuery.LabelValues
        assertEquals("up", simple.metric)
        assertEquals("job", simple.label)

        val filtered = parsePrometheusVariableQuery(
            """label_values(up{job=~"edge.a",node=~"a,b\(x\)"}, instance)""",
        ) as PrometheusVariableQuery.LabelValues
        assertEquals("""up{job=~"edge.a",node=~"a,b\(x\)"}""", filtered.metric)
        assertEquals("instance", filtered.label)
    }

    @Test
    fun queryResultUnwrapsOnlyTheOuterFunction() {
        val query = parsePrometheusVariableQuery("query_result(label_replace(vector(1), \"code\", \"11\", \"__name__\", \".*\"))")

        assertEquals(
            "label_replace(vector(1), \"code\", \"11\", \"__name__\", \".*\")",
            (query as PrometheusVariableQuery.QueryResult).expression,
        )
    }

    @Test
    fun captureGroupDeduplicatesAndSortsValues() {
        val values = listOf("{code=\"12\"}", "{code=\"11\"}", "{code=\"12\"}")

        assertEquals(listOf("11", "12"), postProcessVariableValues(values, "/code=\"([0-9]+)\"/", 3))
    }

    @Test
    fun unknownQueryIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { parsePrometheusVariableQuery("up") }
    }
}
