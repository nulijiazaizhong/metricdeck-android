package com.example.grafana_native

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.grafana_native.domain.*
import com.example.grafana_native.renderer.GeoMapPanel
import com.example.grafana_native.renderer.StateTimelinePanel
import com.example.grafana_native.ui.theme.GrafanaNativeTheme
import org.junit.Rule
import org.junit.Test

class MonitoringPanelUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun offlineCoastlinesMatchMercatorReferencePoints() {
        val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets
        val map = assets.open("land.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        try {
            fun land(lat: Double, lon: Double): Boolean {
                val x = ((lon + 180) / 360 * map.width).toInt()
                val y = (com.example.grafana_native.renderer.mercatorY(lat) * map.height).toInt()
                return android.graphics.Color.alpha(map.getPixel(x, y)) > 127
            }
            org.junit.Assert.assertEquals(map.width, map.height)
            org.junit.Assert.assertFalse(land(71.0, -140.0))
            org.junit.Assert.assertTrue(land(67.0, -40.0))
            org.junit.Assert.assertTrue(land(35.0, 105.0))
            org.junit.Assert.assertTrue(land(40.0, -100.0))
            org.junit.Assert.assertFalse(land(30.0, 150.0))
            org.junit.Assert.assertTrue(land(-25.0, 134.0))
        } finally { map.recycle() }
    }

    @Test
    fun markerSelectionAndOverview() {
        val frame = DataFrame("A", "locations", listOf(
            DataField("latitude", "number", listOf(NumberCell(20.0))),
            DataField("longitude", "number", listOf(NumberCell(100.0))),
            DataField("node", "string", listOf(TextCell("sample"))),
        ))
        compose.setContent {
            GrafanaNativeTheme {
                GeoMapPanel(listOf(QuerySummary("A", 1, 1, frames = listOf(frame))), PanelSummary("1", "map", "geomap", emptyList()))
            }
        }
        compose.waitUntil(5000) { compose.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isEmpty() }
        val map = compose.onNodeWithTag("geoMap")
        val registry = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureMap") == "true") {
            java.io.File(registry.targetContext.cacheDir, "synthetic-map.png").outputStream().use {
                map.captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        map.performTouchInput { click(center) }
        compose.onNodeWithText("sample · 20°, 100°").assertIsDisplayed()
        compose.onNodeWithText("放大").performClick()
        compose.onNodeWithText("缩小").assertIsEnabled()
        compose.onNodeWithText("全览").performClick()
        compose.onNodeWithText("缩小").assertIsNotEnabled()
        compose.onNodeWithText("sample · 20°, 100°").assertDoesNotExist()
    }

    @Test
    fun cursorSelectsMappedStateWithoutExposingLabels() {
        val values = NumericSeries("A", "Health", listOf(0.0, 1.0), listOf(0L, 10000L), mapOf("secretLabel" to "hidden"))
        val config = StatConfig(mappings = listOf(StatMapping("value", 0.0, text = "停机", color = "red"),
            StatMapping("value", 1.0, text = "在线", color = "green")))
        compose.setContent {
            GrafanaNativeTheme {
                StateTimelinePanel(listOf(QuerySummary("A", 1, 2, series = listOf(values), fromMillis = 0, toMillis = 20000)),
                    PanelSummary("1", "time", "state-timeline", emptyList(), statConfig = config))
            }
        }
        compose.onNodeWithText("Health").assertIsDisplayed()
        compose.onNodeWithText("secretLabel", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Health，2 个状态区间").performTouchInput { click(centerLeft) }
        compose.onAllNodesWithText("停机").assertCountEquals(2)
        compose.onNodeWithText(" – ", substring = true).assertIsDisplayed()
    }
}
