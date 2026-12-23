package com.example.grafana_native.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.grafana_native.BuildConfig
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.data.remote.closeAsync
import com.example.grafana_native.data.storage.InstanceCredentials
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.domain.DashboardDetail
import com.example.grafana_native.domain.DashboardSummary
import com.example.grafana_native.domain.DataSourceSummary
import com.example.grafana_native.domain.PanelSummary
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.VariableDefinition
import com.example.grafana_native.domain.VariableOption
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.affectedVariableNames
import com.example.grafana_native.domain.buildVariableGraph
import com.example.grafana_native.domain.findVariableNames
import com.example.grafana_native.domain.initialVariableSelections
import com.example.grafana_native.domain.interpolateTemplate
import com.example.grafana_native.domain.unresolvedVariables
import com.example.grafana_native.domain.validateVariableSelection
import com.example.grafana_native.domain.withOptions
import com.example.grafana_native.domain.withLegend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

enum class TimeRangeOption(val label: String, val durationMillis: Long) {
    FIVE_MINUTES("最近 5 分钟", 5 * 60_000L),
    FIFTEEN_MINUTES("最近 15 分钟", 15 * 60_000L),
    THIRTY_MINUTES("最近 30 分钟", 30 * 60_000L),
    ONE_HOUR("最近 1 小时", 60 * 60_000L),
    SIX_HOURS("最近 6 小时", 6 * 60 * 60_000L),
    TWELVE_HOURS("最近 12 小时", 12 * 60 * 60_000L),
    TWENTY_FOUR_HOURS("最近 24 小时", 24 * 60 * 60_000L),
    SEVEN_DAYS("最近 7 天", 7 * 24 * 60 * 60_000L),
}

enum class PanelStatus {
    WAITING, RUNNING, SUCCESS, EMPTY, SKIPPED, ERROR
}

data class PanelUiState(
    val panel: PanelSummary,
    val status: PanelStatus,
    val detail: String,
    val results: List<QuerySummary> = emptyList(),
    val displayTitle: String = panel.title,
)

data class DashboardUiState(
    val instanceId: String = "",
    val instanceName: String = "",
    val version: String = "",
    val dashboards: List<DashboardSummary> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val recents: List<String> = emptyList(),
    val search: String = "",
    val listLoading: Boolean = false,
    val listError: String? = null,
    val detail: DashboardDetail? = null,
    val selectedUid: String? = null,
    val detailLoading: Boolean = false,
    val refreshing: Boolean = false,
    val updatedAt: Long? = null,
    val detailError: String? = null,
    val timeRange: TimeRangeOption = TimeRangeOption.FIFTEEN_MINUTES,
    val panels: List<PanelUiState> = emptyList(),
    val variableSelections: Map<String, VariableSelection> = emptyMap(),
    val variableOptions: Map<String, List<VariableOption>> = emptyMap(),
    val variableErrors: Map<String, String> = emptyMap(),
    val variablesLoading: Set<String> = emptySet(),
    val dataSources: List<DataSourceSummary> = emptyList(),
    val collapsedRows: Set<String> = emptySet(),
)

class DashboardViewModel internal constructor(
    application: Application,
    private val repository: InstanceRepository,
    private val clientFactory: () -> OkHttpClient,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, InstanceRepository(application), { GrafanaApiClient.defaultHttpClient() })

    var state by mutableStateOf(DashboardUiState())
        private set

    internal var visiblePanelIds: Set<String> = emptySet()
    private val dataSourceLock = kotlinx.coroutines.sync.Mutex()
    private val generation = RequestGeneration()
    private var activeJob: Job? = null
    private var activeClient: OkHttpClient? = null

    fun loadInstance(id: String, force: Boolean = false) {
        if (!force && state.instanceId == id && state.detail == null &&
            (state.dashboards.isNotEmpty() || state.listLoading)
        ) return
        startRequest(id) { credentials, api, requestId ->
            state = DashboardUiState(
                instanceId = id,
                instanceName = credentials.instance.name,
                favorites = credentials.instance.favoriteDashboardUids,
                recents = credentials.instance.recentDashboardUids,
                search = state.search.takeIf { state.instanceId == id }.orEmpty(),
                timeRange = state.timeRange,
                listLoading = true,
            )
            val info = withContext(Dispatchers.IO) { api.getServerInfo() }
            val dashboards = withContext(Dispatchers.IO) {
                api.listDashboards(credentials.instance.namespace, info.version)
            }
            if (isCurrent(requestId, id)) {
                state = state.copy(
                    version = info.version,
                    dashboards = dashboards,
                    listLoading = false,
                    listError = null,
                )
                val defaultUid = credentials.instance.defaultDashboardUid
                if (!force && defaultUid.isNotBlank() && dashboards.any { it.uid == defaultUid }) {
                    openDashboard(id, defaultUid)
                }
            }
        }
    }

    private var openedAt: Long? = null

    internal fun recordFirstVisible(uid: String?) {
        val started = openedAt ?: return
        if (uid != state.selectedUid || state.detail == null) return
        openedAt = null
        val elapsed = android.os.SystemClock.elapsedRealtime() - started
        android.util.Log.d("DashboardVisible", "panels=${state.panels.size} firstVisibleMs=$elapsed")
    }

    fun openDashboard(id: String, uid: String) {
        if (BuildConfig.DEBUG) openedAt = android.os.SystemClock.elapsedRealtime()
        startRequest(id) { credentials, api, requestId ->
            val sameDashboard = state.instanceId == id && state.selectedUid == uid
            if (state.instanceId != id) {
                state = DashboardUiState(instanceId = id, instanceName = credentials.instance.name)
            }
            state = state.copy(
                instanceName = credentials.instance.name,
                favorites = credentials.instance.favoriteDashboardUids,
                recents = credentials.instance.recentDashboardUids,
                selectedUid = uid,
                updatedAt = null,
                detail = null,
                panels = emptyList(),
                detailLoading = true,
                detailError = null,
                listError = null,
                variableSelections = state.variableSelections.takeIf { sameDashboard } ?: emptyMap(),
                variableOptions = state.variableOptions.takeIf { sameDashboard } ?: emptyMap(),
                variableErrors = emptyMap(),
                variablesLoading = emptySet(),
            )
            val version = ensureDashboards(credentials, api, requestId)
            val detail = withContext(Dispatchers.IO) {
                api.getDashboard(uid, credentials.instance.namespace, version)
            }
            if (!isCurrent(requestId, id)) return@startRequest
            repository.markRecent(id, uid)
            if (!isCurrent(requestId, id)) return@startRequest
            val recents = listOf(uid) + state.recents.filterNot { it == uid }
            val selections = state.variableSelections.ifEmpty { initialVariableSelections(detail.variables) }
            state = state.copy(
                detail = detail,
                collapsedRows = if (sameDashboard) state.collapsedRows else detail.panels.filter { it.collapsed }.map { it.id }.toSet(),
                detailLoading = false,
                recents = recents,
                variableSelections = selections,
                variableOptions = detail.variables.associate { definition ->
                    definition.name to (state.variableOptions[definition.name] ?: definition.options)
                },
                panels = detail.panels.map(::initialPanelState),
            )
            val to = System.currentTimeMillis()
            coroutineScope {
                val batch = PanelQueryBatch(this, api, to - state.timeRange.durationMillis, to)
                val loading = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    refreshVariables(api, requestId, id, affected = null, initial = true, to = to)
                }
                val deferred = state.variablesLoading
                queryPanels(api, requestId, id, to, affected = null, sharedBatch = batch)
                loading.join()
                if (deferred.isNotEmpty() && isCurrent(requestId, id)) {
                    queryPanels(api, requestId, id, to, affected = deferred, sharedBatch = batch)
                }
            }
        }
    }

    fun reset() {
        generation.next()
        cancelActive()
        state = DashboardUiState()
    }

    fun openStage4Dashboard(): String? = openDashboardReference(BuildConfig.STAGE4_DASHBOARD)

    fun openStage5Dashboard(): String? = openDashboardReference(BuildConfig.STAGE5_DASHBOARD)

    private fun openDashboardReference(reference: String): String? {
        val dashboard = findDashboardByReference(state.dashboards, reference)
        if (dashboard == null) {
            val message = "未找到测试看板：$reference"
            state = state.copy(
                listError = message,
                detailError = if (state.selectedUid == null) null else message,
            )
            return null
        }
        openDashboard(state.instanceId, dashboard.uid)
        return dashboard.uid
    }

    fun closeDetail() {
        generation.next()
        cancelActive()
        state = state.copy(
            detail = null,
            selectedUid = null,
            panels = emptyList(),
            detailLoading = false,
            detailError = null,
            variableSelections = emptyMap(),
            variableOptions = emptyMap(),
            variableErrors = emptyMap(),
            variablesLoading = emptySet(),
        )
    }

    fun refresh() {
        val uid = state.selectedUid ?: return
        if (state.detail == null) openDashboard(state.instanceId, uid)
        else refreshTimeWindow(automatic = true, manual = true)
    }

    suspend fun autoRefresh(uid: String) {
        if (activeJob?.isActive == true || state.detail?.uid != uid) return
        refreshTimeWindow(automatic = true)
        val request = activeJob ?: return
        try {
            request.join()
        } finally {
            if (activeJob === request && request.isActive) {
                generation.next()
                cancelActive()
                state = state.copy(variablesLoading = emptySet(), refreshing = false)
            }
        }
    }

    fun selectTimeRange(value: TimeRangeOption) {
        if (value == state.timeRange) return
        state = state.copy(timeRange = value)
        if (state.detail == null) return refresh()
        refreshTimeWindow(automatic = false)
    }

    private fun refreshTimeWindow(automatic: Boolean, manual: Boolean = false) {
        val instance = state.instanceId
        startRequest(instance) { credentials, api, requestId ->
            state = state.copy(refreshing = true, detailError = null)
            try {
                if (manual) {
                    val uid = state.selectedUid ?: return@startRequest
                    val updated = withContext(Dispatchers.IO) { api.getDashboard(uid, credentials.instance.namespace, state.version) }
                    if (!isCurrent(requestId, instance)) return@startRequest
                    state = state.copy(
                        detail = updated,
                        variableSelections = initialVariableSelections(updated.variables) + state.variableSelections,
                        variableOptions = updated.variables.associate { it.name to it.options },
                        variableErrors = emptyMap(),
                    )
                }
                val to = System.currentTimeMillis()
                val variables = state.detail?.variables.orEmpty()
                val affected = variables.filter { it.refresh == 2 }.flatMap { affectedVariableNames(variables, it.name) }.toSet()
                refreshVariables(api, requestId, instance, affected + state.variablesLoading, initial = manual, to = to)
                queryPanels(api, requestId, instance, to, affected = null, automatic = automatic)
            } finally {
                if (isCurrent(requestId, instance)) state = state.copy(refreshing = false)
            }
        }
    }

    fun updateSearch(value: String) {
        state = state.copy(search = value)
    }

    fun toggleFavorite(uid: String) {
        val id = state.instanceId
        viewModelScope.launch {
            repository.toggleFavorite(id, uid)
            state = state.copy(
                favorites = if (uid in state.favorites) state.favorites - uid else state.favorites + uid,
            )
        }
    }

    fun retryPanel(id: String) {
        val instance = state.instanceId
        val loading = state.variablesLoading
        startRequest(instance) { _, api, requestId ->
            val to = System.currentTimeMillis()
            if (loading.isNotEmpty()) refreshVariables(api, requestId, instance, loading, initial = false, to = to)
            queryPanels(api, requestId, instance, to, loading, id)
        }
    }

    fun toggleRow(id: String) {
        state = state.copy(
            collapsedRows = if (id in state.collapsedRows) state.collapsedRows - id else state.collapsedRows + id,
        )
    }

    fun selectVariable(name: String, values: List<String>) {
        val definition = state.detail?.variables?.find { it.name == name } ?: return
        val options = state.variableOptions[name].orEmpty()
        val selection = if (definition.multi && values.isEmpty()) {
            VariableSelection(emptyList())
        } else {
            validateVariableSelection(definition, VariableSelection(values), options)
        }
        applyVariableSelection(name, selection)
    }

    fun selectTextVariable(name: String, value: String) {
        applyVariableSelection(name, VariableSelection(listOf(value), listOf(value)))
    }

    fun selectAll(name: String, selected: Boolean) {
        val definition = state.detail?.variables?.find { it.name == name } ?: return
        val selection = if (selected) {
            VariableSelection(emptyList(), listOf("All"), allSelected = true)
        } else {
            VariableSelection(definition.currentValues, definition.currentTexts)
        }
        applyVariableSelection(name, validateVariableSelection(
            definition,
            selection,
            state.variableOptions[name].orEmpty(),
        ))
    }

    fun restoreVariableDefault(name: String) {
        val definition = state.detail?.variables?.find { it.name == name } ?: return
        applyVariableSelection(
            name,
            VariableSelection(
                definition.currentValues,
                definition.currentTexts,
                definition.allSelected,
            ),
        )
    }

    fun retryVariable(name: String) {
        val affected = state.detail?.variables?.let { affectedVariableNames(it, name) + state.variablesLoading } ?: return
        startRequest(state.instanceId) { _, api, requestId ->
            val to = System.currentTimeMillis()
            refreshVariables(api, requestId, state.instanceId, affected, initial = false, to = to)
            queryPanels(api, requestId, state.instanceId, to, affected)
        }
    }

    private fun applyVariableSelection(name: String, selection: VariableSelection) {
        val detail = state.detail ?: return
        val definition = detail.variables.firstOrNull { it.name == name } ?: return
        val next = if (definition.kind == com.example.grafana_native.domain.VariableKind.QUERY) {
            if (name in state.variablesLoading || name in state.variableErrors) return
            if (selection.values.isEmpty() && !selection.allSelected) selection
            else validateVariableSelection(definition, selection, state.variableOptions[name].orEmpty())
        } else selection
        if (state.variableSelections[name] == next) return
        state = state.copy(
            variableSelections = state.variableSelections + (name to next),
            variableErrors = state.variableErrors - name,
        )
        val affected = affectedVariableNames(detail.variables, name) + state.variablesLoading
        startRequest(state.instanceId) { _, api, requestId ->
            val to = System.currentTimeMillis()
            refreshVariables(api, requestId, state.instanceId, affected - name, initial = false, to = to)
            queryPanels(api, requestId, state.instanceId, to, affected)
        }
    }

    private suspend fun ensureDashboards(
        credentials: InstanceCredentials,
        api: GrafanaApiClient,
        requestId: Long,
    ): String {
        if (state.dashboards.isNotEmpty() && state.version.isNotBlank()) return state.version
        val info = withContext(Dispatchers.IO) { api.getServerInfo() }
        val dashboards = withContext(Dispatchers.IO) {
            api.listDashboards(credentials.instance.namespace, info.version)
        }
        if (isCurrent(requestId, credentials.instance.id)) {
            state = state.copy(version = info.version, dashboards = dashboards, listLoading = false)
        }
        return info.version
    }

    private suspend fun refreshVariables(
        api: GrafanaApiClient,
        requestId: Long,
        instanceId: String,
        affected: Set<String>?,
        initial: Boolean,
        to: Long,
    ) {
        val definitions = state.detail?.variables.orEmpty()
        val graph = buildVariableGraph(definitions)
        if (graph.missing.isNotEmpty() || graph.cyclic.isNotEmpty()) {
            state = state.copy(
                variableErrors = state.variableErrors +
                    graph.missing.associateWith { "缺少引用" } +
                    graph.cyclic.associateWith { "检测到循环依赖" },
            )
        }
        val pending = definitions.filter { definition ->
            definition.kind == com.example.grafana_native.domain.VariableKind.QUERY &&
                (initial || affected?.contains(definition.name) == true)
        }
        if (pending.isEmpty()) return
        state = state.copy(variablesLoading = state.variablesLoading + pending.map { it.name })
        try {
            graph.order.forEach { name ->
                val definition = definitions.find { it.name == name } ?: return@forEach
                if (name !in pending.map { it.name }) return@forEach
                if (!isCurrent(requestId, instanceId)) return
                try {
                    require(definition.datasourceType == null || definition.datasourceType in setOf("prometheus", "loki")) {
                        "不支持的变量数据源 ${definition.datasourceType}"
                    }
                    val parents = findVariableNames(definition.effectiveQuery)
                    require(parents.none { it in state.variableErrors }) { "上游变量不可用" }
                    val query = interpolateTemplate(
                        definition.effectiveQuery,
                        definitions.withOptions(state.variableOptions),
                        state.variableSelections,
                        state.timeRange.durationMillis,
                        promql = true,
                    )
                    val dataSource = DataSourceSummary(
                        resolveDataSourceUid(definition.datasourceUid, api, definition.datasourceType ?: "prometheus"),
                        "",
                        definition.datasourceType ?: "prometheus",
                    )
                    val values = withContext(Dispatchers.IO) {
                        api.listVariableValues(
                            dataSource,
                            query,
                            to - state.timeRange.durationMillis,
                            to,
                            definition.regex,
                            definition.sort,
                        )
                    }
                    val current = state.variableSelections[name] ?: VariableSelection(emptyList())
                    require(values.isNotEmpty() || definition.hasCustomAll(current)) { "变量没有可用选项" }
                    val options = values.map { VariableOption(it, it) }
                    val selection = validateVariableSelection(definition, current, options)
                    if (isCurrent(requestId, instanceId)) {
                        state = state.copy(
                            variableOptions = state.variableOptions + (name to options),
                            variableSelections = state.variableSelections + (name to selection),
                            variableErrors = state.variableErrors - name,
                        )
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    if (isCurrent(requestId, instanceId)) {
                        state = state.copy(
                            variableOptions = state.variableOptions + (name to emptyList()),
                            variableErrors = state.variableErrors + (name to friendlyError(exception)),
                        )
                    }
                }
            }
        } finally {
            if (isCurrent(requestId, instanceId)) {
                state = state.copy(variablesLoading = state.variablesLoading - pending.map { it.name }.toSet())
            }
        }
    }

    private fun selectionsFor(panel: PanelSummary): Map<String, VariableSelection> {
        val name = panel.repeatVariable ?: return state.variableSelections
        val option = panel.repeatedOption ?: return state.variableSelections
        return state.variableSelections + (name to VariableSelection(listOf(option.value), listOf(option.text)))
    }

    private fun initialPanelState(panel: PanelSummary): PanelUiState {
        val visibleTargets = panel.targets.filterNot { it.hidden }
        val variables = visibleTargets.flatMap { it.unresolvedVariables() + findVariableNames(it.legendFormat) }.distinct()
        val failedVariables = variables.filter { it in state.variableErrors }
        val emptyVariables = variables.filter { name ->
            state.variableOptions.containsKey(name) &&
                state.variableOptions[name].orEmpty().isEmpty() &&
                state.variableSelections[name]?.values.orEmpty().isEmpty() &&
                state.detail?.variables?.find { it.name == name }?.hasCustomAll(state.variableSelections[name]) != true
        }
        val unsupported = visibleTargets.mapNotNull { it.datasourceType }.firstOrNull { it !in setOf("prometheus", "loki") }
        val (status, detail) = when {
            panel.type == "row" -> PanelStatus.SKIPPED to "行分组"
            unsupported != null -> PanelStatus.SKIPPED to "暂不支持数据源 $unsupported（面板类型 ${panel.type}）"
            panel.type !in setOf("stat", "table", "timeseries", "gauge", "barchart", "piechart", "logs", "geomap", "state-timeline") ->
                PanelStatus.SKIPPED to "暂不支持面板类型 ${panel.type}"
            panel.targets.isEmpty() -> PanelStatus.SKIPPED to "无可用查询"
            visibleTargets.isEmpty() -> PanelStatus.SKIPPED to "查询已隐藏"
            failedVariables.isNotEmpty() -> PanelStatus.SKIPPED to
                "变量选项不可用：${failedVariables.joinToString()}"
            variables.any { it in state.variablesLoading } -> PanelStatus.SKIPPED to "变量选项加载中"
            emptyVariables.isNotEmpty() -> PanelStatus.SKIPPED to
                "变量无可用选项：${emptyVariables.joinToString()}"
            else -> PanelStatus.WAITING to "等待查询"
        }
        val title = try {
            interpolateTemplate(
                panel.title,
                state.detail?.variables.orEmpty().withOptions(state.variableOptions),
                selectionsFor(panel),
                state.timeRange.durationMillis,
            )
        } catch (_: IllegalArgumentException) {
            panel.title
        }
        return PanelUiState(panel, status, detail, displayTitle = title)
    }

    private suspend fun queryPanels(
        api: GrafanaApiClient,
        requestId: Long,
        instanceId: String,
        to: Long,
        affected: Set<String>?,
        retryId: String? = null,
        automatic: Boolean = false,
        sharedBatch: PanelQueryBatch? = null,
    ) {
        if (!isCurrent(requestId, instanceId)) return
        val allPanels = state.expandRepeats()
        val unfinished = state.panels.filter { it.status == PanelStatus.RUNNING || it.status == PanelStatus.WAITING }
            .map { it.panel.id }.toSet()
        val selectedIds = allPanels.filter { panel ->
            panel.id in unfinished || panel.id == retryId || affected == null || panel.repeatVariable in affected || panel.targets.any { target ->
                target.unresolvedVariables().any { it in affected } || findVariableNames(target.legendFormat).any { it in affected }
            }
        }.map { it.id }.toSet()
        if (BuildConfig.DEBUG) android.util.Log.d("DashboardQueries", "batch=$requestId affected=$affected unfinished=$unfinished panels=$selectedIds")
        val previous = state.panels.associateBy { it.panel.id }
        val pending = allPanels.map { panel ->
            val old = previous[panel.id]
            when {
                panel.id in selectedIds || old == null -> initialPanelState(panel)
                affected != null && findVariableNames(panel.title).any { it in affected } ->
                    old.copy(displayTitle = initialPanelState(panel).displayTitle)
                else -> old
            }
        }
        state = state.copy(panels = pending.map { item ->
            val old = previous[item.panel.id]
            if (automatic && item.status == PanelStatus.WAITING && old != null && old.panel == item.panel) {
                old.copy(displayTitle = item.displayTitle)
            } else item
        })
        val semaphore = Semaphore(if (state.variablesLoading.isEmpty()) 3 else 2)
        val ordered = queryOrder(pending, state.collapsedRows, visiblePanelIds)
        coroutineScope {
            val batch = sharedBatch ?: PanelQueryBatch(this, api, to - state.timeRange.durationMillis, to)
            ordered.filter { it.status == PanelStatus.WAITING && it.panel.id in selectedIds }.forEach { panelState ->
                launch {
                    semaphore.withPermit {
                        if (!isCurrent(requestId, instanceId)) return@withPermit
                        if (!automatic) updatePanel(panelState.panel.id, PanelStatus.RUNNING, "正在查询")
                        try {
                            val results = mutableListOf<QuerySummary>()
                            panelState.panel.targets.filterNot { it.hidden }.forEach { target ->
                                val definitions = state.detail?.variables.orEmpty().withOptions(state.variableOptions)
                                val expression = interpolateTemplate(
                                    target.expression,
                                    definitions,
                                    selectionsFor(panelState.panel),
                                    state.timeRange.durationMillis,
                                    promql = true,
                                )
                                require(expression.isNotBlank()) { "查询 ${target.refId} 缺少表达式" }
                                require(!target.datasourceType.isNullOrBlank() && !target.datasourceUid.isNullOrBlank()) {
                                    "查询 ${target.refId} 缺少数据源"
                                }
                                val dataSource = DataSourceSummary(
                                    resolveDataSourceUid(target.datasourceUid, api, target.datasourceType),
                                    "",
                                    target.datasourceType,
                                )
                                val result = batch.query(dataSource, expression, target.instant, target.refId, target.format,
                                    target.maxLines, target.direction)
                                if (target.legendFormat.isNotBlank()) {
                                    val legend = interpolateTemplate(
                                        target.legendFormat,
                                        definitions,
                                        selectionsFor(panelState.panel),
                                        state.timeRange.durationMillis,
                                    )
                                    results += result.map { summary ->
                                        summary.copy(series = summary.series.map { it.withLegend(legend) })
                                    }
                                } else {
                                    results += result
                                }
                            }
                            if (panelState.panel.type == "stat" && panelState.panel.tableConfig.operations.isNotEmpty()) {
                                val transformed = com.example.grafana_native.renderer.evaluateTables(results, panelState.panel.tableConfig)
                                require(transformed.error == null) { transformed.error.orEmpty() }
                                results.replaceAll { summary ->
                                    val fields = transformed.tables.filter { it.refId == summary.refId }.flatMap { it.fields }
                                    summary.copy(series = fields.filter { it.type == "number" }.map { field ->
                                        com.example.grafana_native.domain.NumericSeries(summary.refId, field.name,
                                            field.values.map { (it as? com.example.grafana_native.domain.NumberCell)?.value })
                                    })
                                }
                            }
                            val status = if (results.isEmpty() || results.all { it.pointCount == 0 }) {
                                PanelStatus.EMPTY
                            } else {
                                PanelStatus.SUCCESS
                            }
                            updatePanelIfCurrent(
                                requestId,
                                instanceId,
                                panelState.panel.id,
                                status,
                                formatQuerySummaries(results),
                                results,
                            )
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            updatePanelIfCurrent(
                                requestId,
                                instanceId,
                                panelState.panel.id,
                                PanelStatus.ERROR,
                                friendlyError(exception),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun resolveDataSourceUid(uid: String?, api: GrafanaApiClient, type: String): String {
        val value = uid.orEmpty()
        val definitions = state.detail?.variables.orEmpty()
        val importParameter = findVariableNames(value).firstOrNull { name ->
            definitions.none { it.name == name }
        }
        if (importParameter != null) {
            val candidates = availableDataSources(api).filter { it.type == type }
            if (candidates.size != 1) {
                throw IllegalArgumentException("数据源导入参数未绑定：$importParameter")
            }
            return candidates.single().uid
        }
        return interpolateTemplate(value, definitions, state.variableSelections, state.timeRange.durationMillis)
            .ifBlank { throw IllegalArgumentException("缺少数据源 UID") }
    }

    private suspend fun availableDataSources(api: GrafanaApiClient): List<DataSourceSummary> = dataSourceLock.withLock {
        state.dataSources.ifEmpty {
            val sources = withContext(Dispatchers.IO) { api.listDataSources() }
            state = state.copy(dataSources = sources)
            sources
        }
    }

    private fun updatePanel(
        id: String,
        status: PanelStatus,
        detail: String,
        results: List<QuerySummary> = emptyList(),
    ) {
        state = state.copy(
            panels = state.panels.map {
                if (it.panel.id == id) it.copy(status = status, detail = detail, results = results) else it
            },
        )
    }

    private fun updatePanelIfCurrent(
        requestId: Long,
        instanceId: String,
        panelId: String,
        status: PanelStatus,
        detail: String,
        results: List<QuerySummary> = emptyList(),
    ) {
        if (isCurrent(requestId, instanceId)) {
            updatePanel(panelId, status, detail, results)
            val end = results.firstOrNull()?.toMillis
            if (status == PanelStatus.SUCCESS && end != state.updatedAt) state = state.copy(updatedAt = end)
        }
    }

    private fun startRequest(
        instanceId: String,
        block: suspend (InstanceCredentials, GrafanaApiClient, Long) -> Unit,
    ) {
        val requestId = generation.next()
        cancelActive()
        if (state.refreshing) state = state.copy(refreshing = false)
        if (state.instanceId != instanceId) state = DashboardUiState(instanceId = instanceId)
        val started = android.os.SystemClock.elapsedRealtime()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val base = clientFactory()
        val client = if (BuildConfig.DEBUG) base.newBuilder().addInterceptor { chain ->
            calls.incrementAndGet()
            chain.proceed(chain.request())
        }.build() else base
        activeClient = client
        activeJob = viewModelScope.launch {
            try {
                val credentials = withContext(Dispatchers.IO) { repository.credentials(instanceId) }
                if (!isCurrent(requestId, instanceId)) return@launch
                block(credentials, GrafanaApiClient(credentials.instance.baseUrl, credentials.token, client), requestId)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (isCurrent(requestId, instanceId)) {
                    state = if (state.selectedUid == null) {
                        state.copy(listLoading = false, listError = friendlyError(exception))
                    } else {
                        state.copy(detailLoading = false, detailError = friendlyError(exception))
                    }
                }
            }
        }
        activeJob?.invokeOnCompletion { cause ->
            if (BuildConfig.DEBUG) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - started
                android.util.Log.d("DashboardTiming", "batch=$requestId calls=${calls.get()} cancelled=${cause is CancellationException} elapsedMs=$elapsed")
            }
            client.closeAsync()
            if (activeClient === client) activeClient = null
        }
    }

    private fun isCurrent(requestId: Long, instanceId: String): Boolean =
        generation.isCurrent(requestId) && state.instanceId == instanceId

    private fun cancelActive() {
        activeJob?.cancel()
        activeClient?.closeAsync()
    }

    override fun onCleared() {
        generation.next()
        cancelActive()
    }
}

internal fun findDashboardByReference(
    dashboards: List<DashboardSummary>,
    reference: String,
): DashboardSummary? = dashboards.firstOrNull { it.uid == reference || it.title == reference }
