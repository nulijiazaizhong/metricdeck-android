package com.example.grafana_native.domain

sealed interface CellValue

data class NumberCell(val value: Double, val trend: NumericSeries? = null) : CellValue
data class TimeCell(val value: Long) : CellValue
data class TextCell(val value: String) : CellValue
data class BooleanCell(val value: Boolean) : CellValue

data class DataField(
    val name: String,
    val type: String,
    val values: List<CellValue?>,
    val labels: Map<String, String> = emptyMap(),
)

data class DataFrame(
    val refId: String,
    val name: String,
    val fields: List<DataField>,
)

data class TableConfig(
    val operations: List<TableOperation> = emptyList(),
    val unsupportedReason: String? = null,
)

sealed interface TableOperation

data object MergeFrames : TableOperation
data class ConvertNumbers(val fields: Set<String>) : TableOperation

data class SortFields(val field: String, val descending: Boolean) : TableOperation
data class RowsToFields(val name: String, val value: String) : TableOperation
data class GroupMatrix(val row: String, val column: String, val value: String) : TableOperation
data class SeriesTable(val stats: Map<String, String>) : TableOperation

data class LabelsToFields(
    val rows: Boolean = false,
    val keepLabels: List<String>? = null,
    val valueLabel: String? = null,
) : TableOperation

data class OrganizeConfig(
    val exclude: Set<String> = emptySet(),
    val order: Map<String, Int> = emptyMap(),
    val rename: Map<String, String> = emptyMap(),
) : TableOperation
