package com.example.grafana_native

import android.app.Application
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.data.storage.TokenCipher
import com.example.grafana_native.ui.DashboardDetailScreen
import com.example.grafana_native.ui.DashboardViewModel
import com.example.grafana_native.ui.PanelStatus
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DashboardLoadTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun boundedQueriesAndAutomaticRefresh() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val suffix = UUID.randomUUID()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(app.cacheDir, "$suffix.preferences_pb")
        val cipher = TokenCipher("load_$suffix")
        val repo = InstanceRepository(PreferenceDataStoreFactory.create(scope = scope) { file }, cipher)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val calls = AtomicInteger()
        val panels = (0 until 60).joinToString { index ->
            """{"id":$index,"type":"timeseries","title":"Chart $index","gridPos":{"x":${index % 2 * 12},"y":${index / 2},"w":12},"targets":[{"refId":"A","expr":"vector(${index % 30})","datasource":{"type":"prometheus","uid":"test"}}]}"""
        }
        val times = "TIME_COLUMN"
        val values = (0 until 240).joinToString { (it % 40).toString() }
        val frame = """{"results":{"A":{"frames":[{"schema":{"fields":[{"name":"Time","type":"time"},{"name":"a","type":"number"},{"name":"b","type":"number"}]},"data":{"values":[[$times],[$values],[$values]]}}]}}}"""
        val vm = DashboardViewModel(app, repo) {
            OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val body = when (request.url.pathSegments.last()) {
                    "settings" -> """{"buildInfo":{"version":"13.1.3"}}"""
                    "dashboards" -> """{"items":[{"metadata":{"name":"load"},"spec":{"title":"Load"}}]}"""
                    "load" -> """{"metadata":{"name":"load"},"spec":{"title":"Load","refresh":"5s","panels":[$panels]}}"""
                    "query" -> {
                        calls.incrementAndGet()
                        val n = active.incrementAndGet()
                        peak.updateAndGet { maxOf(it, n) }
                        try {
                            Thread.sleep(30)
                            val body = okio.Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                            val window = org.json.JSONObject(body)
                            val to = window.getLong("to")
                            val step = (to - window.getLong("from")) / 240
                            frame.replace(times, (239 downTo 0).joinToString { (to - it * step).toString() })
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                    else -> error("Unexpected request")
                }
                Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1).message("synthetic")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }.build()
        }
        try {
            val id = runBlocking { repo.saveInstance(null, "test", "https://load.invalid", "default", "", "synthetic").id }
            compose.setContent { DashboardDetailScreen(vm, {}, {}, {}, {}) }
            compose.waitForIdle()
            val before = Debug.getPss()
            val start = SystemClock.elapsedRealtime()
            compose.runOnUiThread { vm.openDashboard(id, "load") }
            compose.waitUntil(15000) { vm.state.panels.size == 60 && vm.state.panels.all { it.status == PanelStatus.SUCCESS } }
            val loaded = SystemClock.elapsedRealtime() - start
            val first = vm.state.panels.map { it.results }
            assertEquals(30, calls.get())
            assertEquals(120, first.flatten().sumOf { it.series.size })
            assertEquals(28800, first.flatten().flatMap { it.series }.sumOf { it.values.size })
            val after = Debug.getPss()
            compose.waitUntil(15000) {
                vm.state.panels.size == 60 && vm.state.panels.withIndex().all { (i, panel) ->
                    panel.status == PanelStatus.SUCCESS && panel.results.first().series.first().timestamps.last() >
                        first[i].first().series.first().timestamps.last()
                }
            }
            val refreshed = SystemClock.elapsedRealtime() - start
            assertEquals(60, calls.get())
            assertTrue(peak.get() in 1..3)
            assertTrue(compose.onAllNodesWithTag("timeSeriesCanvas").fetchSemanticsNodes().isNotEmpty())
            Log.i("LoadBaseline", "loadedMs=$loaded refreshDoneMs=$refreshed peak=${peak.get()} calls=${calls.get()} pssKiB=$before,$after,${Debug.getPss()}")
        } finally {
            compose.runOnUiThread { vm.reset() }
            scope.cancel()
            cipher.deleteKey()
            file.delete()
        }
    }
}
