package com.example.grafana_native

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.data.remote.closeAsync
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.VariableOption
import com.example.grafana_native.domain.VariableSelection
import com.example.grafana_native.domain.interpolateTemplate
import com.example.grafana_native.domain.withOptions
import com.example.grafana_native.ui.PanelQueryBatch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class Stage5LiveTest {
    @Test
    fun liveLabelsAndCounts() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live05B") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val repository = InstanceRepository(instrumentation.targetContext)
        val credentials = runBlocking { repository.credentials(requireNotNull(repository.defaultInstanceId.first())) }
        val client = GrafanaApiClient.defaultHttpClient()
        try {
            val api = GrafanaApiClient(credentials.instance.baseUrl, credentials.token, client)
            val sources = api.listDataSources().filter { it.type == "prometheus" }
            assumeTrue("需要唯一的 Prometheus 数据源", sources.size == 1)
            val source = sources.single()
            val spec = instrumentation.context.assets.open("grafana-stage5-live.json").bufferedReader().use {
                Json.parseToJsonElement(it.readText()).jsonObject
            }
            val detail = api.parseDashboardDetail(buildJsonObject {
                putJsonObject("metadata") { put("name", spec.getValue("uid")) }
                put("spec", spec)
            })
            val to = System.currentTimeMillis() / 15000 * 15000
            val range = 900000L
            val from = to - range
            val selected = mutableMapOf<String, VariableSelection>()
            val options = mutableMapOf<String, List<VariableOption>>()
            fun expand(text: String) = interpolateTemplate(text, detail.variables.withOptions(options), selected, range, promql = true)
            fun load(name: String): List<String> {
                val variable = detail.variables.single { it.name == name }
                val values = api.listVariableValues(source, expand(variable.effectiveQuery), from, to, variable.regex, variable.sort)
                options[name] = values.map { VariableOption(it, it) }
                return values
            }
            val jobs = load("job")
            Log.i("Stage5Live", "jobOptions=${jobs.size}")
            assumeTrue("当前时间窗没有 job 候选项", jobs.isNotEmpty())
            val all = VariableSelection(emptyList(), allSelected = true)
            val cases = listOf(all, VariableSelection(jobs.take(1)), VariableSelection(jobs.take(2))).distinct()
            for (job in cases) {
                selected["job"] = job
                val instances = load("instance")
                assumeTrue("当前任务没有 instance 候选项", instances.isNotEmpty())
                for (instance in listOf(all, VariableSelection(instances.take(1)), VariableSelection(instances.take(2))).distinct()) {
                    selected["instance"] = instance
                    val results = runBlocking {
                        val batch = PanelQueryBatch(this, api, from, to)
                        detail.panels.map { panel ->
                            val target = panel.targets.single()
                            batch.query(source, expand(target.expression), target.instant, target.refId, target.format)
                        }
                    }
                    val counts = results.take(4).map { it.single().series.single().values.single()!! }
                    Log.i("Stage5Live", "jobs=${if (job.allSelected) -1 else job.values.size} instances=${if (instance.allSelected) -1 else instance.values.size} candidates=${instances.size} counts=$counts historyPoints=${results.last().sumOf { it.pointCount }}")
                    assumeTrue("当前时刻没有 up 样本", counts.first() > 0)
                    assertTrue(counts.zipWithNext().all { (a, b) -> a >= b && b >= 0 })
                    val groups = results[4].flatMap { it.frames }
                    val sum = results[4].flatMap { it.series }.sumOf { it.values.filterNotNull().sum() }
                    assertEquals(counts[2], sum, 0.0)
                    for (frame in groups) {
                        for ((name, selection) in selected) {
                            val allowed = if (selection.allSelected) options.getValue(name).map { it.value } else selection.values
                            val labels = frame.fields.single { it.name == name }.values.map { (it as? TextCell)?.value }
                            val cells = frame.fields.single { it.type == "number" }.values
                            assertEquals(cells.size, labels.size)
                            assertTrue("$name 缺少分组标签或存在越界标签", labels.isNotEmpty() && labels.all { it in allowed })
                            val raw = results[4].flatMap { it.series }.flatMap { series -> List(series.values.size) { series.labels[name] } }
                            if (raw.any { it != null }) assertTrue("标签与原始序列错位", raw == labels)
                        }
                    }
                    if (job == all && instance == all) Log.i("Stage5Live", "frames=${groups.size} labelColumns=${groups.firstOrNull()?.fields?.count { it.name in selected }}")
                }
            }
        } finally {
            client.closeAsync().join()
        }
    }
}
