package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.renderer.TimeSeriesPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimeSeriesPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersMultipleSeriesAndTouchReadout() {
        composeRule.setContent {
            TimeSeriesPanel(
                results = listOf(
                    query("alpha", listOf(1.0, 0.0)),
                    query("beta", listOf(0.5, null)),
                ),
                config = StatConfig(),
            )
        }

        composeRule.onNodeWithText("alpha").assertIsDisplayed()
        composeRule.onNodeWithText("beta").assertIsDisplayed()
        composeRule.onNodeWithTag("timeSeriesCanvas").performClick()
        composeRule.onNodeWithText("读数", substring = true).assertIsDisplayed()
    }

    private fun query(name: String, values: List<Double?>) = QuerySummary(
        refId = "A",
        frameCount = 1,
        pointCount = values.size,
        series = listOf(NumericSeries("A", name, values, listOf(1_000, 2_000))),
    )
}
