package com.example.grafana_native.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.grafana_native.data.remote.ApiException
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.data.remote.closeAsync
import com.example.grafana_native.domain.QuerySummary
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DiagnosticItem(
    val name: String,
    val detail: String,
    val success: Boolean,
)

data class DiagnosticsUiState(
    val running: Boolean = false,
    val results: List<DiagnosticItem> = emptyList(),
)

class GrafanaDiagnosticsViewModel : ViewModel() {
    var baseUrl by mutableStateOf("")
        private set
    var token by mutableStateOf("")
        private set
    var namespace by mutableStateOf("default")
        private set
    var expression by mutableStateOf("up")
        private set
    var variableLabel by mutableStateOf("job")
        private set
    var uiState by mutableStateOf(DiagnosticsUiState())
        private set

    private val httpClient = GrafanaApiClient.defaultHttpClient()

    fun updateBaseUrl(value: String) {
        if (value != baseUrl) token = ""
        baseUrl = value
    }

    fun updateToken(value: String) {
        token = value
    }

    fun updateNamespace(value: String) {
        namespace = value
    }

    fun updateExpression(value: String) {
        expression = value
    }

    fun updateVariableLabel(value: String) {
        variableLabel = value
    }

    fun verify() {
        if (uiState.running) return
        if (baseUrl.isBlank() || token.isBlank() || namespace.isBlank()) {
            uiState = DiagnosticsUiState(
                results = listOf(DiagnosticItem("输入检查", "实例地址、Token 和命名空间不能为空", false)),
            )
            return
        }
        val configuration = Configuration(
            baseUrl = baseUrl,
            token = token,
            namespace = namespace,
            expression = expression,
            variableLabel = variableLabel,
        )
        viewModelScope.launch {
            uiState = DiagnosticsUiState(running = true)
            val results = withContext(Dispatchers.IO) { runVerification(configuration) }
            uiState = DiagnosticsUiState(results = results)
        }
    }

    private fun runVerification(configuration: Configuration): List<DiagnosticItem> {
        val results = mutableListOf<DiagnosticItem>()
        var currentStep = "初始化"
        try {
            val api = GrafanaApiClient(configuration.baseUrl, configuration.token, httpClient)
            currentStep = "认证"
            api.checkAuthentication()
            results += DiagnosticItem(currentStep, "Bearer 认证通过", true)

            currentStep = "版本"
            val serverInfo = api.getServerInfo()
            results += DiagnosticItem(currentStep, "Grafana ${serverInfo.version}", true)

            currentStep = "看板列表"
            val dashboards = api.listDashboards(configuration.namespace, serverInfo.version)
            results += DiagnosticItem(currentStep, "读取成功，共 ${dashboards.size} 个", true)

            currentStep = "看板详情"
            val dashboard = dashboards.firstOrNull()
                ?: throw ApiException("当前命名空间没有可用于详情验证的看板")
            val detail = api.getDashboard(dashboard.uid, configuration.namespace, serverInfo.version)
            results += DiagnosticItem(currentStep, "读取成功，顶层面板 ${detail.panelCount} 个", true)

            currentStep = "数据源"
            val dataSource = api.listDataSources().firstOrNull { it.type == "prometheus" }
                ?: throw ApiException("没有可用于查询验证的 Prometheus 数据源")
            results += DiagnosticItem(currentStep, "已找到 Prometheus 数据源", true)

            val to = System.currentTimeMillis()
            val from = to - 15 * 60 * 1000
            currentStep = "即时查询"
            val instant = api.queryPrometheus(dataSource, configuration.expression, to, to, instant = true)
            results += DiagnosticItem(currentStep, queryDetail(instant), true)

            currentStep = "区间查询"
            val range = api.queryPrometheus(dataSource, configuration.expression, from, to, instant = false)
            results += DiagnosticItem(currentStep, queryDetail(range), true)

            currentStep = "变量取值"
            val values = api.listLabelValues(dataSource, configuration.variableLabel, from, to)
            results += DiagnosticItem(currentStep, "标签取值成功，共 ${values.size} 项", true)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            results += DiagnosticItem(currentStep, friendlyError(exception), false)
        }
        return results
    }

    private fun queryDetail(results: List<QuerySummary>): String {
        if (results.isEmpty()) return "请求成功，但没有查询结果"
        return results.joinToString { result ->
            val base = "${result.refId}：${result.frameCount} 帧，${result.pointCount} 点"
            val minimum = result.minimumValue
            val maximum = result.maximumValue
            val values = if (minimum != null && maximum != null) {
                if (minimum == maximum) "数值均为 $minimum" else "数值范围 $minimum 至 $maximum"
            } else {
                "无有限数值"
            }
            val nulls = if (result.nullValueCount > 0) "，空值 ${result.nullValueCount}" else ""
            val nonFinite = if (result.nonFiniteValueCount > 0) "，非有限数 ${result.nonFiniteValueCount}" else ""
            base + "，" + values + nulls + nonFinite
        }
    }

    private fun friendlyError(exception: Exception): String = when (exception) {
        is ApiException -> exception.message
        is IllegalArgumentException -> "输入或响应格式无效，请检查 HTTPS 地址和查询字段"
        is SocketTimeoutException -> "连接或读取超时，请检查网络和实例状态"
        is UnknownHostException -> "无法解析实例主机名"
        is SSLException -> "TLS 证书或主机名校验失败"
        is IOException -> "网络连接失败，请检查地址、网络和服务状态"
        else -> "发生未预期错误：${exception.javaClass.simpleName}"
    }

    override fun onCleared() {
        token = ""
        httpClient.closeAsync()
    }

    private class Configuration(
        val baseUrl: String,
        val token: String,
        val namespace: String,
        val expression: String,
        val variableLabel: String,
    )
}
