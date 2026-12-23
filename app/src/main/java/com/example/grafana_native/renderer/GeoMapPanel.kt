package com.example.grafana_native.renderer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.grafana_native.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

internal data class GeoPoint(val lat: Double, val lon: Double, val name: String)
internal data class Locations(val points: List<GeoPoint>, val invalid: Int = 0, val error: String? = null)

internal fun geoPoints(results: List<QuerySummary>, panel: PanelSummary): Locations {
    val geo = panel.geo
    if (geo.mode !in setOf("auto", "coords")) return Locations(emptyList(), error = "地图需要经纬度标记图层")
    val table = evaluateTables(results.map { it.asPrometheusTable() }, panel.tableConfig)
    if (table.error != null) return Locations(emptyList(), error = table.error)
    val points = linkedSetOf<GeoPoint>()
    var invalid = 0
    for (frame in table.tables) {
        fun column(vararg names: String) = names.firstNotNullOfOrNull { name -> frame.fields.find { it.name.equals(name, true) } }
        val lat = column(geo.latitude, "latitude", "lat")
        val lon = column(geo.longitude, "longitude", "lon", "lng")
        val label = column(geo.label.orEmpty(), "nodename", "hostname", "node", "instance", "name", "city")
        fun number(cell: CellValue?) = when (cell) {
            is NumberCell -> cell.value
            is TextCell -> cell.value.trim().toDoubleOrNull()
            else -> null
        }
        repeat(frame.fields.maxOfOrNull { it.values.size } ?: 0) { index ->
            val y = number(lat?.values?.getOrNull(index))
            val x = number(lon?.values?.getOrNull(index))
            if (x == null || y == null || x !in -180.0..180.0 || y !in -90.0..90.0) {
                invalid++
            } else {
                val name = (label?.values?.getOrNull(index) as? TextCell)?.value?.takeIf { it.isNotBlank() }
                points += GeoPoint(y, x, name ?: "位置 ${points.size + 1}")
            }
        }
    }
    return Locations(points.toList(), invalid)
}

internal fun mercatorY(lat: Double): Double =
    (0.5 - asinh(tan(Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878)))) / (2 * PI)).coerceIn(0.0, 1.0)

internal data class MapViewport(val width: Double, val height: Double, val cx: Double, val cy: Double, val world: Double) {
    val left get() = width / 2 - cx * world
    val top get() = height / 2 - cy * world
    fun x(lon: Double): Double {
        val dx = (lon + 180) / 360 - cx
        return width / 2 + (dx - round(dx)) * world
    }
    fun y(lat: Double) = top + mercatorY(lat) * world
}

internal fun mapViewport(points: List<GeoPoint>, view: GeoView, width: Double, height: Double): MapViewport {
    val lon = view.longitude?.takeIf { it in -180.0..180.0 }
    val lat = view.latitude?.takeIf { it in -90.0..90.0 }
    if (view.id != "fit" && lon != null && lat != null) {
        val zoom = view.zoom?.takeIf { it.isFinite() }?.coerceIn(0.0, 18.0) ?: 1.0
        val cx = (lon + 180) / 360
        val cy = mercatorY(lat)
        val world = max(width, 256 * 2.0.pow(zoom))
        val base = MapViewport(width, height, cx, cy, world)
        val edge = points.maxOf { point ->
            max(abs(base.x(point.lon) - width / 2) / (width / 2 - 16).coerceAtLeast(1.0),
                abs(base.y(point.lat) - height / 2) / (height / 2 - 16).coerceAtLeast(1.0))
        }
        return if (edge > 1 && zoom <= 1) base.copy(world = max(width, world / edge)) else base
    }
    val xs = points.map { (it.lon + 180) / 360 }.sorted()
    val gaps = (xs + (xs.first() + 1)).zipWithNext { a, b -> b - a }
    val gap = gaps.indices.maxBy { gaps[it] }
    val span = 1 - gaps[gap]
    val center = (xs[(gap + 1) % xs.size] + span / 2) % 1
    val north = mercatorY(points.maxOf { it.lat })
    val south = mercatorY(points.minOf { it.lat })
    val world = min(width / max(span * 1.25, 1.0 / 32), height / max((south - north) * 1.3, 1.0 / 32))
    return MapViewport(width, height, center, (north + south) / 2, world)
}

@Composable
internal fun GeoMapPanel(results: List<QuerySummary>, panel: PanelSummary) {
    val locations = remember(results, panel) { geoPoints(results, panel) }
    val points = locations.points
    val colors = MaterialTheme.colorScheme
    if (points.isEmpty()) {
        Text(locations.error ?: "没有有效的经纬度，请检查坐标字段", color = colors.onSurfaceVariant)
        return
    }
    val context = LocalContext.current
    val land by produceState<ImageBitmap?>(null, context) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("land.png").use { stream ->
                val bitmap = BitmapFactory.decodeStream(stream)
                val mask = bitmap.extractAlpha()
                bitmap.recycle()
                mask.asImageBitmap()
            }
        }
    }
    var selected by remember(points) { mutableIntStateOf(-1) }
    var zoom by remember(points) { mutableFloatStateOf(1f) }
    val saved = panel.geo.view
    val hasView = saved.id != "fit" && saved.latitude != null && saved.longitude != null
    var overview by remember(saved) { mutableStateOf(!hasView) }
    val focus = points.getOrNull(selected)
    val marker = panel.geo.color?.let { panelColor(it) } ?: colors.primary
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.65f)) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val width = maxWidth.value.toDouble()
            val height = maxHeight.value.toDouble()
            val base = remember(points, saved, overview, width, height) {
                mapViewport(points, if (overview) GeoView() else saved, width, height)
            }
            val target = base.copy(
                cx = focus?.let { (it.lon + 180) / 360 } ?: base.cx,
                cy = focus?.let { mercatorY(it.lat) } ?: base.cy,
                world = base.world * zoom,
            )
            var view by remember(width, height) { mutableStateOf(target) }
            LaunchedEffect(target) {
                val start = view
                if (start == target) return@LaunchedEffect
                val dx = target.cx - start.cx
                androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(320)) { t, _ ->
                    view = start.copy(
                        cx = (start.cx + (dx - round(dx)) * t + 1) % 1,
                        cy = start.cy + (target.cy - start.cy) * t,
                        world = start.world * (target.world / start.world).pow(t.toDouble()),
                    )
                }
                view = target
            }
            val pixels = density.density
            val positions = points.map { point ->
                Offset((view.x(point.lon) * pixels).toFloat(), (view.y(point.lat) * pixels).toFloat())
            }
            Canvas(Modifier.fillMaxSize().testTag("geoMap").semantics { contentDescription = "地图，${points.size} 个位置" }
                .pointerInput(positions) {
                    detectTapGestures { tap ->
                        val closest = positions.indices.minBy { (positions[it] - tap).getDistance() }
                        if ((positions[closest] - tap).getDistance() < 24.dp.toPx()) selected = closest
                    }
                }) {
                clipRect {
                    drawRect(colors.surfaceVariant)
                    land?.let { image ->
                        val side = (view.world * pixels).roundToInt().coerceAtLeast(1)
                        val left = (view.left * pixels).roundToInt()
                        val top = (view.top * pixels).roundToInt()
                        for (turn in -1..1) {
                            val offset = left + turn * side
                            if (offset >= size.width || offset + side <= 0) continue
                            drawImage(image, dstOffset = IntOffset(offset, top), dstSize = IntSize(side, side),
                                colorFilter = ColorFilter.tint(colors.outline.copy(alpha = .57f)))
                        }
                    }
                    for (i in positions.indices.sortedBy { it == selected }) {
                        val radius = if (i == selected) 8.dp.toPx() else 5.dp.toPx()
                        drawCircle(colors.surface, radius + 2.dp.toPx(), positions[i])
                        drawCircle(marker, radius, positions[i])
                    }
                }
            }
            if (land == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${points.size} 个位置", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (hasView && overview) TextButton(onClick = { overview = false; zoom = 1f; selected = -1 }) { Text("原视图") }
            TextButton(onClick = { overview = true; zoom = 1f; selected = -1 }) { Text("全览") }
            TextButton(onClick = { zoom = max(1f, zoom / 2) }, enabled = zoom > 1) { Text("缩小") }
            TextButton(onClick = { zoom = min(8f, zoom * 2) }, enabled = zoom < 8) { Text("放大") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            points.forEachIndexed { index, point ->
                FilterChip(index == selected, { selected = index }, label = { Text(point.name) })
            }
        }
        if (focus != null) Text("${focus.name} · ${ValueFormatter.format(focus.lat, "", 4)}°, ${ValueFormatter.format(focus.lon, "", 4)}°",
            style = MaterialTheme.typography.bodySmall)
        if (locations.invalid > 0) Text("已跳过 ${locations.invalid} 行无效坐标", style = MaterialTheme.typography.bodySmall)
        Text("Natural Earth · 离线底图", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}
