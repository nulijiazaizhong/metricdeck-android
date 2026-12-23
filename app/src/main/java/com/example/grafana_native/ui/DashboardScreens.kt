package com.example.grafana_native.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import com.example.grafana_native.BuildConfig
import com.example.grafana_native.domain.DashboardSummary
import com.example.grafana_native.renderer.*

@Composable
private fun DebugMenu(onOpenLab: () -> Unit, onOpenStage5: () -> Unit) {
    if (!BuildConfig.DEBUG) return
    var open by remember { mutableStateOf(false) }
    Box {
        Action(Mark.More, "测试看板") { open = true }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("打开阶段 4 测试看板") }, onClick = { open = false; onOpenLab() })
            DropdownMenuItem(text = { Text("打开阶段 5 变量看板") }, onClick = { open = false; onOpenStage5() })
        }
    }
}

@Composable
fun DashboardListScreen(viewModel: DashboardViewModel, onBack: () -> Unit, onOpen: (String) -> Unit,
                        onOpenLab: () -> Unit, onOpenStage5: () -> Unit) {
    val state = viewModel.state
    var tab by rememberSaveable(state.instanceId) { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val filtered = state.dashboards.filter { it.title.contains(state.search.trim(), ignoreCase = true) }
    val shown = when (tab) {
        1 -> filtered.filter { it.uid in state.favorites }
        2 -> state.recents.mapNotNull { uid -> filtered.find { it.uid == uid } }
        else -> filtered
    }
    val groups = shown.groupBy { if (tab == 2) "" else it.folderTitle ?: it.folderUid ?: "未分组" }
    val refresh = { viewModel.loadInstance(state.instanceId, force = true) }
    Scaffold(containerColor = colors.surface) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Header("看板", listOf(state.instanceName, state.version.takeIf { it.isNotBlank() }?.let { "Grafana $it" })
                .filterNotNull().joinToString(" · "), onBack) {
                Action(Mark.Refresh, "刷新看板列表", !state.listLoading, onClick = refresh)
                DebugMenu(onOpenLab, onOpenStage5)
            }
            OutlinedTextField(state.search, viewModel::updateSearch, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, shape = MaterialTheme.shapes.medium, placeholder = { Text("搜索看板") },
                leadingIcon = { Glyph(Mark.Search) }, trailingIcon = {
                    if (state.search.isNotEmpty()) Action(Mark.Close, "清除搜索") { viewModel.updateSearch("") }
                }, colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = colors.background, unfocusedBorderColor = colors.outlineVariant))
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .background(colors.background, RoundedCornerShape(16.dp)).padding(4.dp)) {
                val slot = maxWidth / 3
                val offset by animateDpAsState(slot * tab, tween(240, easing = FastOutSlowInEasing), label = "分类")
                Box(Modifier.matchParentSize()) {
                    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(offset.roundToPx(), 0) }
                        .width(slot).fillMaxHeight().background(colors.primary, RoundedCornerShape(12.dp)))
                }
                Row {
                    listOf("全部", "收藏", "最近访问").forEachIndexed { index, label ->
                        val selected = tab == index
                        val ink by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant, tween(180), label = "标签")
                        Box(Modifier.weight(1f).selectable(selected, role = Role.Tab) { tab = index }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            Text(label, color = ink, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            if (state.listLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            Reveal(tab, tab, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    state.listError?.let { item { Failure(it, refresh) } }
                    if (!state.listLoading && state.listError == null && shown.isEmpty()) item {
                        Text(when {
                            state.search.isNotBlank() -> "没有匹配的看板"
                            tab == 1 -> "点看板右侧的星标，即可收藏"
                            tab == 2 -> "最近打开的看板会显示在这里"
                            else -> "当前实例没有可读的看板"
                        }, Modifier.padding(24.dp), color = colors.onSurfaceVariant)
                    }
                    groups.forEach { (folder, dashboards) ->
                        if (folder.isNotBlank()) item {
                            Text("$folder  ·  ${dashboards.size}", Modifier.fillMaxWidth().padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                        items(dashboards, key = { it.uid }) { dashboard ->
                            DashboardRow(dashboard, dashboard.uid in state.favorites, onOpen, viewModel::toggleFavorite)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardRow(dashboard: DashboardSummary, favorite: Boolean, onOpen: (String) -> Unit, onFavorite: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { onOpen(dashboard.uid) }.heightIn(min = 68.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(Mark.Grid, colors.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(dashboard.title, style = MaterialTheme.typography.titleMedium)
            dashboard.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Action(Mark.Star, if (favorite) "取消收藏" else "收藏看板", active = favorite) { onFavorite(dashboard.uid) }
    }
    HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.outlineVariant)
}

@Composable
private fun Failure(message: String, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = retry) { Text("重试") }
    }
}

@Composable
internal fun Tool(label: String, icon: Mark, active: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(if (active) colors.primaryContainer else colors.background, tween(180), label = "筛选状态")
    TextButton(onClick = onClick, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 10.dp),
        modifier = Modifier.padding(end = 6.dp).heightIn(min = 40.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = tint, contentColor = if (active) colors.onPrimaryContainer else colors.onSurface)) {
        Glyph(icon, size = 17)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun DashboardDetailScreen(viewModel: DashboardViewModel, onBack: () -> Unit, onSwitch: (String) -> Unit,
                          onOpenLab: () -> Unit, onOpenStage5: () -> Unit) {
    val state = viewModel.state
    val window = LocalWindowInfo.current
    val width = with(LocalDensity.current) { window.containerSize.width.toDp() / fontScale.coerceAtLeast(1f) }
    val wide = width >= 600.dp
    val lifecycle = (LocalContext.current as LifecycleOwner).lifecycle
    var refreshChoice by rememberSaveable(state.instanceId, state.selectedUid) { mutableStateOf<String?>(null) }
    var showRefresh by remember { mutableStateOf(false) }
    val interval = refreshChoice ?: state.detail?.refresh.orEmpty()
    val millis = refreshMillis(interval)
    val uid = state.detail?.uid
    if (uid != null && millis != null) DashboardRefresh(lifecycle, uid, millis) { viewModel.autoRefresh(uid) }
    var showDashboards by remember { mutableStateOf(false) }
    var showTimeRanges by remember { mutableStateOf(false) }
    val list = key(state.instanceId, state.selectedUid) { rememberLazyListState() }
    LaunchedEffect(list, uid, wide) {
        snapshotFlow {
            list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
                .filter { it.startsWith("panel:") }.flatMap { it.removePrefix("panel:").split(',') }.toSet()
        }.collect { viewModel.visiblePanelIds = it }
    }
    val colors = MaterialTheme.colorScheme
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Surface {
                Column {
                    Box {
                        val time = remember(state.updatedAt) { state.updatedAt?.let {
                            java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(java.time.ZoneId.systemDefault())
                                .format(java.time.Instant.ofEpochMilli(it))
                        } }
                        val subtitle = when {
                            state.refreshing -> "${state.instanceName} · 正在更新"
                            time != null -> "${state.instanceName} · 更新于 $time"
                            else -> state.instanceName
                        }
                        Header(state.detail?.title ?: "看板详情", subtitle, onBack, { showDashboards = true }) {
                            Action(Mark.Refresh, "手动刷新", !state.detailLoading && !state.refreshing, onClick = viewModel::refresh)
                            DebugMenu(onOpenLab, onOpenStage5)
                        }
                        DropdownMenu(showDashboards, { showDashboards = false }, Modifier.widthIn(max = 360.dp)) {
                            state.dashboards.forEach { dashboard ->
                                DropdownMenuItem(text = { Text(dashboard.title) }, trailingIcon = {
                                    if (dashboard.uid == uid) Glyph(Mark.Check, colors.primary)
                                }, onClick = {
                                    showDashboards = false
                                    if (dashboard.uid != state.selectedUid) onSwitch(dashboard.uid)
                                })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Tool(state.timeRange.label, Mark.Clock) { showTimeRanges = true }
                            DropdownMenu(showTimeRanges, { showTimeRanges = false }) {
                                TimeRangeOption.entries.forEach { range ->
                                    DropdownMenuItem(text = { Text(range.label) }, trailingIcon = {
                                        if (range == state.timeRange) Glyph(Mark.Check, colors.primary)
                                    }, onClick = { showTimeRanges = false; viewModel.selectTimeRange(range) })
                                }
                            }
                        }
                        Box {
                            Tool("自动 · ${if (millis == null) "关" else interval}", Mark.Auto, millis != null) { showRefresh = true }
                            DropdownMenu(showRefresh, { showRefresh = false }) {
                                listOf(null, "", "5s", "10s", "30s", "1m", "5m").forEach { choice ->
                                    DropdownMenuItem(text = { Text(when (choice) { null -> "跟随看板"; "" -> "关闭"; else -> choice }) },
                                        trailingIcon = { if (choice == refreshChoice) Glyph(Mark.Check, colors.primary) },
                                        onClick = { refreshChoice = choice; showRefresh = false })
                                }
                            }
                        }
                        VariableControls(viewModel)
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp)) {
                        if (state.detailLoading || state.refreshing) LinearProgressIndicator(Modifier.fillMaxSize())
                    }
                }
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.detailError?.let { item { Failure(it, viewModel::refresh) } }
                if (state.detail != null) {
                    if (state.panels.isEmpty()) item { Text("此看板没有面板") }
                    panelGrid(state, width, viewModel)
                }
            }
        }
    }
}

@Composable
internal fun PanelCard(panel: PanelUiState, onRetry: () -> Unit, onRowClick: () -> Unit, collapsed: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (panel.panel.type == "row") {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (collapsed) "展开" else "收起", onClick = onRowClick)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (collapsed) Mark.Right else Mark.Down, colors.primary)
            Text(panel.displayTitle, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
        }
        return
    }
    var details by rememberSaveable(panel.panel.id) { mutableStateOf(false) }
    val status = when (panel.status) {
        PanelStatus.WAITING -> "等待"
        PanelStatus.RUNNING -> "加载中"
        PanelStatus.SUCCESS -> "成功"
        PanelStatus.EMPTY -> "空数据"
        PanelStatus.SKIPPED -> "未查询"
        PanelStatus.ERROR -> "失败"
    }
    val stat = panel.panel.type == "stat"
    val turn by animateFloatAsState(if (details) 180f else 0f, tween(200), label = "详情")
    val surface by animateColorAsState(if (details) colors.surfaceContainerHigh else colors.surface, tween(200), label = "面板底色")
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = surface) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { details = !details }, verticalAlignment = Alignment.CenterVertically) {
                Text(panel.displayTitle, Modifier.weight(1f).padding(vertical = 10.dp),
                    color = if (stat) colors.onSurfaceVariant else colors.onSurface,
                    style = if (stat) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
                Box(Modifier.semantics { contentDescription = "面板详情 · ${panel.panel.type} · $status" }.graphicsLayer { rotationZ = turn }) {
                    Glyph(Mark.Down, if (details) colors.primary else colors.outline, 16)
                }
            }
            when (panel.status) {
                PanelStatus.SUCCESS -> when (panel.panel.type) {
                    "logs" -> LogsPanel(panel.results, panel.panel.targets.firstOrNull()?.direction == "forward")
                    "state-timeline" -> StateTimelinePanel(panel.results, panel.panel)
                    "geomap" -> GeoMapPanel(panel.results, panel.panel)
                    "stat" -> StatPanel(panel.results, panel.panel.statConfig)
                    "timeseries" -> TimeSeriesPanel(panel.results, panel.panel.statConfig)
                    "gauge" -> GaugePanel(panel.results, panel.panel.statConfig)
                    "table" -> TablePanel(panel.results, panel.panel.tableConfig, panel.panel.statConfig)
                    "barchart" -> BarChartPanel(panel.results, panel.panel.statConfig, panel.panel.barStacking)
                    "piechart" -> PiePanel(panel.results, panel.panel.statConfig)
                }
                PanelStatus.ERROR -> Failure(panel.detail, onRetry)
                PanelStatus.EMPTY -> Text("所选时间范围内暂无数据", color = colors.onSurfaceVariant)
                PanelStatus.SKIPPED -> Text(panel.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                else -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            AnimatedVisibility(details, enter = fadeIn(tween(180)) + expandVertically(tween(230)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(180))) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(Modifier.padding(top = 12.dp), color = colors.outlineVariant)
                    Text("${panel.panel.type} · $status", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    panel.panel.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (panel.status == PanelStatus.SUCCESS || panel.status == PanelStatus.EMPTY) {
                        Text(panel.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
