package com.example.grafana_native.data.remote

import com.example.grafana_native.domain.BooleanCell
import com.example.grafana_native.domain.CellValue
import com.example.grafana_native.domain.DashboardDetail
import com.example.grafana_native.domain.DashboardSummary
import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.DataSourceSummary
import com.example.grafana_native.domain.GrafanaServerInfo
import com.example.grafana_native.domain.GridPosition
import com.example.grafana_native.domain.LabelsToFields
import com.example.grafana_native.domain.MergeFrames
import com.example.grafana_native.domain.TableOperation
import com.example.grafana_native.domain.SortFields
import com.example.grafana_native.domain.RowsToFields
import com.example.grafana_native.domain.GroupMatrix
import com.example.grafana_native.domain.SeriesTable
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.OrganizeConfig
import com.example.grafana_native.domain.PanelSummary
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.QueryTarget
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.StatMapping
import com.example.grafana_native.domain.StatThreshold
import com.example.grafana_native.domain.TableConfig
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class GrafanaApiClient internal constructor(
    private val baseUrl: HttpUrl,
    token: String,
    private val httpClient: OkHttpClient,
) {
    constructor(
        baseUrl: String,
        token: String,
        httpClient: OkHttpClient = defaultHttpClient(),
    ) : this(parseHttpsBase(baseUrl), token, httpClient)

    private val token = normalizeToken(token)
    private val json = Json { ignoreUnknownKeys = true }

    fun checkAuthentication() {
        val root = getJson("api", "user").asObject("认证")
        root["id"]?.jsonPrimitive?.contentOrNull
            ?: throw ApiException("认证响应缺少用户标识")
    }

    fun getServerInfo(): GrafanaServerInfo {
        val root = getJson("api", "frontend", "settings").asObject("服务器信息")
        val buildInfo = root.requiredObject("buildInfo", "服务器信息")
        val version = buildInfo["version"]?.jsonPrimitive?.contentOrNull
            ?: throw ApiException("服务器信息缺少版本号")
        return GrafanaServerInfo(version = version)
    }

    fun listDashboards(namespace: String = "default", serverVersion: String? = null): List<DashboardSummary> {
        if (!supportsDashboardV1(serverVersion)) return listLegacyDashboards()
        val dashboards = mutableListOf<DashboardSummary>()
        var continuation: String? = null
        var page = 0
        do {
            val parameters = mutableMapOf("limit" to "100")
            continuation?.let { parameters["continue"] = it }
            val root = getJson(
                "apis", "dashboard.grafana.app", "v1", "namespaces", namespace, "dashboards",
                queryParameters = parameters,
            ).asObject("看板列表")
            val items = root["items"] as? JsonArray
                ?: throw ApiException("看板列表缺少 items")
            dashboards += items.map { item -> parseDashboardSummary(item) }
            val metadata = root["metadata"] as? JsonObject
            val next = metadata?.get("continue")?.jsonPrimitive?.contentOrNull
            if (!next.isNullOrBlank() && next == continuation) {
                throw ApiException("看板分页标记未变化")
            }
            continuation = next
            page += 1
            if (page > 100) throw ApiException("看板分页超过 100 页")
        } while (!continuation.isNullOrBlank())
        return dashboards
    }

    fun getDashboard(uid: String, namespace: String = "default", serverVersion: String? = null): DashboardDetail {
        if (!supportsDashboardV1(serverVersion)) return getLegacyDashboard(uid)
        val root = getJson(
            "apis", "dashboard.grafana.app", "v1", "namespaces", namespace, "dashboards", uid,
        ).asObject("看板详情")
        return parseDashboardDetail(root)
    }

    fun listDataSources(): List<DataSourceSummary> {
        val root = getJson("api", "datasources") as? JsonArray
            ?: throw ApiException("数据源响应不是数组")
        return root.map { element ->
            val item = element.asObject("数据源")
            DataSourceSummary(
                uid = item.requiredString("uid", "数据源"),
                name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                type = item.requiredString("type", "数据源"),
            )
        }
    }

    fun queryPrometheus(
        dataSource: DataSourceSummary,
        expression: String,
        fromMillis: Long,
        toMillis: Long,
        instant: Boolean,
        refId: String = "A",
        format: String = "time_series",
    ): List<QuerySummary> {
        require(dataSource.type == "prometheus") { "只支持 Prometheus 数据源" }
        return queryDataSource(dataSource, expression, fromMillis, toMillis, instant, refId, format)
    }

    internal fun queryDataSource(
        dataSource: DataSourceSummary,
        expression: String,
        fromMillis: Long,
        toMillis: Long,
        instant: Boolean,
        refId: String,
        format: String,
        limit: Int = 1000,
        direction: String = "backward",
    ): List<QuerySummary> {
        require(dataSource.type in setOf("prometheus", "loki")) { "暂不支持该数据源" }
        require(expression.isNotBlank()) { "查询表达式不能为空" }
        require(toMillis >= fromMillis) { "结束时间不能早于开始时间" }
        val payload = buildJsonObject {
            put("from", fromMillis.toString())
            put("to", toMillis.toString())
            putJsonArray("queries") {
                add(buildJsonObject {
                    put("refId", refId)
                    putJsonObject("datasource") {
                        put("type", dataSource.type)
                        put("uid", dataSource.uid)
                    }
                    put("expr", expression)
                    if (dataSource.type == "loki") {
                        put("queryType", if (instant) "instant" else "range")
                        put("maxLines", limit.coerceIn(1, 5000))
                        put("direction", direction)
                    } else {
                        put("instant", instant)
                        put("range", !instant)
                        put("format", format)
                    }
                    put("intervalMs", 15_000)
                    put("maxDataPoints", 1_000)
                })
            }
        }
        val root = postJson(payload, "api", "ds", "query").asObject("查询")
        val results = root["results"] as? JsonObject
            ?: throw ApiException("查询响应缺少 results")
        return results.map { (refId, element) -> parseQueryResult(refId, element) }
    }

    fun listLabelValues(
        dataSource: DataSourceSummary,
        label: String,
        fromMillis: Long,
        toMillis: Long,
    ): List<String> {
        require(dataSource.type == "prometheus") { "变量取值只支持 Prometheus 数据源" }
        require(PROMETHEUS_LABEL.matches(label)) { "Prometheus 标签名无效" }
        require(toMillis >= fromMillis) { "结束时间不能早于开始时间" }
        val root = getJson(
            "api", "datasources", "proxy", "uid", dataSource.uid,
            "api", "v1", "label", label, "values",
            queryParameters = mapOf(
                "start" to (fromMillis / 1000).toString(),
                "end" to (toMillis / 1000).toString(),
            ),
        ).asObject("变量取值")
        val status = root["status"]?.jsonPrimitive?.contentOrNull
        if (status != "success") throw ApiException("变量取值失败")
        val data = root["data"] as? JsonArray
            ?: throw ApiException("变量取值响应缺少 data")
        return data.map { it.jsonPrimitive.content }
    }

    private fun listLegacyDashboards(): List<DashboardSummary> {
        val dashboards = mutableListOf<DashboardSummary>()
        var page = 1
        do {
            val items = getJson(
                "api", "search",
                queryParameters = mapOf(
                    "type" to "dash-db",
                    "limit" to "100",
                    "page" to page.toString(),
                ),
            ) as? JsonArray ?: throw ApiException("看板兼容列表响应不是数组")
            dashboards += items.map { element ->
                val item = element.asObject("看板兼容列表项")
                DashboardSummary(
                    uid = item.requiredString("uid", "看板"),
                    title = item["title"]?.jsonPrimitive?.contentOrNull
                        ?: item.requiredString("uid", "看板"),
                    folderUid = item["folderUid"]?.jsonPrimitive?.contentOrNull,
                    folderTitle = item["folderTitle"]?.jsonPrimitive?.contentOrNull,
                    description = item["description"]?.jsonPrimitive?.contentOrNull,
                )
            }
            page += 1
            if (page > 100) throw ApiException("看板兼容分页超过 100 页")
        } while (items.size == 100)
        return dashboards
    }

    private fun getLegacyDashboard(uid: String): DashboardDetail {
        val root = getJson("api", "dashboards", "uid", uid).asObject("看板兼容详情")
        val dashboard = root.requiredObject("dashboard", "看板兼容详情")
        return DashboardDetail(
            uid = dashboard.requiredString("uid", "看板"),
            title = dashboard["title"]?.jsonPrimitive?.contentOrNull
                ?: dashboard.requiredString("uid", "看板"),
            panelCount = (dashboard["panels"] as? JsonArray)?.size ?: 0,
            panels = parsePanels(dashboard),
            variables = parseDashboardVariables(dashboard),
            importInputs = parseDashboardInputs(dashboard),
            refresh = dashboard["refresh"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            timeFrom = (dashboard["time"] as? JsonObject)?.get("from")?.jsonPrimitive?.contentOrNull ?: "now-15m",
            timeTo = (dashboard["time"] as? JsonObject)?.get("to")?.jsonPrimitive?.contentOrNull ?: "now",
            timezone = dashboard["timezone"]?.jsonPrimitive?.contentOrNull ?: "browser",
        )
    }

    private fun parseDashboardSummary(element: JsonElement): DashboardSummary {
        val item = element.asObject("看板列表项")
        val metadata = item.requiredObject("metadata", "看板")
        val spec = item.requiredObject("spec", "看板")
        val uid = metadata.requiredString("name", "看板")
        val annotations = metadata["annotations"] as? JsonObject
        return DashboardSummary(
            uid = uid,
            title = spec["title"]?.jsonPrimitive?.contentOrNull ?: uid,
            folderUid = annotations?.get("grafana.app/folder")?.jsonPrimitive?.contentOrNull,
            description = spec["description"]?.jsonPrimitive?.contentOrNull,
        )
    }

    internal fun parseDashboardDetail(root: JsonObject): DashboardDetail {
        val metadata = root.requiredObject("metadata", "看板")
        val spec = root.requiredObject("spec", "看板")
        val uid = metadata.requiredString("name", "看板")
        return DashboardDetail(
            uid = uid,
            title = spec["title"]?.jsonPrimitive?.contentOrNull ?: uid,
            panelCount = (spec["panels"] as? JsonArray)?.size ?: 0,
            panels = parsePanels(spec),
            variables = parseDashboardVariables(spec),
            importInputs = parseDashboardInputs(spec),
            refresh = spec["refresh"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            timeFrom = (spec["time"] as? JsonObject)?.get("from")?.jsonPrimitive?.contentOrNull ?: "now-15m",
            timeTo = (spec["time"] as? JsonObject)?.get("to")?.jsonPrimitive?.contentOrNull ?: "now",
            timezone = spec["timezone"]?.jsonPrimitive?.contentOrNull ?: "browser",
        )
    }

    private fun parsePanels(parent: JsonObject, prefix: String = ""): List<PanelSummary> {
        val panels = parent["panels"] as? JsonArray ?: return emptyList()
        return panels.flatMapIndexed { index, element ->
            val panel = element.asObject("面板")
            val path = "$prefix$index"
            val id = panel["id"]?.jsonPrimitive?.contentOrNull ?: "panel-$path"
            val type = panel["type"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            val panelDataSource = panel["datasource"] as? JsonObject
            val targets = (panel["targets"] as? JsonArray).orEmpty().mapIndexed { targetIndex, targetElement ->
                val target = targetElement.asObject("查询目标")
                val dataSource = target["datasource"] as? JsonObject ?: panelDataSource
                QueryTarget(
                    refId = target["refId"]?.jsonPrimitive?.contentOrNull
                        ?: ('A'.code + targetIndex).toChar().toString(),
                    expression = target["expr"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    datasourceUid = dataSource?.get("uid")?.jsonPrimitive?.contentOrNull,
                    datasourceType = dataSource?.get("type")?.jsonPrimitive?.contentOrNull,
                    instant = when (target["queryType"]?.jsonPrimitive?.contentOrNull) {
                        "instant" -> true
                        "range" -> false
                        else -> target["instant"]?.jsonPrimitive?.booleanOrNull == true
                    },
                    maxLines = target["maxLines"]?.jsonPrimitive?.intOrNull ?: 1000,
                    direction = if (target["direction"]?.jsonPrimitive?.contentOrNull == "forward") "forward" else "backward",
                    hidden = target["hide"]?.jsonPrimitive?.booleanOrNull == true,
                    legendFormat = target["legendFormat"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    format = if (dataSource?.get("type")?.jsonPrimitive?.contentOrNull == "loki" && type == "table") "table"
                        else target["format"]?.jsonPrimitive?.contentOrNull?.ifBlank { "time_series" } ?: "time_series",
                )
            }
            val current = PanelSummary(
                id = id,
                title = panel["title"]?.jsonPrimitive?.contentOrNull ?: "未命名面板 $id",
                type = type,
                targets = targets,
                statConfig = parseStatConfig(panel),
                tableConfig = parseTableConfig(panel),
                barStacking = (panel["options"] as? JsonObject)?.get("stacking")
                    ?.jsonPrimitive?.contentOrNull ?: "none",
                repeatVariable = panel["repeat"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                collapsed = type == "row" && panel["collapsed"]?.jsonPrimitive?.booleanOrNull == true,
                gridPosition = parseGridPosition(panel),
                geo = if (type == "geomap") parseGeoConfig(panel["options"] as? JsonObject) else com.example.grafana_native.domain.GeoConfig(),
                mergeStates = (panel["options"] as? JsonObject)?.get("mergeValues")?.jsonPrimitive?.booleanOrNull != false,
                description = panel["description"]?.jsonPrimitive?.contentOrNull,
            )
            val children = parsePanels(panel, "$path-")
            listOf(current.copy(nestedPanelCount = children.size)) + children
        }
    }

    fun listVariableValues(
        dataSource: DataSourceSummary,
        query: String,
        fromMillis: Long,
        toMillis: Long,
        regex: String = "",
        sort: Int = 0,
    ): List<String> {
        val parsed = parsePrometheusVariableQuery(query)
        if (dataSource.type == "loki") {
            require(parsed is PrometheusVariableQuery.LabelValues) { "Loki 变量仅支持 label_values" }
            require(PROMETHEUS_LABEL.matches(parsed.label)) { "Loki 标签名无效" }
            val root = getJson(
                "api", "datasources", "proxy", "uid", dataSource.uid, "loki", "api", "v1", "label", parsed.label, "values",
                queryParameters = buildMap {
                    put("start", "${fromMillis}000000")
                    put("end", "${toMillis}000000")
                    parsed.metric?.let { put("query", it) }
                },
            ).asObject("Loki 标签")
            if (root["status"]?.jsonPrimitive?.contentOrNull != "success") throw ApiException("Loki 标签查询失败")
            val data = root["data"] as? JsonArray ?: throw ApiException("Loki 标签响应缺少 data")
            return postProcessVariableValues(data.mapNotNull { it.jsonPrimitive.contentOrNull }, regex, sort)
        }
        val values = when (parsed) {
            is PrometheusVariableQuery.LabelValues -> if (parsed.metric == null) {
                listLabelValues(dataSource, parsed.label, fromMillis, toMillis)
            } else {
                listLabelValuesWithMetric(dataSource, parsed.metric, parsed.label, fromMillis, toMillis)
            }
            is PrometheusVariableQuery.QueryResult -> queryResultValues(
                dataSource,
                parsed.expression,
                toMillis,
            )
        }
        return postProcessVariableValues(values, regex, sort)
    }

    private fun listLabelValuesWithMetric(
        dataSource: DataSourceSummary,
        metric: String,
        label: String,
        fromMillis: Long,
        toMillis: Long,
    ): List<String> {
        require(PROMETHEUS_LABEL.matches(label)) { "Prometheus 标签名无效" }
        val root = getJson(
            "api", "datasources", "proxy", "uid", dataSource.uid, "api", "v1", "series",
            queryParameters = mapOf(
                "match[]" to metric,
                "start" to (fromMillis / 1000).toString(),
                "end" to (toMillis / 1000).toString(),
            ),
        ).asObject("标签序列")
        if (root["status"]?.jsonPrimitive?.contentOrNull != "success") {
            throw ApiException("标签序列查询失败")
        }
        val data = root["data"] as? JsonArray ?: throw ApiException("标签序列响应缺少 data")
        return data.mapNotNull { element ->
            (element as? JsonObject)?.get(label)?.jsonPrimitive?.contentOrNull
        }
    }

    private fun queryResultValues(
        dataSource: DataSourceSummary,
        expression: String,
        toMillis: Long,
    ): List<String> {
        val results = queryPrometheus(
            dataSource = dataSource,
            expression = expression,
            fromMillis = toMillis,
            toMillis = toMillis,
            instant = true,
            refId = "StandardVariableQuery",
            format = "table",
        )
        return results.flatMap { it.frames }.flatMap { frame ->
            val labeledFields = frame.fields.filter { it.labels.isNotEmpty() }
            if (labeledFields.isNotEmpty()) {
                labeledFields.map { field ->
                    field.labels.entries.joinToString(prefix = "{", postfix = "}") {
                        "${it.key}=\"${it.value}\""
                    }
                }
            } else {
                frame.fields.firstOrNull { it.type != "time" }?.values.orEmpty().mapNotNull { cell ->
                    when (cell) {
                        null -> null
                        is NumberCell -> cell.value.toString()
                        is TextCell -> cell.value
                        is TimeCell -> cell.value.toString()
                        is BooleanCell -> cell.value.toString()
                    }
                }
            }
        }
    }

    private fun parseGeoConfig(options: JsonObject?): com.example.grafana_native.domain.GeoConfig {
        val layers = (options?.get("layers") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val layer = layers.firstOrNull { it["type"]?.jsonPrimitive?.contentOrNull == "markers" }
        val location = layer?.get("location") as? JsonObject
        val style = (layer?.get("config") as? JsonObject)?.get("style") as? JsonObject
        val view = options?.get("view") as? JsonObject
        return com.example.grafana_native.domain.GeoConfig(
            view = com.example.grafana_native.domain.GeoView(
                id = view?.get("id")?.jsonPrimitive?.contentOrNull ?: "fit",
                latitude = view?.get("lat")?.jsonPrimitive?.doubleOrNull,
                longitude = view?.get("lon")?.jsonPrimitive?.doubleOrNull,
                zoom = view?.get("zoom")?.jsonPrimitive?.doubleOrNull,
            ),
            latitude = location?.get("latitude")?.jsonPrimitive?.contentOrNull ?: "latitude",
            longitude = location?.get("longitude")?.jsonPrimitive?.contentOrNull ?: "longitude",
            label = (style?.get("text") as? JsonObject)?.get("field")?.jsonPrimitive?.contentOrNull,
            color = (style?.get("color") as? JsonObject)?.get("fixed")?.jsonPrimitive?.contentOrNull,
            mode = if (layer == null && layers.isNotEmpty()) "unsupported" else location?.get("mode")?.jsonPrimitive?.contentOrNull ?: "auto",
        )
    }

    private fun parseGridPosition(panel: JsonObject): GridPosition {
        val grid = panel["gridPos"] as? JsonObject
        return GridPosition(
            x = grid?.get("x")?.jsonPrimitive?.intOrNull ?: 0,
            y = grid?.get("y")?.jsonPrimitive?.intOrNull ?: 0,
            width = grid?.get("w")?.jsonPrimitive?.intOrNull?.coerceIn(1, 24) ?: 24,
            height = grid?.get("h")?.jsonPrimitive?.intOrNull?.coerceAtLeast(1) ?: 8,
        )
    }

    private fun parseTableConfig(panel: JsonObject): TableConfig {
        if (panel["type"]?.jsonPrimitive?.contentOrNull !in setOf("table", "geomap") &&
            (panel["transformations"] as? JsonArray).orEmpty().none { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull == "rowsToFields" }
        ) return TableConfig()
        val operations = mutableListOf<TableOperation>()
        val unsupported = mutableListOf<String>()
        (panel["transformations"] as? JsonArray).orEmpty().forEach { element ->
            val transformation = element.asObject("Table 转换")
            if (transformation["disabled"]?.jsonPrimitive?.booleanOrNull == true) return@forEach
            val id = transformation["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val options = transformation["options"] as? JsonObject
            when (id) {
                "convertFieldType" -> {
                    val conversions = (options?.get("conversions") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                    val fields = conversions.mapNotNull { conversion ->
                        if (conversion["destinationType"]?.jsonPrimitive?.contentOrNull == "number") {
                            conversion["targetField"]?.jsonPrimitive?.contentOrNull
                        } else null
                    }
                    if (fields.size != conversions.size) unsupported += "暂不支持该字段类型转换"
                    else operations += com.example.grafana_native.domain.ConvertNumbers(fields.toSet())
                }
                "merge" -> operations += MergeFrames
                "filterFieldsByName" -> {
                    val names = (options?.get("exclude") as? JsonObject)?.get("names") as? JsonArray
                    if (names == null) unsupported += "暂不支持该字段过滤条件"
                    else operations += OrganizeConfig(exclude = names.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet())
                }
                "sortBy" -> (options?.get("sort") as? JsonArray).orEmpty().asReversed().forEach { entry ->
                    val sort = entry.jsonObject
                    operations += SortFields(sort["field"]?.jsonPrimitive?.contentOrNull.orEmpty(), sort["desc"]?.jsonPrimitive?.booleanOrNull == true)
                }
                "rowsToFields" -> {
                    val names = (options?.get("mappings") as? JsonArray).orEmpty().associate {
                        it.jsonObject["handlerKey"]?.jsonPrimitive?.contentOrNull to it.jsonObject["fieldName"]?.jsonPrimitive?.contentOrNull
                    }
                    operations += RowsToFields(names["field.name"].orEmpty(), names["field.value"].orEmpty())
                }
                "timeSeriesTable" -> operations += SeriesTable(options.orEmpty().mapValues { (_, item) ->
                    (item as? JsonObject)?.get("stat")?.jsonPrimitive?.contentOrNull ?: "lastNotNull"
                })
                "groupingToMatrix" -> operations += GroupMatrix(
                    options?.get("rowField")?.jsonPrimitive?.contentOrNull.orEmpty(),
                    options?.get("columnField")?.jsonPrimitive?.contentOrNull.orEmpty(),
                    options?.get("valueField")?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                "labelsToFields" -> operations += LabelsToFields(
                    rows = options?.get("mode")?.jsonPrimitive?.contentOrNull == "rows",
                    keepLabels = (options?.get("keepLabels") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull },
                    valueLabel = options?.get("valueLabel")?.jsonPrimitive?.contentOrNull,
                )
                "organize" -> {
                    val exclude = (options?.get("excludeByName") as? JsonObject)
                        ?.filterValues { it.jsonPrimitive.booleanOrNull == true }?.keys.orEmpty()
                    val order = (options?.get("indexByName") as? JsonObject)
                        ?.mapNotNull { (name, index) -> index.jsonPrimitive.intOrNull?.let { name to it } }
                        ?.toMap().orEmpty()
                    val rename = (options?.get("renameByName") as? JsonObject)
                        ?.mapNotNull { (name, renamed) ->
                            renamed.jsonPrimitive.contentOrNull?.let { name to it }
                        }?.toMap().orEmpty()
                    operations += OrganizeConfig(exclude, order, rename)
                }
                else -> unsupported += "未知转换 $id"
            }
        }
        return TableConfig(
            operations = operations,
            unsupportedReason = unsupported.joinToString().takeIf { it.isNotBlank() },
        )
    }

    private fun parseSteps(steps: JsonArray?) = steps?.map { element ->
        val step = element.asObject("Stat 阈值")
        StatThreshold(step["value"]?.jsonPrimitive?.doubleOrNull, step["color"]?.jsonPrimitive?.contentOrNull ?: "primary")
    }

    private fun parseOverrides(config: JsonObject?) = (config?.get("overrides") as? JsonArray).orEmpty().mapNotNull { entry ->
        val rule = entry as? JsonObject ?: return@mapNotNull null
        val matcher = rule["matcher"] as? JsonObject ?: return@mapNotNull null
        val id = matcher["id"]?.jsonPrimitive?.contentOrNull
        if (id !in setOf("byName", "byRegexp", "byFrameRefID", "byType")) return@mapNotNull null
        val option = (matcher["options"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val regex = if (id == "byRegexp") try {
            if (option.startsWith('/') && option.endsWith("/i") && option.length >= 3) {
                Regex(option.substring(1, option.length - 2), RegexOption.IGNORE_CASE)
            } else Regex(option.removeSurrounding("/"))
        } catch (_: IllegalArgumentException) {
            return@mapNotNull null
        } else null
        val props = (rule["properties"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .associate { it["id"]?.jsonPrimitive?.contentOrNull to it["value"] }
        val color = props["color"] as? JsonObject
        val mode = color?.get("mode")?.jsonPrimitive?.contentOrNull
        val thresholds = props["thresholds"] as? JsonObject
        com.example.grafana_native.domain.FieldOverride(
            name = option.takeIf { id == "byName" }, regex = regex,
            type = option.takeIf { id == "byType" },
            refId = option.takeIf { id == "byFrameRefID" },
            min = props["min"]?.jsonPrimitive?.doubleOrNull,
            max = props["max"]?.jsonPrimitive?.doubleOrNull,
            percentage = thresholds?.let { it["mode"]?.jsonPrimitive?.contentOrNull == "percentage" },
            unit = props["unit"]?.jsonPrimitive?.contentOrNull,
            decimals = props["decimals"]?.jsonPrimitive?.intOrNull,
            thresholds = parseSteps(thresholds?.get("steps") as? JsonArray),
            colorMode = mode,
            fixedColor = color?.get("fixedColor")?.jsonPrimitive?.contentOrNull?.takeIf { mode == "fixed" },
        )
    }

    private fun parseStatConfig(panel: JsonObject): StatConfig {
        val type = panel["type"]?.jsonPrimitive?.contentOrNull
        if (type !in setOf("stat", "timeseries", "gauge", "table", "barchart", "piechart", "state-timeline", "geomap")) return StatConfig()
        val options = panel["options"] as? JsonObject
        val reduce = options?.get("reduceOptions") as? JsonObject
        val calcs = (reduce?.get("calcs") as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.contentOrNull
        }.orEmpty().ifEmpty { listOf("lastNotNull") }
        val defaults = (panel["fieldConfig"] as? JsonObject)?.get("defaults") as? JsonObject
        val thresholds = (defaults?.get("thresholds") as? JsonObject)?.get("steps") as? JsonArray
        val mappings = defaults?.get("mappings") as? JsonArray
        val unsupported = mutableListOf<String>()
        val thresholdMode = (defaults?.get("thresholds") as? JsonObject)?.get("mode")
            ?.jsonPrimitive?.contentOrNull
        if (thresholdMode != null && thresholdMode !in setOf("absolute", "percentage")) unsupported += "未知阈值模式"
        val parsedMappings = mutableListOf<StatMapping>()
        mappings?.forEach { element ->
            val mapping = element.asObject("Stat 映射")
            val text = mapping["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val color = mapping["color"]?.jsonPrimitive?.contentOrNull
            when (mapping["type"]?.jsonPrimitive?.contentOrNull) {
                "value" -> {
                    val values = mapping["options"] as? JsonObject ?: mapping["value"] as? JsonObject
                    values?.forEach { (key, settings) ->
                        val number = key.toDoubleOrNull()
                        val result = settings as? JsonObject
                        if (number == null) unsupported += "非数值映射 $key" else {
                            parsedMappings += StatMapping("value", value = number,
                                text = result?.get("text")?.jsonPrimitive?.contentOrNull ?: text.ifBlank { key },
                                color = result?.get("color")?.jsonPrimitive?.contentOrNull ?: color)
                        }
                    }
                }
                "range" -> {
                    val from = mapping["from"]?.jsonPrimitive?.doubleOrNull
                    val to = mapping["to"]?.jsonPrimitive?.doubleOrNull
                    if (from == null || to == null) unsupported += "缺少边界的范围映射" else {
                        parsedMappings += StatMapping("range", from = from, to = to, text = text, color = color)
                    }
                }
                "special" -> {
                    if (mapping["value"]?.jsonPrimitive?.contentOrNull == "null") {
                        parsedMappings += StatMapping("special", text = text, color = color)
                    } else {
                        unsupported += "未支持的特殊映射"
                    }
                }
                else -> unsupported += "未知映射类型"
            }
        }
        return StatConfig(
            calcs = calcs,
            unit = defaults?.get("unit")?.jsonPrimitive?.contentOrNull.orEmpty(),
            decimals = defaults?.get("decimals")?.jsonPrimitive?.intOrNull,
            min = defaults?.get("min")?.jsonPrimitive?.doubleOrNull,
            max = defaults?.get("max")?.jsonPrimitive?.doubleOrNull,
            thresholds = parseSteps(thresholds).orEmpty(),
            percentage = thresholdMode == "percentage",
            colorMode = (defaults?.get("color") as? JsonObject)?.get("mode")?.jsonPrimitive?.contentOrNull,
            fixedColor = (defaults?.get("color") as? JsonObject)?.takeIf { it["mode"]?.jsonPrimitive?.contentOrNull == "fixed" }
                ?.get("fixedColor")?.jsonPrimitive?.contentOrNull,
            overrides = parseOverrides(panel["fieldConfig"] as? JsonObject),
            mappings = parsedMappings,
            unsupportedReason = unsupported.distinct().joinToString().takeIf { it.isNotBlank() },
        )
    }

    private fun parseQueryResult(refId: String, element: JsonElement): QuerySummary {
        val result = element.asObject("查询结果")
        val error = result["error"]?.jsonPrimitive?.contentOrNull
        val status = result["status"]?.jsonPrimitive?.intOrNull
        if (!error.isNullOrBlank() || status != null && status >= 400) {
            throw ApiException("查询 $refId 返回错误，未使用其结果")
        }
        val frames = result["frames"] as? JsonArray ?: JsonArray(emptyList())
        var pointCount = 0
        var numericValueCount = 0
        var minimumValue: Double? = null
        var maximumValue: Double? = null
        var nullValueCount = 0
        var nonFiniteValueCount = 0
        val numericSeries = mutableListOf<NumericSeries>()
        val dataFrames = mutableListOf<DataFrame>()
        frames.forEach { frameElement ->
            val frame = frameElement.asObject("数据帧")
            val data = frame["data"] as? JsonObject
            val values = data?.get("values") as? JsonArray
            if (values != null) {
                val fields = frame["schema"]?.asObject("数据帧 schema")?.get("fields") as? JsonArray
                if (fields != null && fields.size != values.size) {
                    throw ApiException("查询 $refId 的字段与列数不一致")
                }
                val numericColumns = fields?.mapIndexedNotNull { index, field ->
                    val type = (field as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                    if (type == "number") index else null
                }.orEmpty()
                val timeColumn = fields?.indexOfFirst { field ->
                    (field as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull == "time"
                } ?: -1
                val timestamps = if (timeColumn >= 0) {
                    (values[timeColumn] as? JsonArray)?.map { value ->
                        value.jsonPrimitive.longOrNull
                            ?: throw ApiException("查询 $refId 包含无效时间值")
                    } ?: throw ApiException("查询 $refId 的时间列无效")
                } else {
                    emptyList()
                }
                val schema = frame["schema"] as? JsonObject
                val frameRefId = schema?.get("refId")?.jsonPrimitive?.contentOrNull ?: refId
                val frameName = schema?.get("name")?.jsonPrimitive?.contentOrNull ?: frameRefId
                dataFrames += DataFrame(
                    refId = frameRefId,
                    name = frameName,
                    fields = values.mapIndexed { fieldIndex, column ->
                        val field = fields?.getOrNull(fieldIndex) as? JsonObject
                        val type = field?.get("type")?.jsonPrimitive?.contentOrNull ?: "string"
                        val name = field?.get("name")?.jsonPrimitive?.contentOrNull ?: "$frameRefId-$fieldIndex"
                        val cells = (column as? JsonArray)?.map { value -> parseCell(value, type) }
                            ?: throw ApiException("查询 $refId 包含无效数据列")
                        DataField(
                            name = name,
                            type = type,
                            values = cells,
                            labels = (field?.get("labels") as? JsonObject)
                                ?.mapNotNull { (key, value) -> value.jsonPrimitive.contentOrNull?.let { key to it } }
                                ?.toMap().orEmpty(),
                        )
                    },
                )
                values.mapIndexed { index, column ->
                    val columnValues = column as? JsonArray
                        ?: throw ApiException("查询 $refId 包含无效数据列")
                    if (index in numericColumns) {
                        val numericValues = columnValues.map { value ->
                            if (value is JsonNull) {
                                nullValueCount += 1
                                null
                            } else {
                                value.jsonPrimitive.doubleOrNull
                                    ?: throw ApiException("查询 $refId 的数值字段包含无效值")
                            }
                        }
                        val field = fields?.getOrNull(index) as? JsonObject
                        val fieldName = field?.get("name")?.jsonPrimitive?.contentOrNull ?: "$refId-$index"
                        val fieldLabels = (field?.get("labels") as? JsonObject)
                            ?.mapNotNull { (key, value) -> value.jsonPrimitive.contentOrNull?.let { key to it } }
                            ?.toMap().orEmpty()
                        numericSeries += NumericSeries(refId, fieldName, numericValues, timestamps, fieldLabels)
                        numericValues.forEach { number ->
                            if (number == null) return@forEach
                            if (number.isFinite()) {
                                numericValueCount += 1
                                minimumValue = minimumValue?.let { minOf(it, number) } ?: number
                                maximumValue = maximumValue?.let { maxOf(it, number) } ?: number
                            } else {
                                nonFiniteValueCount += 1
                            }
                        }
                    }
                    columnValues.size
                }.distinct().let { sizes ->
                    if (sizes.size > 1) throw ApiException("查询 $refId 的数据列长度不一致")
                }
                pointCount += (values.firstOrNull() as? JsonArray)?.size ?: 0
            }
        }
        return QuerySummary(
            refId = refId,
            frameCount = frames.size,
            pointCount = pointCount,
            numericValueCount = numericValueCount,
            minimumValue = minimumValue,
            maximumValue = maximumValue,
            nullValueCount = nullValueCount,
            nonFiniteValueCount = nonFiniteValueCount,
            series = numericSeries,
            frames = dataFrames,
        )
    }

    private fun parseCell(value: JsonElement, type: String): CellValue? {
        if (value is JsonNull) return null
        return when (type) {
            "number" -> NumberCell(value.jsonPrimitive.doubleOrNull ?: throw ApiException("数值字段无效"))
            "time" -> TimeCell(value.jsonPrimitive.longOrNull ?: throw ApiException("时间字段无效"))
            "boolean" -> BooleanCell(value.jsonPrimitive.booleanOrNull ?: throw ApiException("布尔字段无效"))
            else -> TextCell(if (value is JsonObject || value is JsonArray) value.toString() else value.jsonPrimitive.content)
        }
    }

    private fun getJson(vararg path: String, queryParameters: Map<String, String> = emptyMap()): JsonElement {
        val request = requestBuilder(buildUrl(path.toList(), queryParameters)).get().build()
        return executeJson(request)
    }

    private fun postJson(payload: JsonObject, vararg path: String): JsonElement {
        val body = json.encodeToString(JsonObject.serializer(), payload)
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = requestBuilder(buildUrl(path.toList(), emptyMap())).post(body).build()
        return executeJson(request)
    }

    private fun requestBuilder(url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private fun executeJson(request: Request): JsonElement {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ApiException.fromStatus(response.code)
            val responseBody = response.body ?: throw ApiException("接口返回空响应")
            val contentType = responseBody.contentType()
            if (contentType?.subtype != "json" && contentType?.subtype?.endsWith("+json") != true) {
                throw ApiException("接口未返回 JSON，可能进入了登录页")
            }
            val payload = responseBody.string()
            if (payload.isBlank()) throw ApiException("接口返回空响应")
            return try {
                json.parseToJsonElement(payload)
            } catch (_: IllegalArgumentException) {
                throw ApiException("接口返回了无效 JSON")
            }
        }
    }

    private fun buildUrl(path: List<String>, queryParameters: Map<String, String>): HttpUrl {
        val builder = baseUrl.newBuilder().query(null).fragment(null)
        path.forEach(builder::addPathSegment)
        queryParameters.forEach(builder::addQueryParameter)
        return builder.build()
    }

    private fun JsonElement.asObject(context: String): JsonObject = this as? JsonObject
        ?: throw ApiException("$context 响应结构无效")

    private fun JsonObject.requiredObject(key: String, context: String): JsonObject =
        this[key] as? JsonObject ?: throw ApiException("$context 缺少 $key")

    private fun JsonObject.requiredString(key: String, context: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw ApiException("$context 缺少 $key")

    companion object {
        private val PROMETHEUS_LABEL = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

        private fun supportsDashboardV1(version: String?): Boolean {
            val major = version?.substringBefore('.')?.toIntOrNull() ?: return true
            return major >= 13
        }

        internal fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        internal fun normalizeBaseUrl(value: String): String = parseHttpsBase(value).toString()

        internal fun normalizeToken(value: String): String {
            val token = value.trim()
            require(token.isNotEmpty()) { "Token 不能为空" }
            require(token.all { it.code in 33..126 }) {
                "Token 只能包含非空白的可见 ASCII 字符"
            }
            return token
        }

        private fun parseHttpsBase(value: String): HttpUrl {
            val parsed = value.trim().toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Grafana 地址无效")
            require(parsed.scheme == "https") { "Grafana 地址必须使用 HTTPS" }
            require(parsed.username.isEmpty() && parsed.password.isEmpty()) { "地址不能包含用户信息" }
            require(parsed.query == null && parsed.fragment == null) { "地址不能包含查询参数或片段" }
            val builder = HttpUrl.Builder().scheme("https").host(parsed.host).port(parsed.port)
            parsed.pathSegments.filter { it.isNotEmpty() }.forEach(builder::addPathSegment)
            return builder.build()
        }
    }
}

class ApiException(
    override val message: String,
    val httpStatus: Int? = null,
) : Exception(message) {
    companion object {
        fun fromStatus(status: Int): ApiException {
            val message = when (status) {
                400 -> "请求字段或查询语法无效（400）"
                401 -> "认证失败或 Token 已过期（401）"
                403 -> "当前身份没有所需权限（403）"
                404 -> "接口或资源不存在（404）"
                429 -> "请求受到限流（429）"
                in 500..599 -> "Grafana 服务端错误（$status）"
                else -> "Grafana 请求失败（$status）"
            }
            return ApiException(message, status)
        }
    }
}
