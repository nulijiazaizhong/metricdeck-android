package com.example.grafana_native.renderer

import com.example.grafana_native.domain.CellValue
import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.LabelsToFields
import com.example.grafana_native.domain.MergeFrames
import com.example.grafana_native.domain.SortFields
import com.example.grafana_native.domain.RowsToFields
import com.example.grafana_native.domain.GroupMatrix
import com.example.grafana_native.domain.SeriesTable
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.OrganizeConfig
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TableConfig

data class TableResult(
    val tables: List<DataFrame>,
    val error: String? = null,
)

fun evaluateTables(results: List<QuerySummary>, config: TableConfig): TableResult {
    if (config.unsupportedReason != null) return TableResult(emptyList(), config.unsupportedReason)
    return try {
        applyOperations(results, results.flatMap { it.frames }, config.operations)
    } catch (error: IllegalArgumentException) {
        TableResult(emptyList(), error.message ?: "表格转换失败")
    }
}

private fun applyOperations(results: List<QuerySummary>, input: List<DataFrame>, operations: List<com.example.grafana_native.domain.TableOperation>): TableResult {
    var frames = input
    for (operation in operations) {
        frames = when (operation) {
            MergeFrames -> if (frames.size < 2) frames else {
                val refs = frames.filter { frame -> frame.fields.any { it.type == "number" && it.name == "Value" } }
                    .map { it.refId }.distinct()
                val inputs = if (refs.size < 2) frames else frames.map { frame ->
                    frame.copy(fields = frame.fields.map { field ->
                        if (field.type == "number" && field.name == "Value") field.copy(name = "Value #${frame.refId}") else field
                    })
                }
                listOf(mergeFrames(inputs))
            }
            is com.example.grafana_native.domain.ConvertNumbers -> frames.map { frame ->
                frame.copy(fields = frame.fields.map { field ->
                    if (field.name !in operation.fields) field else field.copy(type = "number", values = field.values.map { cell ->
                        when (cell) {
                            is NumberCell -> cell
                            is TextCell -> cell.value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::NumberCell)
                            else -> null
                        }
                    })
                })
            }
            is SortFields -> frames.map { frame ->
                val column = frame.fields.find { it.name == operation.field } ?: return@map frame
                val indices = column.values.indices.sortedWith { a, b ->
                    val left = column.values[a]
                    val right = column.values[b]
                    val comparison = if (left is NumberCell && right is NumberCell) left.value.compareTo(right.value)
                        else compareValues((left as? TextCell)?.value, (right as? TextCell)?.value)
                    if (operation.descending) -comparison else comparison
                }
                frame.copy(fields = frame.fields.map { field -> field.copy(values = indices.map { field.values.getOrNull(it) }) })
            }
            is SeriesTable -> results.map { result ->
                val stat = operation.stats[result.refId] ?: "lastNotNull"
                val series = result.series.filter { it.values.isNotEmpty() }
                val labels = series.flatMap { it.labels.keys }.distinct().map { name ->
                    DataField(name, "string", series.map { it.labels[name]?.let(::TextCell) })
                }
                val trend = DataField("Trend #${result.refId}", "number", series.map { item ->
                    reduce(item.values, stat)?.let { NumberCell(it, item) }
                })
                DataFrame(result.refId, result.refId, labels + trend)
            }
            is GroupMatrix -> frames.map { frame -> matrix(frame, operation) }
            is RowsToFields -> frames.map { frame ->
                if (frame.fields.all { it.values.isEmpty() }) return@map frame
                val names = requireNotNull(frame.fields.firstOrNull { it.name == operation.name }) { "行转字段缺少名称列" }
                val values = requireNotNull(frame.fields.firstOrNull { it.name == operation.value }) { "行转字段缺少数值列" }
                frame.copy(fields = names.values.mapIndexedNotNull { index, cell ->
                    val label = (cell as? TextCell)?.value ?: return@mapIndexedNotNull null
                    DataField(label, "number", listOf(values.values.getOrNull(index)))
                })
            }
            is LabelsToFields -> frames.flatMap { labelsToFields(it, operation) }
            is OrganizeConfig -> frames.map { organizeFrame(it, operation) }
        }
    }
    return TableResult(frames)
}

private fun matrix(frame: DataFrame, config: GroupMatrix): DataFrame {
    if (frame.fields.all { it.values.isEmpty() }) return frame
    val fields = frame.fields.associateBy { it.name }
    val rows = requireNotNull(fields[config.row]) { "矩阵缺少行字段" }.values
    val columns = requireNotNull(fields[config.column]) { "矩阵缺少列字段" }.values
    val values = requireNotNull(fields[config.value]) { "矩阵缺少值字段" }
    val rowKeys = rows.distinct()
    val lookup = rows.indices.associate { (rows[it] to columns[it]) to values.values[it] }
    val header = DataField("${config.row}\\${config.column}", "string", rowKeys)
    return frame.copy(fields = listOf(header) + columns.filterIsInstance<TextCell>().distinct().map { key ->
        DataField(key.value, values.type, rowKeys.map { lookup[it to key] })
    })
}

internal fun QuerySummary.asPrometheusTable(): QuerySummary {
    if (frames.none { frame -> frame.fields.any { it.type == "number" && it.labels.isNotEmpty() } }) return this
    if (frames.any { frame -> frame.fields.any { it.type != "time" && it.type != "number" } }) return this
    val samples = frames.flatMap { frame ->
        val time = frame.fields.firstOrNull { it.type == "time" }
        frame.fields.filter { it.type == "number" }.map { time to it }
    }
    val fields = buildList {
        val time = samples.firstNotNullOfOrNull { it.first }
        if (time != null) add(time.copy(values = samples.flatMap { (times, field) ->
            field.values.indices.map { times?.values?.getOrNull(it) }
        }))
        val keys = samples.flatMap { it.second.labels.keys }.distinct().sorted()
        for (key in keys) {
            val values = samples.flatMap { (_, field) ->
                val label = field.labels[key]?.let(::TextCell)
                List(field.values.size) { label }
            }
            add(DataField(key, "string", values))
        }
        add(DataField("Value", "number", samples.flatMap { it.second.values }))
    }
    return copy(frames = listOf(DataFrame(refId, refId, fields)))
}

private fun labelsToFields(frame: DataFrame, options: LabelsToFields): List<DataFrame> {
    val labeled = frame.fields.filter { it.labels.isNotEmpty() }
    if (options.rows) return labeled.mapNotNull { field ->
        val keys = options.keepLabels ?: field.labels.keys.toList()
        if (keys.isEmpty()) return@mapNotNull null
        frame.copy(name = field.name, fields = listOf(
            DataField("label", "string", keys.map(::TextCell)),
            DataField("value", "string", keys.map { field.labels[it]?.let(::TextCell) }),
        ))
    }
    if (labeled.isEmpty()) return listOf(frame)
    val common = frame.fields.filter { it.labels.isEmpty() }
    val parts = labeled.map { field ->
        val labels = field.labels.filterKeys { options.keepLabels.isNullOrEmpty() || it in options.keepLabels }
        val name = labels[options.valueLabel] ?: field.name
        val columns = labels.filterKeys { it != options.valueLabel }.map { (key, value) ->
            DataField(key, "string", List(field.values.size) { TextCell(value) })
        }
        frame.copy(fields = common + field.copy(name = name, labels = emptyMap()) + columns)
    }
    return if (parts.size == 1) parts else listOf(mergeFrames(parts).copy(name = frame.name, refId = frame.refId))
}

private fun mergeFrames(frames: List<DataFrame>): DataFrame {
    if (frames.isEmpty()) return DataFrame("merged", "Merged", emptyList())
    val fieldOrder = frames.flatMap { frame -> frame.fields.map { it.name } }.distinct()
    val sharedNames = frames.map { frame -> frame.fields.map { it.name }.toSet() }
        .reduce { left, right -> left.intersect(right) }
    val rows = mutableListOf<MutableMap<String, CellValue?>>()
    val byKey = mutableMapOf<List<CellValue?>, MutableList<MutableMap<String, CellValue?>>>()
    frames.forEach { frame ->
        val columns = frame.fields.associateBy { it.name }
        val occurrences = mutableMapOf<List<CellValue?>, Int>()
        val rowCount = frame.fields.maxOfOrNull { it.values.size } ?: 0
        for (rowIndex in 0 until rowCount) {
            val key = sharedNames.map { columns.getValue(it).values.getOrNull(rowIndex) }
            val matches = byKey.getOrPut(key) { mutableListOf() }
            val index = occurrences.getOrDefault(key, 0)
            occurrences[key] = index + 1
            val target = matches.getOrNull(index)?.takeIf { row ->
                key.isNotEmpty() && frame.fields.all { it.name !in row || row[it.name] == it.values.getOrNull(rowIndex) }
            }
            val row = target ?: mutableMapOf<String, CellValue?>().also {
                rows += it
                matches += it
            }
            frame.fields.forEach { field -> row[field.name] = field.values.getOrNull(rowIndex) }
        }
    }
    return DataFrame(
        refId = "merged",
        name = "Merged",
        fields = fieldOrder.map { name ->
            val source = frames.firstNotNullOf { frame -> frame.fields.find { it.name == name } }
            DataField(name, source.type, rows.map { it[name] })
        },
    )
}

private fun organizeFrame(frame: DataFrame, organize: OrganizeConfig): DataFrame {
    val fields = frame.fields.filter { it.name !in organize.exclude }
        .mapIndexed { index, field -> index to field }
        .sortedBy { (index, field) -> organize.order[field.name] ?: Int.MAX_VALUE }
        .map { (_, field) -> field }
        .map { field -> field.copy(name = organize.rename[field.name] ?: field.name) }
    return frame.copy(fields = fields)
}
