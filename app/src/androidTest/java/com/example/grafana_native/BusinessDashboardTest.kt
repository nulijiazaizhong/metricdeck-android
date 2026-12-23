package com.example.grafana_native

import android.app.Application
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.data.remote.closeAsync
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.domain.OrganizeConfig
import com.example.grafana_native.domain.VariableKind
import com.example.grafana_native.domain.DataSourceSummary
import com.example.grafana_native.domain.interpolateTemplate
import com.example.grafana_native.domain.withOptions
import com.example.grafana_native.domain.displayName
import com.example.grafana_native.renderer.evaluateStat
import com.example.grafana_native.renderer.evaluateTables
import com.example.grafana_native.renderer.logLines
import com.example.grafana_native.ui.DashboardUiState
import com.example.grafana_native.ui.DashboardViewModel
import com.example.grafana_native.ui.PanelStatus
import com.example.grafana_native.ui.expandRepeats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class BusinessDashboardTest {
    @Test
    fun inspectConfiguredDashboard() = runBlocking {
        val title = InstrumentationRegistry.getArguments().getString("dashboardTitle")
        assumeTrue(!title.isNullOrBlank())
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repository = InstanceRepository(app)
        val id = requireNotNull(repository.defaultInstanceId.first())
        val credentials = repository.credentials(id)
        val client = GrafanaApiClient.defaultHttpClient()
        val vm = DashboardViewModel(app)
        suspend fun settled(previous: DashboardUiState? = null): DashboardUiState = withTimeout(90000) {
            var current: DashboardUiState
            do {
                delay(100)
                current = withContext(Dispatchers.Main) { vm.state }
                check(current.detailError == null) { "Dashboard load failed" }
            } while (current.detail == null || current.variablesLoading.isNotEmpty() || current.panels.any {
                it.status == PanelStatus.RUNNING || it.status == PanelStatus.WAITING
            } || previous != null && current.panels.zip(previous.panels).none { (new, old) -> new.results !== old.results })
            current
        }
        try {
            val api = GrafanaApiClient(credentials.instance.baseUrl, credentials.token, client)
            val version = api.getServerInfo().version
            val dashboard = api.listDashboards(credentials.instance.namespace, version).single {
                it.title.filterNot(Char::isWhitespace) == title!!.filterNot(Char::isWhitespace)
            }
            withContext(Dispatchers.Main) { vm.openDashboard(id, dashboard.uid) }
            val result = settled()
            val detail = requireNotNull(result.detail)
            val targets = detail.panels.flatMap { it.targets }.filterNot { it.hidden }
            val panels = result.panels.filter { it.panel.type != "row" }
            Log.i("BusinessCheck", "version=$version sources=${targets.groupingBy { it.datasourceType }.eachCount()} panels=${panels.size}")
            Log.i("BusinessCheck", "states=${panels.groupingBy { it.status }.eachCount()} types=${panels.groupingBy { it.panel.type }.eachCount()}")
            for (variable in detail.variables.filter { it.kind == VariableKind.QUERY }) {
                val name = variable.name
                Log.i("BusinessCheck", "variable=$name options=${result.variableOptions[name].orEmpty().size} error=${name in result.variableErrors}")
                if (name == "country" && variable.datasourceType == "prometheus") {
                    val source = api.listDataSources().singleOrNull { it.uid == variable.datasourceUid && it.type == "prometheus" } ?: continue
                    val to = System.currentTimeMillis()
                    val raw = api.listVariableValues(source, variable.effectiveQuery, to - result.timeRange.durationMillis, to)
                    Log.i("BusinessCheck", "countryRawCount=${raw.size} nonEmpty=${raw.count { it.isNotBlank() }}")
                }
            }
            assertEquals(result.expandRepeats().size, result.panels.size)
            assertTrue(result.variableErrors.isEmpty())
            val supported = panels.filter { it.panel.type in setOf("stat", "table", "timeseries", "gauge", "barchart", "piechart", "logs", "state-timeline", "geomap") }
            assertTrue("No usable panels", supported.any { it.status == PanelStatus.SUCCESS })
            val blocked = supported.filter { it.status == PanelStatus.ERROR || it.status == PanelStatus.SKIPPED }
            assertTrue("Blocked panel IDs ${blocked.map { it.panel.id }}", blocked.isEmpty())
            for (item in supported.filter { it.status == PanelStatus.SUCCESS }) {
                val panel = item.panel
                when (panel.type) {
                    "geomap" -> {
                        val map = com.example.grafana_native.renderer.geoPoints(item.results, panel)
                        val view = panel.geo.view
                        val camera = com.example.grafana_native.renderer.mapViewport(map.points, view, 355.0, 215.0)
                        val visible = map.points.count { camera.x(it.lon) in 0.0..355.0 && camera.y(it.lat) in 0.0..215.0 }
                        Log.i("BusinessCheck", "geo points=${map.points.size} skipped=${map.invalid} configuredVisible=$visible")
                        assertTrue("Map ${panel.id}", map.points.isNotEmpty() && map.error == null)
                    }
                    "state-timeline" -> {
                        val timeline = com.example.grafana_native.renderer.timeline(item.results, panel)
                        Log.i("BusinessCheck", "timeline rows=${timeline.rows.size} intervals=${timeline.rows.sumOf { it.spans.size }}")
                        assertTrue("Timeline ${panel.id}", timeline.rows.isNotEmpty() && timeline.rows.all { it.spans.isNotEmpty() })
                    }
                    "logs" -> assertTrue("Log lines", logLines(item.results, false).isNotEmpty())
                    "stat" -> {
                        val values = evaluateStat(item.results, panel.statConfig)
                        assertTrue("Stat ${panel.id}", values.isNotEmpty() && values.all { it.error == null })
                        panel.repeatedOption?.let { option ->
                            assertTrue(item.results.flatMap { it.series }.all { series ->
                                series.labels[panel.repeatVariable]?.let { it == option.value } ?: true
                            })
                        }
                    }
                    "timeseries" -> {
                        val series = item.results.flatMap { it.series }
                        assertTrue("Series ${panel.id}", series.any {
                            it.timestamps.size == it.values.size && it.values.any { v -> v?.isFinite() == true }
                        })
                        assertTrue("Legend ${panel.id}", series.all {
                            val legend = it.displayName()
                            !legend.contains("{{") && it.labels.keys.none { key -> legend.contains("$key=") }
                        })
                    }
                    "table" -> {
                        val tables = evaluateTables(item.results, panel.tableConfig)
                        assertTrue("Table ${panel.id}", tables.error == null && tables.tables.isNotEmpty())
                        val frames = item.results.flatMap { it.frames }
                        val organize = panel.tableConfig.operations.filterIsInstance<OrganizeConfig>().lastOrNull()
                        if (organize != null) {
                            val keys = organize.order.keys + organize.rename.keys
                            val expected = frames.map { "Value #${it.refId}" }.filter { it in keys && it !in organize.exclude }
                            if (expected.size > 1) assertTrue(expected.all { name ->
                                tables.tables.single().fields.any { it.name == (organize.rename[name] ?: name) }
                            })
                        }
                        Log.i("BusinessCheck", "table=${panel.id} rows=${tables.tables.sumOf { it.fields.firstOrNull()?.values?.size ?: 0 }} columns=${tables.tables.firstOrNull()?.fields?.size}")
                    }
                }
            }
            val emptyLog = panels.firstOrNull { it.panel.type == "logs" && it.status == PanelStatus.EMPTY }
            if (emptyLog != null && InstrumentationRegistry.getArguments().getString("probeLogs") == "true") {
                val target = emptyLog.panel.targets.first { !it.hidden }
                val range = 6 * 3600000L
                val to = System.currentTimeMillis()
                val expression = interpolateTemplate(target.expression, detail.variables.withOptions(result.variableOptions),
                    result.variableSelections, range, promql = true)
                val data = api.queryDataSource(DataSourceSummary(requireNotNull(target.datasourceUid), "", "loki"),
                    expression, to - range, to, false, target.refId, target.format, limit = 20)
                val lines = logLines(data, false)
                Log.i("BusinessCheck", "sixHourLogPoints=${data.sumOf { it.pointCount }} lines=${lines.size}")
                assertEquals(data.sumOf { it.pointCount }, lines.size)
            }
            val key = if (targets.all { it.datasourceType == "loki" }) "node" else "region"
            val option = result.variableOptions[key]?.firstOrNull()
            if (option != null && result.variableSelections[key]?.allSelected == true) {
                withContext(Dispatchers.Main) { vm.selectVariable(key, listOf(option.value)) }
                val changed = settled(result)
                Log.i("BusinessCheck", "$key change=${changed.panels.groupingBy { it.status }.eachCount()}")
                assertTrue(changed.variableErrors.isEmpty())
                assertTrue(listOf("job", "instance").all { changed.variableOptions[it] === result.variableOptions[it] })
                assertTrue(changed.panels.none { it.status == PanelStatus.ERROR })
                if (key == "node") {
                    val repeats = changed.panels.filter { it.panel.repeatVariable == key }
                    assertTrue(repeats.all { it.panel.repeatedOption == option })
                    withContext(Dispatchers.Main) { vm.selectAll(key, true) }
                    val restored = settled(changed)
                    assertEquals(result.panels.size, restored.panels.size)
                    assertTrue(restored.panels.none { it.status == PanelStatus.ERROR })
                }
            }
        } finally {
            withContext(Dispatchers.Main) { vm.reset() }
            client.closeAsync().join()
        }
    }
}
