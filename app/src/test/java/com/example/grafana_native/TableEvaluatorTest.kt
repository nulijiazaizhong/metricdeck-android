package com.example.grafana_native

import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.LabelsToFields
import com.example.grafana_native.domain.MergeFrames
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.OrganizeConfig
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TableConfig
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import com.example.grafana_native.renderer.evaluateTables
import com.example.grafana_native.renderer.asPrometheusTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableEvaluatorTest {
    @Test
    fun mergeAlignsSharedTimeAndOrganizeOrdersAndRenamesFields() {
        val first = DataFrame(
            "A", "first",
            listOf(
                DataField("time", "time", listOf(TimeCell(1_000), TimeCell(2_000))),
                DataField("node", "string", listOf(TextCell("a"), TextCell("b"))),
                DataField("value", "number", listOf(NumberCell(1.0), NumberCell(2.0))),
            ),
        )
        val second = DataFrame(
            "B", "second",
            listOf(
                DataField("time", "time", listOf(TimeCell(2_000), TimeCell(3_000))),
                DataField("other", "number", listOf(NumberCell(0.0), null)),
            ),
        )
        val config = TableConfig(listOf(MergeFrames, OrganizeConfig(
            exclude = setOf("node"),
            order = mapOf("other" to 0, "time" to 1),
            rename = mapOf("other" to "Second"),
        )))

        val table = evaluateTables(listOf(query(first), query(second)), config).tables.single()

        assertEquals(listOf("Second", "time", "value"), table.fields.map { it.name })
        assertEquals(3, table.fields.first().values.size)
        val timeIndex = table.fields.indexOfFirst { it.name == "time" }
        val secondIndex = table.fields.indexOfFirst { it.name == "Second" }
        val mergedRow = table.fields[timeIndex].values.indexOf(TimeCell(2_000))
        assertEquals(NumberCell(0.0), table.fields[secondIndex].values[mergedRow])
        val firstRow = table.fields[timeIndex].values.indexOf(TimeCell(1_000))
        assertNull(table.fields[secondIndex].values[firstRow])
    }

    @Test
    fun withoutMergeFramesRemainSeparate() {
        val frame = DataFrame("A", "first", listOf(DataField("value", "number", listOf(NumberCell(1.0)))))

        val result = evaluateTables(listOf(query(frame), query(frame.copy(refId = "B"))), TableConfig())

        assertEquals(2, result.tables.size)
    }

    @Test
    fun unknownTransformationIsAnError() {
        val result = evaluateTables(emptyList(), TableConfig(unsupportedReason = "未知转换 test"))

        assertTrue(result.error?.contains("test") == true)
    }

    @Test
    fun labelColumnsPreserveSamplesAtTheSameTimeAndMissingLabels() {
        val frame = DataFrame("A", "series", listOf(
            DataField("Time", "time", listOf(TimeCell(1), TimeCell(2))),
            DataField("Value", "number", listOf(null, NumberCell(1.0)), mapOf("job" to "a", "zone" to "west")),
            DataField("Value", "number", listOf(NumberCell(2.0), null), mapOf("job" to "b")),
        ))
        val config = TableConfig(listOf(LabelsToFields(), OrganizeConfig(rename = mapOf("job" to "Service"))))
        val fields = evaluateTables(listOf(query(frame)), config).tables.single().fields.associateBy { it.name }
        assertEquals(listOf(TextCell("a"), TextCell("a"), TextCell("b"), TextCell("b")), fields.getValue("Service").values)
        assertEquals(listOf(null, NumberCell(1.0), NumberCell(2.0), null), fields.getValue("Value").values)
        assertNull(fields.getValue("zone").values[2])
    }

    @Test
    fun pivotPreservesFramesUntilExplicitMergeAndAlignsSparseTimes() {
        fun sample(cpu: String, at: Long) = query(DataFrame("A", cpu, listOf(
            DataField("Time", "time", listOf(TimeCell(at))),
            DataField("Value", "number", listOf(NumberCell(0.0)), mapOf("cpu" to cpu, "job" to "web", "zone" to "west")),
        )))
        val queries = listOf(sample("a", 1), sample("b", 2))
        val pivot = LabelsToFields(keepLabels = listOf("cpu", "job"), valueLabel = "cpu")
        assertEquals(2, evaluateTables(queries, TableConfig(listOf(pivot))).tables.size)
        val fields = evaluateTables(queries, TableConfig(listOf(pivot, MergeFrames))).tables.single().fields
        assertEquals(listOf("Time", "a", "job", "b"), fields.map { it.name })
        assertEquals(listOf(null, NumberCell(0.0)), fields.last().values)
    }

    @Test
    fun prometheusTableAlignsLabelsWithRepeatedTimesZeroAndNull() {
        val frames = listOf("east", "west").map { zone ->
            DataFrame("A", zone, listOf(
                DataField("Time", "time", listOf(TimeCell(1), TimeCell(2))),
                DataField("Value", "number", listOf(NumberCell(0.0), null), mapOf("zone" to zone)),
            ))
        }
        val source = QuerySummary("A", 2, 4, frames = frames)
        val table = source.asPrometheusTable().frames.single()
        assertEquals(listOf("Time", "zone", "Value"), table.fields.map { it.name })
        assertEquals(listOf("east", "east", "west", "west").map(::TextCell), table.fields[1].values)
        assertEquals(listOf(NumberCell(0.0), null, NumberCell(0.0), null), table.fields[2].values)
        assertEquals(2, source.frames.size)
    }

    @Test
    fun mergeKeepsPrometheusValuesSeparateByRefIdAndAlignsByLabel() {
        fun sample(ref: String, names: List<String>, values: List<Double>) = query(DataFrame(ref, ref, listOf(
            DataField("Time", "time", List(names.size) { TimeCell(1) }),
            DataField("instance", "string", names.map(::TextCell)),
            DataField("Value", "number", values.map(::NumberCell)),
        )))
        val results = listOf(sample("A", listOf("one", "two"), listOf(1.0, 2.0)),
            sample("B", listOf("two", "one"), listOf(20.0, 10.0)))
        val config = TableConfig(listOf(MergeFrames, OrganizeConfig(rename = mapOf("Value #A" to "CPU", "Value #B" to "RAM"))))
        val fields = evaluateTables(results, config).tables.single().fields
        assertEquals(listOf("Time", "instance", "CPU", "RAM"), fields.map { it.name })
        assertEquals(listOf(NumberCell(10.0), NumberCell(20.0)), fields.last().values)
    }

    @Test
    fun matrixKeepsTrendAndMaximumForEachNode() {
        val series = listOf("west", "east").map { name ->
            com.example.grafana_native.domain.NumericSeries("A", "Value", listOf(8.0, 1.0), listOf(1L, 2L),
                mapOf("node" to name, "code" to "200"))
        }
        val config = TableConfig(listOf(
            com.example.grafana_native.domain.SeriesTable(mapOf("A" to "max")),
            com.example.grafana_native.domain.SortFields("node", false),
            com.example.grafana_native.domain.GroupMatrix("code", "node", "Trend #A"),
        ))
        val result = evaluateTables(listOf(QuerySummary("A", 2, 4, series = series)), config).tables.single()
        assertEquals(listOf("code\\node", "east", "west"), result.fields.map { it.name })
        assertEquals(NumberCell(8.0, series.last()), result.fields[1].values.single())
    }

    private fun query(frame: DataFrame) = QuerySummary("A", 1, 0, frames = listOf(frame))
}
