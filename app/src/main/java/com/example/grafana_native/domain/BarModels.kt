package com.example.grafana_native.domain

data class BarSeries(
    val name: String,
    val values: List<Double?>,
    val refId: String? = null,
)

data class BarChartData(
    val categories: List<String>,
    val series: List<BarSeries>,
)
