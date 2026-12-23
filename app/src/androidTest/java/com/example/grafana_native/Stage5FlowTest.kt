package com.example.grafana_native

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.grafana_native.data.storage.InstanceRepository
import com.example.grafana_native.data.storage.TokenCipher
import com.example.grafana_native.ui.DashboardViewModel
import com.example.grafana_native.ui.PanelStatus
import java.io.File
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage5FlowTest {
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private fun fixture(file: String) = assets.open(file).bufferedReader().use { it.readText() }
    private val spec = fixture("grafana-stage5-vars.json")
    private val calls = CopyOnWriteArrayList<String>()
    private val hold = AtomicBoolean()
    private var entered = CountDownLatch(1)
    private var release = CountDownLatch(1)
    private var returned = CountDownLatch(1)
    @Volatile private var failure = ""

    private fun respond(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var status = 200
        val json = when (request.url.pathSegments.last()) {
            "settings" -> """{"buildInfo":{"version":"13.1.3"}}"""
            "dashboards" -> """{"items":[{"metadata":{"name":"lab"},"spec":{"title":"Lab"}}]}"""
            "lab" -> """{"metadata":{"name":"lab"},"spec":$spec}"""
            "datasources" -> """[{"uid":"prom","type":"prometheus"}]"""
            "query" -> {
                val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                val query = Json.parseToJsonElement(body).jsonObject.getValue("queries").jsonArray.single().jsonObject
                val expr = query.getValue("expr").jsonPrimitive.content
                calls += expr
                if (expr == "vector(101)") {
                    if (failure == "offline") throw java.net.UnknownHostException("synthetic")
                    if (failure == "expired") status = 401
                }
                val ref = query.getValue("refId").jsonPrimitive.content
                val frames = if (ref == "StandardVariableQuery") {
                    val delayed = hold.compareAndSet(true, false)
                    if (delayed) {
                        entered.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                        returned.countDown()
                    }
                    when (failure) {
                        "403" -> { status = 403; "" }
                        "timeout" -> throw SocketTimeoutException()
                        "empty" -> ""
                        else -> Regex("\"code\", \"([0-9]+)\"").findAll(expr).joinToString { match ->
                            val code = if (delayed) "99" else match.groupValues[1]
                            """{"schema":{"fields":[{"type":"number","labels":{"code":"$code"}}]},"data":{"values":[[1]]}}"""
                        }
                    }
                } else {
                    val numbers = Regex("[0-9]+").findAll(expr).map { it.value.toInt() }.toList()
                    val result = when {
                        expr.contains(" * 10 + ") -> numbers[0] * numbers[1] + numbers[2]
                        expr.contains(" - ") -> numbers[0] - numbers[1] * numbers[2]
                        else -> numbers.first()
                    }
                    """{"schema":{"fields":[{"type":"number"}]},"data":{"values":[[$result]]}}"""
                }
                """{"results":{"$ref":{"frames":[$frames]}}}"""
            }
            else -> error("unexpected endpoint")
        }
        return Response.Builder().request(request).code(status).protocol(Protocol.HTTP_1_1).message("synthetic")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }

    @Test
    fun fixedFlows() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val suffix = UUID.randomUUID()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(app.cacheDir, "$suffix.preferences_pb")
        val cipher = TokenCipher("flow_$suffix")
        val repo = InstanceRepository(PreferenceDataStoreFactory.create(scope = scope) { file }, cipher)
        val vm = DashboardViewModel(app, repo) { OkHttpClient.Builder().addInterceptor(::respond).build() }
        suspend fun main(action: () -> Unit) = withContext(Dispatchers.Main) { action() }
        suspend fun await(predicate: () -> Boolean) = withTimeout(8000) {
            while (!withContext(Dispatchers.Main) { predicate() }) delay(20)
        }
        fun nodes() = vm.state.variableOptions["node"].orEmpty().map { it.value }
        fun panel(id: String) = vm.state.panels.single { it.panel.id == id }
        fun value(id: String) = panel(id).results.firstOrNull()?.series?.firstOrNull()?.values?.firstOrNull()
        fun ready() = vm.state.panels.size == 10 && vm.state.panels.all { it.status == PanelStatus.SUCCESS }
        suspend fun open(id: String) {
            main { vm.openDashboard(id, "lab") }
            await { vm.state.instanceId == id && ready() }
        }
        try {
            val ids = listOf("one", "two").map { repo.saveInstance(null, it, "https://$it.invalid", "default", "", "synthetic").id }
            open(ids.first())
            for (flow in Json.parseToJsonElement(fixture("stage5-cases.json")).jsonObject.getValue("flows").jsonArray) {
                when (flow.jsonObject.getValue("id").jsonPrimitive.content) {
                    "R1" -> {
                        main { vm.selectVariable("node", listOf("12")) }
                        await { ready() && value("5") == 12.0 }
                        hold.set(true)
                        main { vm.retryVariable("node") }
                        assertTrue(entered.await(5, TimeUnit.SECONDS))
                        main { vm.selectVariable("site", listOf("2")) }
                        await { ready() && nodes() == listOf("21", "22") && value("10") == 1.0 }
                        release.countDown()
                        assertTrue(returned.await(5, TimeUnit.SECONDS))
                        main { vm.selectVariable("node", listOf("22")) }
                        await { ready() && value("6") == 223.0 && value("10") == 2.0 }
                    }
                    "R2" -> {
                        main { vm.selectVariable("site", listOf("1")) }
                        await { ready() && nodes() == listOf("11", "12") }
                        entered = CountDownLatch(1)
                        release = CountDownLatch(1)
                        returned = CountDownLatch(1)
                        hold.set(true)
                        main { vm.selectVariable("site", listOf("2")) }
                        assertTrue(entered.await(5, TimeUnit.SECONDS))
                        main { vm.selectVariable("site", listOf("1")) }
                        await { ready() && vm.state.variablesLoading.isEmpty() && nodes() == listOf("11", "12") }
                        main { vm.selectVariable("site", listOf("2")) }
                        await { ready() && nodes() == listOf("21", "22") && vm.state.variablesLoading.isEmpty() }
                        release.countDown()
                        assertTrue(returned.await(5, TimeUnit.SECONDS))
                        main { assertEquals(listOf("21", "22"), nodes()) }
                    }
                    "R3" -> {
                        for ((mode, message) in mapOf("empty" to "没有可用选项", "403" to "403", "timeout" to "超时")) {
                            calls.clear()
                            failure = mode
                            main { vm.retryVariable("node") }
                            await { vm.state.variableErrors["node"]?.contains(message) == true && vm.state.variablesLoading.isEmpty() }
                            assertTrue(listOf("5", "6", "10").all { panel(it).status == PanelStatus.SKIPPED })
                            assertEquals(PanelStatus.SUCCESS, panel("1").status)
                            assertEquals(mode, 1, calls.size)
                        }
                        failure = ""
                        main { vm.retryVariable("node") }
                        await { ready() }
                    }
                    "R4" -> {
                        calls.clear()
                        main { vm.selectVariable("svc", listOf("web")) }
                        await { calls.isNotEmpty() && ready() }
                        assertTrue(calls.single().contains("picked"))
                    }
                    "R5" -> {
                        open(ids.last())
                        assertEquals(listOf("11", "12"), nodes())
                        assertEquals(11.0, value("5"))
                        open(ids.first())
                        assertEquals(listOf("api.v1"), vm.state.variableSelections.getValue("svc").values)
                    }
                    else -> error("unknown flow")
                }
            }
            val beforeRefresh = vm.state.panels
            entered = CountDownLatch(1)
            returned = CountDownLatch(1)
            release = CountDownLatch(1)
            hold.set(true)
            main { vm.refresh() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            main {
                assertTrue(vm.state.refreshing)
                assertEquals(beforeRefresh, vm.state.panels)
            }
            release.countDown()
            await { ready() && !vm.state.refreshing }
            for ((mode, message) in mapOf("offline" to "无法解析", "expired" to "401")) {
                failure = mode
                main { vm.retryPanel("1") }
                await { panel("1").status == PanelStatus.ERROR && panel("1").detail.contains(message) }
                assertEquals(PanelStatus.SUCCESS, panel("2").status)
                failure = ""
                main { vm.retryPanel("1") }
                await { ready() && value("1") == 101.0 }
            }
            entered = CountDownLatch(1)
            returned = CountDownLatch(1)
            release = CountDownLatch(1)
            hold.set(true)
            main { vm.retryVariable("node") }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            main { vm.reset() }
            repo.delete(ids.first())
            release.countDown()
            assertTrue(returned.await(5, TimeUnit.SECONDS))
            open(ids.last())
            assertEquals(listOf("11", "12"), nodes())
            assertEquals(ids.last(), vm.state.instanceId)
        } finally {
            release.countDown()
            main { vm.reset() }
            scope.cancel()
            cipher.deleteKey()
            file.delete()
        }
    }
}
