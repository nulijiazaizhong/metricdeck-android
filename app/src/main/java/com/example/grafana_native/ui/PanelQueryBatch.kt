package com.example.grafana_native.ui

import com.example.grafana_native.data.remote.GrafanaApiClient
import com.example.grafana_native.domain.DataSourceSummary
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.renderer.asPrometheusTable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

internal class PanelQueryBatch(
    private val scope: CoroutineScope,
    private val api: GrafanaApiClient,
    private val from: Long,
    private val to: Long,
) {
    private data class Key(val type: String, val uid: String, val expression: String, val instant: Boolean, val format: String, val limit: Int, val direction: String)
    private val calls = mutableMapOf<Key, Deferred<Result<List<QuerySummary>>>>()

    suspend fun query(
        source: DataSourceSummary, expression: String, instant: Boolean, refId: String, format: String = "time_series",
        limit: Int = 1000, direction: String = "backward",
    ): List<QuerySummary> {
        val key = Key(source.type, source.uid, expression, instant, format, limit, direction)
        val call = synchronized(calls) {
            calls.getOrPut(key) {
                scope.async(Dispatchers.IO) {
                    try {
                        val results = api.queryDataSource(source, expression, from, to, instant, refId, format, limit, direction)
                            .map { it.copy(fromMillis = from, toMillis = to) }
                        val tabular = if (source.type == "loki") instant else format == "table"
                        Result.success(if (tabular) results.map { it.asPrometheusTable() } else results)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
            }
        }
        return call.await().getOrThrow().map { result ->
            val mapped = if (result.refId == refId) result else result.copy(
                refId = refId,
                series = result.series.map { it.copy(refId = refId) },
                frames = result.frames.map { frame ->
                    frame.copy(refId = refId, name = if (frame.name == result.refId) refId else frame.name)
                },
            )
            if (source.type != "loki" || !instant) mapped else mapped.copy(frames = mapped.frames.map { frame ->
                frame.copy(fields = frame.fields.map { field ->
                    if (field.type == "number" && field.name == "Value") field.copy(name = "Value #$refId") else field
                })
            })
        }
    }
}
