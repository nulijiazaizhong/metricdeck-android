package com.example.grafana_native

import com.example.grafana_native.data.remote.ApiException
import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.domain.BooleanCell
import com.example.grafana_native.domain.DataSourceSummary
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import com.example.grafana_native.ui.PanelQueryBatch
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class GrafanaApiClientTest {
    @Test
    fun dashboardFieldOverridesApplyInOrderBeforeFormatting() {
        server.enqueue(jsonResponse("""{"metadata":{"name":"test"},"spec":{"refresh":"10s","panels":[
            {"type":"row","collapsed":true,"gridPos":{"x":0,"y":3,"w":24,"h":1}},
            {"type":"table","transformations":[{"id":"labelsToFields"}],"fieldConfig":{"defaults":{"unit":"ms"},"overrides":[
            {"matcher":{"id":"byRegexp","options":"/^cpu/"},"properties":[{"id":"unit","value":"percentunit"},{"id":"thresholds","value":{"steps":[{"color":"green","value":null},{"color":"red","value":0.8}]}}]},
            {"matcher":{"id":"byName","options":"cpu1"},"properties":[{"id":"decimals","value":0}]},
            {"matcher":{"id":"byName","options":"other"},"properties":[{"id":"color","value":{"mode":"fixed","fixedColor":"blue"}}]}
            ]}}]}}"""))
        val dashboard = api().getDashboard("test")
        assertTrue(dashboard.panels.first().collapsed)
        assertEquals(3, dashboard.panels.first().gridPosition.y)
        assertEquals("10s", dashboard.refresh)
        val panel = dashboard.panels.last()
        assertEquals(listOf(com.example.grafana_native.domain.LabelsToFields()), panel.tableConfig.operations)
        val series = listOf("cpu1", "cpu2", "other").mapIndexed { i, name ->
            com.example.grafana_native.domain.NumericSeries("A", name, listOf(if (i == 0) 0.799 else 0.8))
        }
        val query = com.example.grafana_native.domain.QuerySummary("A", 1, 3, series = series)
        val values = com.example.grafana_native.renderer.evaluateStat(listOf(query), panel.statConfig)
        assertEquals(listOf("80%", "80%", "0.8 ms"), values.map { it.text })
        assertEquals(listOf("green", "red", "blue"), values.map { it.color })
    }

    @Test
    fun transformationsKeepIndependentOptionsAndSkipDisabledSteps() {
        server.enqueue(jsonResponse("""{"metadata":{"name":"labels"},"spec":{"panels":[{"type":"table","transformations":[
            {"id":"unsupported","disabled":true},
            {"id":"labelsToFields","options":{"mode":"rows","keepLabels":["zone","missing"]}},
            {"id":"organize","options":{"renameByName":{"label":"key"}}},
            {"id":"organize","options":{"renameByName":{"key":"name"}}}
        ]}]}}"""))
        val config = api().getDashboard("labels").panels.single().tableConfig
        val field = com.example.grafana_native.domain.DataField("CPU", "number", listOf(NumberCell(1.0)), mapOf("zone" to "east", "job" to "web"))
        val frame = com.example.grafana_native.domain.DataFrame("A", "frame", listOf(field))
        val query = com.example.grafana_native.domain.QuerySummary("A", 1, 1, frames = listOf(frame))
        val table = com.example.grafana_native.renderer.evaluateTables(listOf(query), config).tables.single()
        assertEquals(listOf("name", "value"), table.fields.map { it.name })
        assertEquals(listOf(TextCell("zone"), TextCell("missing")), table.fields.first().values)
        assertEquals(listOf(TextCell("east"), null), table.fields.last().values)
    }

    @Test
    fun percentageThresholdsRespectFieldRangeAndRefId() {
        server.enqueue(jsonResponse("""{"metadata":{"name":"g"},"spec":{"panels":[{"type":"gauge","fieldConfig":{
          "defaults":{"min":0,"max":100,"thresholds":{"mode":"percentage","steps":[{"value":null,"color":"green"},{"value":50,"color":"red"}]}},
          "overrides":[{"matcher":{"id":"byFrameRefID","options":"B"},"properties":[{"id":"min","value":100},{"id":"max","value":300}]},
          {"matcher":{"id":"byType","options":"number"},"properties":[{"id":"unit","value":"ms"}]}]
        }}]}}"""))
        val config = api().getDashboard("g").panels.single().statConfig
        val series = listOf("A", "B").map { com.example.grafana_native.domain.NumericSeries(it, "Value", listOf(150.0)) }
        val query = com.example.grafana_native.domain.QuerySummary("A", 1, 2, series = series)
        val values = com.example.grafana_native.renderer.evaluateStat(listOf(query), config)
        assertEquals(listOf("red", "green"), values.map { it.color })
        assertEquals("150 ms", values.last().text)
    }

    @Test
    fun concurrentQueriesShareOnlyWithinBatchAndPreserveReferences() = runBlocking {
        repeat(5) { server.enqueue(jsonResponse(queryFrame(1))) }
        val client = api()
        val batch = PanelQueryBatch(this, client, 0, 1000)
        val a = async { batch.query(prometheus(), "up", true, "A") }
        val b = async { batch.query(prometheus(), "up", true, "B") }
        assertEquals("A", a.await().single().refId)
        val second = b.await().single()
        assertEquals("B", second.series.single().refId)
        assertEquals("B", second.frames.single().refId)
        assertEquals(1, server.requestCount)
        batch.query(prometheus(), "up", false, "A")
        batch.query(prometheus().copy(uid = "different"), "up", true, "A")
        PanelQueryBatch(this, client, 0, 1000).query(prometheus(), "up", true, "A")
        batch.query(prometheus(), "up", true, "A", "table")
        assertEquals(5, server.requestCount)
        repeat(4) { server.takeRequest() }
        assertEquals("table", readQueryBody(server.takeRequest().body.readUtf8()).firstQuery()["format"]!!.jsonPrimitive.content)
    }

    @Test
    fun batchFailureIsLocalAndRetryUsesFreshRequest() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        repeat(2) { server.enqueue(jsonResponse(queryFrame(1))) }
        val client = api()
        val batch = PanelQueryBatch(this, client, 0, 1000)
        repeat(2) { assertTrue(runCatching { batch.query(prometheus(), "bad", true, "A") }.isFailure) }
        assertEquals(1, batch.query(prometheus(), "up", true, "A").single().pointCount)
        PanelQueryBatch(this, client, 0, 1000).query(prometheus(), "bad", true, "A")
        assertEquals(3, server.requestCount)
    }

    @Test
    fun lokiUsesGrafanaForScopedLabelsInstantMetricsAndRangeLogs() = runBlocking {
        val source = DataSourceSummary("logs", "", "loki")
        val api = api()
        server.enqueue(jsonResponse("""{"status":"success","data":["b","a","a"]}"""))
        assertEquals(listOf("a", "b"), api.listVariableValues(source, "label_values({app=\"x,y\"}, node)", 0, 120000, sort = 1))
        val labels = server.takeRequest().requestUrl!!
        assertEquals("/grafana/api/datasources/proxy/uid/logs/loki/api/v1/label/node/values", labels.encodedPath)
        assertEquals("{app=\"x,y\"}", labels.queryParameter("query"))
        val batch = PanelQueryBatch(this, api, 0, 120000)
        server.enqueue(jsonResponse(queryFrame(1)))
        batch.query(source, "sum(count_over_time({app=\"x\"}[2m]))", true, "A")
        val instant = readQueryBody(server.takeRequest().body.readUtf8()).firstQuery()
        assertEquals("instant", instant.getValue("queryType").jsonPrimitive.content)
        assertEquals("loki", instant.getValue("datasource").jsonObject.getValue("type").jsonPrimitive.content)
        server.enqueue(jsonResponse("""{"results":{"A":{"frames":[{"schema":{"fields":[{"type":"other","name":"labels"},{"type":"time","name":"Time"},{"type":"string","name":"Line"}]},"data":{"values":[[{"app":"x"}],[1000],["sample"]]}}]}}}"""))
        val result = batch.query(source, "{app=\"x\"}", false, "A")
        assertEquals(listOf(1000L to "sample"), com.example.grafana_native.renderer.logLines(result, false))
        assertEquals("range", readQueryBody(server.takeRequest().body.readUtf8()).firstQuery().getValue("queryType").jsonPrimitive.content)
    }

    @Test
    fun redirectsNeverReachTheDestination() {
        val destination = MockWebServer()
        destination.start()
        try {
            destination.enqueue(jsonResponse("[]"))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", destination.url("/next")))
            val error = assertThrows(ApiException::class.java) { api().listDataSources() }
            assertEquals(302, error.httpStatus)
            assertEquals(0, destination.requestCount)
        } finally {
            destination.shutdown()
        }
    }

    @Test
    fun invalidTokenAndEmbeddedCredentialsFailBeforeRequest() {
        for (url in listOf("https://user:pass@example.invalid", "https://example.invalid/?key=x", "https://example.invalid/#x")) {
            assertThrows(IllegalArgumentException::class.java) { GrafanaApiClient(url, "synthetic") }
        }
        assertThrows(IllegalArgumentException::class.java) { GrafanaApiClient.normalizeToken("synthetic中") }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun repeatedPaginationCursorStopsAtSecondPage() {
        repeat(2) { server.enqueue(jsonResponse("""{"metadata":{"continue":"same"},"items":[]}""")) }
        assertThrows(ApiException::class.java) { api().listDashboards() }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun fixedWindowRateUsesDefaultScrapeIntervalAndRangeMode() {
        server.enqueue(jsonResponse(queryFrame(3)))
        val from = 1700000000000L
        val to = from + 900000L
        val expression = com.example.grafana_native.domain.interpolateTemplate(
            "rate(requests_total[\$__rate_interval])", emptyList(), emptyMap(), to - from, intervalMillis = 15000, promql = true,
        )
        val series = api().queryPrometheus(prometheus(), expression, from, to, instant = false).single().series.single()
        val body = readQueryBody(server.takeRequest().body.readUtf8())
        assertEquals(from.toString(), body.getValue("from").jsonPrimitive.content)
        assertEquals(to.toString(), body.getValue("to").jsonPrimitive.content)
        val target = body.firstQuery()
        assertEquals("rate(requests_total[60s])", target.getValue("expr").jsonPrimitive.content)
        assertEquals("15000", target.getValue("intervalMs").jsonPrimitive.content)
        assertTrue(target.getValue("range").jsonPrimitive.boolean)
        assertEquals(listOf(from, from + 15000, from + 30000), series.timestamps)
    }

    @Test
    fun parsesStateLabelsAndMarkerCoordinates() {
        server.enqueue(jsonResponse("""{"metadata":{"name":"test"},"spec":{"panels":[
            {"type":"state-timeline","options":{"mergeValues":false},"fieldConfig":{"defaults":{"mappings":[{"type":"value","options":{"0":{"text":"Down","color":"red"},"1":{"text":"Up","color":"green"}}}]}}},
            {"type":"geomap","options":{"view":{"id":"zero","lat":25.0,"lon":120.0,"zoom":1},"layers":[{"type":"markers","location":{"mode":"coords","latitude":"y","longitude":"x"}}]},
            "transformations":[{"id":"convertFieldType","options":{"conversions":[{"targetField":"x","destinationType":"number"}]}}]}
        ]}}"""))
        val panels = api().getDashboard("test").panels
        assertFalse(panels.first().mergeStates)
        assertEquals(listOf("Down", "Up"), panels.first().statConfig.mappings.map { it.text })
        assertEquals("red", panels.first().statConfig.mappings.first().color)
        assertEquals(com.example.grafana_native.domain.GeoView("zero", 25.0, 120.0, 1.0), panels.last().geo.view)
        assertEquals("y", panels.last().geo.latitude)
        assertEquals("x", panels.last().geo.longitude)
        assertEquals(com.example.grafana_native.domain.ConvertNumbers(setOf("x")), panels.last().tableConfig.operations.single())
    }

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun authenticationAndVersionPreserveSubPathAndBearerHeader() {
        server.enqueue(jsonResponse("""{"id":1,"login":"synthetic"}"""))
        server.enqueue(jsonResponse("""{"buildInfo":{"version":"13.1.3"}}"""))

        api().checkAuthentication()
        val info = api().getServerInfo()

        assertEquals("13.1.3", info.version)
        val authentication = server.takeRequest()
        assertEquals("/grafana/api/user", authentication.path)
        assertEquals("Bearer synthetic-token", authentication.getHeader("Authorization"))
        val version = server.takeRequest()
        assertEquals("/grafana/api/frontend/settings", version.path)
        assertEquals("Bearer synthetic-token", version.getHeader("Authorization"))
    }

    @Test
    fun dashboardListFollowsContinuationAndDetailUsesMetadataName() {
        server.enqueue(jsonResponse(
            """{"metadata":{"continue":"next token =="},"items":[{"metadata":{"name":"uid-a","uid":"wrong"},"spec":{"title":"First"}}]}""",
        ))
        server.enqueue(jsonResponse(
            """{"metadata":{},"items":[{"metadata":{"name":"uid-b"},"spec":{"title":"Second"}}]}""",
        ))
        server.enqueue(jsonResponse(
            """{"metadata":{"name":"uid-a"},"spec":{"title":"First","panels":[{"id":1},{"id":2}]}}""",
        ))

        val dashboards = api().listDashboards()
        val detail = api().getDashboard(dashboards.first().uid)

        assertEquals(listOf("uid-a", "uid-b"), dashboards.map { it.uid })
        assertEquals(2, detail.panelCount)
        assertEquals(100, server.takeRequest().requestUrl?.queryParameter("limit")?.toInt())
        val secondPage = server.takeRequest()
        assertEquals("next token ==", secondPage.requestUrl?.queryParameter("continue"))
        assertEquals(
            "/grafana/apis/dashboard.grafana.app/v1/namespaces/default/dashboards/uid-a",
            server.takeRequest().path,
        )
    }

    @Test
    fun dataSourcesQueriesAndVariablesUseGrafanaOnly() {
        server.enqueue(jsonResponse(
            """[{"uid":"prom-uid","name":"Synthetic Prometheus","type":"prometheus"}]""",
        ))
        server.enqueue(jsonResponse(queryFrame(1)))
        server.enqueue(jsonResponse(queryFrame(3)))
        server.enqueue(jsonResponse("""{"status":"success","data":["job-a","job-b"]}"""))
        val client = api()
        val dataSource = client.listDataSources().first()
        val from = 1_700_000_000_000L
        val to = from + 900_000

        val instant = client.queryPrometheus(dataSource, "up", to, to, instant = true)
        val range = client.queryPrometheus(dataSource, "up", from, to, instant = false)
        val values = client.listLabelValues(dataSource, "job", from, to)

        assertEquals("prom-uid", dataSource.uid)
        assertEquals(1, instant.single().pointCount)
        assertEquals(3, range.single().pointCount)
        assertEquals(1, instant.single().numericValueCount)
        assertEquals(3, range.single().numericValueCount)
        assertEquals(1.0, instant.single().minimumValue!!, 0.0)
        assertEquals(1.0, range.single().maximumValue!!, 0.0)
        assertEquals(listOf("job-a", "job-b"), values)
        assertEquals("/grafana/api/datasources", server.takeRequest().path)
        val instantBody = readQueryBody(server.takeRequest().body.readUtf8())
        val instantQuery = instantBody.firstQuery()
        assertEquals("up", instantQuery["expr"]?.jsonPrimitive?.content)
        assertTrue(instantQuery["instant"]?.jsonPrimitive?.boolean == true)
        assertFalse(instantQuery["range"]?.jsonPrimitive?.boolean == true)
        assertEquals(to.toString(), instantBody["from"]?.jsonPrimitive?.content)
        val rangeBody = readQueryBody(server.takeRequest().body.readUtf8())
        val rangeQuery = rangeBody.firstQuery()
        assertFalse(rangeQuery["instant"]?.jsonPrimitive?.boolean == true)
        assertTrue(rangeQuery["range"]?.jsonPrimitive?.boolean == true)
        assertEquals(from.toString(), rangeBody["from"]?.jsonPrimitive?.content)
        assertEquals(to.toString(), rangeBody["to"]?.jsonPrimitive?.content)
        assertEquals("15000", rangeQuery["intervalMs"]?.jsonPrimitive?.content)
        assertEquals("1000", rangeQuery["maxDataPoints"]?.jsonPrimitive?.content)
        val variableRequest = server.takeRequest()
        assertEquals(
            "/grafana/api/datasources/proxy/uid/prom-uid/api/v1/label/job/values",
            variableRequest.requestUrl?.encodedPath,
        )
        assertEquals((from / 1000).toString(), variableRequest.requestUrl?.queryParameter("start"))
        assertEquals((to / 1000).toString(), variableRequest.requestUrl?.queryParameter("end"))
    }

    @Test
    fun httpErrorsAreDistinctAndDoNotTriggerFallbacks() {
        listOf(401, 403, 429).forEach { status ->
            server.enqueue(jsonResponse("""{"message":"redacted"}""", status))
        }

        listOf(401, 403, 429).forEach { status ->
            val exception = assertThrows(ApiException::class.java) { api().listDataSources() }
            assertEquals(status, exception.httpStatus)
        }

        assertEquals(3, server.requestCount)
    }

    @Test
    fun queryErrorInsideHttp200IsFailureWithoutResponseText() {
        server.enqueue(jsonResponse(
            """{"results":{"A":{"status":500,"error":"private server detail"}}}""",
        ))

        val exception = assertThrows(ApiException::class.java) {
            api().queryPrometheus(prometheus(), "up", 0, 1, instant = true)
        }

        assertFalse(exception.message.contains("private server detail"))
        assertTrue(exception.message.contains("A"))
    }

    @Test
    fun htmlLoginPageIsRejected() {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html></html>"),
        )

        val exception = assertThrows(ApiException::class.java) { api().checkAuthentication() }

        assertTrue(exception.message.contains("登录页"))
    }

    @Test
    fun mismatchedDataColumnsAreRejected() {
        server.enqueue(jsonResponse(
            """{"results":{"A":{"frames":[{"schema":{"fields":[{},{}]},"data":{"values":[[1,2],[100]]}}]}}}""",
        ))

        val exception = assertThrows(ApiException::class.java) {
            api().queryPrometheus(prometheus(), "up", 0, 1, instant = false)
        }

        assertTrue(exception.message.contains("长度不一致"))
    }

    @Test
    fun invalidVariableLabelIsRejectedBeforeNetworkRequest() {
        assertThrows(IllegalArgumentException::class.java) {
            api().listLabelValues(prometheus(), "job;invalid", 0, 1)
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun tokenEdgeWhitespaceIsTrimmedBeforeAuthorization() {
        server.enqueue(jsonResponse("""{"id":1}"""))

        GrafanaApiClient(server.url("/grafana/"), " synthetic-token\n", GrafanaApiClient.defaultHttpClient())
            .checkAuthentication()

        assertEquals("Bearer synthetic-token", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun tokenInternalWhitespaceIsRejectedBeforeNetworkRequest() {
        assertThrows(IllegalArgumentException::class.java) {
            GrafanaApiClient(server.url("/grafana/"), "synthetic\ntoken", GrafanaApiClient.defaultHttpClient())
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun nonHttpsInstanceIsRejectedBeforeNetworkRequest() {
        assertThrows(IllegalArgumentException::class.java) {
            GrafanaApiClient("http://grafana.example.com", "synthetic-token")
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun timeoutIsNotReportedAsSuccess() {
        server.enqueue(
            jsonResponse("""{"id":1}""").setHeadersDelay(200, TimeUnit.MILLISECONDS),
        )
        val client = GrafanaApiClient.defaultHttpClient().newBuilder()
            .readTimeout(50, TimeUnit.MILLISECONDS)
            .build()

        assertThrows(SocketTimeoutException::class.java) {
            api(client).checkAuthentication()
        }
    }

    @Test
    fun filteredLabelValuesUseSeriesThroughGrafana() {
        server.enqueue(jsonResponse(
            """{"status":"success","data":[{"job":"edge.a","instance":"a.test:9100"},{"job":"edge.a","instance":"b.test:9100"},{"job":"edge.a","instance":"a.test:9100"}]}""",
        ))

        val values = api().listVariableValues(
            prometheus(), "label_values(up{job=~\"edge.a\"}, instance)", 0, 1_000, sort = 1,
        )

        assertEquals(listOf("a.test:9100", "b.test:9100"), values)
        val request = server.takeRequest()
        assertEquals("/grafana/api/datasources/proxy/uid/prom-uid/api/v1/series", request.requestUrl?.encodedPath)
        assertEquals("up{job=~\"edge.a\"}", request.requestUrl?.queryParameter("match[]"))
    }

    @Test
    fun queryResultUsesTableQueryAndCaptureGroup() {
        server.enqueue(jsonResponse(
            """{"results":{"StandardVariableQuery":{"frames":[{"schema":{"refId":"StandardVariableQuery","fields":[{"name":"up","type":"number","labels":{"code":"12"}},{"name":"up","type":"number","labels":{"code":"11"}}]},"data":{"values":[[1],[1]]}}]}}}""",
        ))

        val values = api().listVariableValues(
            prometheus(), "query_result(label_replace(vector(1), \"code\", \"11\", \"__name__\", \".*\"))",
            0, 1_000, regex = "/code=\"([0-9]+)\"/", sort = 3,
        )

        assertEquals(listOf("11", "12"), values)
        val query = readQueryBody(server.takeRequest().body.readUtf8()).firstQuery()
        assertEquals("table", query["format"]?.jsonPrimitive?.content)
        assertEquals("StandardVariableQuery", query["refId"]?.jsonPrimitive?.content)
        assertTrue(query["expr"]?.jsonPrimitive?.content?.startsWith("label_replace(") == true)
    }

    @Test
    fun dataFramePreservesTimeTextNumberAndBooleanCells() {
        server.enqueue(jsonResponse(
            """{"results":{"A":{"frames":[{"schema":{"fields":[{"name":"time","type":"time"},{"name":"label","type":"string"},{"name":"value","type":"number"},{"name":"enabled","type":"boolean"}]},"data":{"values":[[1000],["text"],[0],[true]]}}]}}}""",
        ))

        val fields = api().queryPrometheus(prometheus(), "up", 0, 1, instant = true)
            .single().frames.single().fields

        assertEquals(TimeCell(1_000), fields[0].values.single())
        assertEquals(TextCell("text"), fields[1].values.single())
        assertEquals(NumberCell(0.0), fields[2].values.single())
        assertEquals(BooleanCell(true), fields[3].values.single())
    }

    @Test
    fun barChartStackingIsReadFromOptions() {
        server.enqueue(jsonResponse(
            """{"metadata":{"name":"bars"},"spec":{"panels":[{"type":"barchart","options":{"stacking":"normal"}}]}}""",
        ))

        assertEquals("normal", api().getDashboard("bars").panels.single().barStacking)
    }

    @Test
    fun statConfigParsesReductionMappingsAndThresholds() {
        server.enqueue(jsonResponse(
            """{"metadata":{"name":"stat"},"spec":{"panels":[{"type":"stat","options":{"reduceOptions":{"calcs":["lastNotNull"]}},"fieldConfig":{"defaults":{"unit":"percentunit","decimals":0,"min":0,"max":100,"thresholds":{"mode":"absolute","steps":[{"value":null,"color":"green"},{"value":50,"color":"red"}]},"mappings":[{"type":"value","value":{"0":{}},"text":"Offline","color":"red"}]}}}]}}""",
        ))

        val config = api().getDashboard("stat").panels.single().statConfig

        assertEquals(listOf("lastNotNull"), config.calcs)
        assertEquals("percentunit", config.unit)
        assertEquals(0, config.decimals)
        assertEquals(0.0, config.min!!, 0.0)
        assertEquals(100.0, config.max!!, 0.0)
        assertEquals(2, config.thresholds.size)
        assertEquals("Offline", config.mappings.single().text)
        assertEquals(0.0, config.mappings.single().value!!, 0.0)
    }

    @Test
    fun dashboardPanelsKeepRowsTargetsDataSourcesAndHiddenState() {
        server.enqueue(jsonResponse(
            """{"metadata":{"name":"uid-panels"},"spec":{"title":"Panels","panels":[{"id":1,"type":"row","title":"Row","panels":[{"id":2,"type":"timeseries","title":"Series","datasource":{"type":"prometheus","uid":"panel-prom"},"targets":[{"refId":"B","expr":"up","instant":true}]}]},{"id":3,"type":"stat","title":"Hidden","targets":[{"refId":"C","expr":"up","hide":true}]}]}}""",
        ))

        val detail = api().getDashboard("uid-panels")

        assertEquals(2, detail.panelCount)
        assertEquals(listOf("row", "timeseries", "stat"), detail.panels.map { it.type })
        val target = detail.panels[1].targets.single()
        assertEquals("B", target.refId)
        assertEquals("panel-prom", target.datasourceUid)
        assertTrue(target.instant)
        assertTrue(detail.panels[2].targets.single().hidden)
    }

    @Test
    fun numericSummaryKeepsZeroAndSeparatesNullAndNonFinite() {
        server.enqueue(jsonResponse(
            """{"results":{"A":{"frames":[{"schema":{"fields":[{"type":"time"},{"type":"number"}]},"data":{"values":[[1000,2000,3000,4000],[12,0,null,"NaN"]]}}]}}}""",
        ))

        val result = api().queryPrometheus(prometheus(), "up", 0, 4, instant = false).single()

        assertEquals(4, result.pointCount)
        assertEquals(2, result.numericValueCount)
        assertEquals(0.0, result.minimumValue!!, 0.0)
        assertEquals(12.0, result.maximumValue!!, 0.0)
        assertEquals(1, result.nullValueCount)
        assertEquals(1, result.nonFiniteValueCount)
        assertEquals(listOf(1000L, 2000L, 3000L, 4000L), result.series.single().timestamps)
        assertEquals(0.0, result.series.single().values[1]!!, 0.0)
    }

    @Test
    fun grafana116UsesLegacyPaginationAndUidDetail() {
        val firstPage = (1..100).joinToString(prefix = "[", postfix = "]") { index ->
            """{"uid":"legacy-$index","title":"Synthetic $index"}"""
        }
        server.enqueue(jsonResponse(firstPage))
        server.enqueue(jsonResponse("""[{"uid":"legacy-101","title":"Synthetic 101"}]"""))
        server.enqueue(jsonResponse(
            """{"dashboard":{"uid":"legacy-1","title":"Synthetic 1","panels":[{},{}]}}""",
        ))
        val client = api()

        val dashboards = client.listDashboards(serverVersion = "11.6.0")
        val detail = client.getDashboard(dashboards.first().uid, serverVersion = "11.6.0")

        assertEquals(101, dashboards.size)
        assertEquals(2, detail.panelCount)
        val firstRequest = server.takeRequest()
        assertEquals("/grafana/api/search", firstRequest.requestUrl?.encodedPath)
        assertEquals("dash-db", firstRequest.requestUrl?.queryParameter("type"))
        assertEquals("1", firstRequest.requestUrl?.queryParameter("page"))
        assertEquals("2", server.takeRequest().requestUrl?.queryParameter("page"))
        assertEquals("/grafana/api/dashboards/uid/legacy-1", server.takeRequest().path)
    }

    @Test
    fun grafana116UnauthorizedDoesNotRetryModernApi() {
        server.enqueue(jsonResponse("""{"message":"redacted"}""", 401))

        val exception = assertThrows(ApiException::class.java) {
            api().listDashboards(serverVersion = "11.6.0")
        }

        assertEquals(401, exception.httpStatus)
        assertEquals(1, server.requestCount)
        assertEquals("/grafana/api/search", server.takeRequest().requestUrl?.encodedPath)
    }

    private fun api(httpClient: OkHttpClient = GrafanaApiClient.defaultHttpClient()): GrafanaApiClient =
        GrafanaApiClient(server.url("/grafana/"), "synthetic-token", httpClient)

    private fun prometheus() = DataSourceSummary("prom-uid", "Synthetic", "prometheus")

    private fun jsonResponse(body: String, status: Int = 200): MockResponse = MockResponse()
        .setResponseCode(status)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private fun queryFrame(pointCount: Int): String {
        val timeValues = (0 until pointCount).joinToString { (1_700_000_000_000L + it * 15_000).toString() }
        val metricValues = (0 until pointCount).joinToString { "1" }
        return """{"results":{"A":{"frames":[{"schema":{"refId":"A","fields":[{"type":"time"},{"type":"number"}]},"data":{"values":[[$timeValues],[$metricValues]]}}]}}}"""
    }

    private fun readQueryBody(body: String): JsonObject = Json.parseToJsonElement(body).jsonObject

    private fun JsonObject.firstQuery(): JsonObject = this["queries"]
        ?.jsonArray?.single()?.jsonObject
        ?: error("Missing synthetic query")
}
