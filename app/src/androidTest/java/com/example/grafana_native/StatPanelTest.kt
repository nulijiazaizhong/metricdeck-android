package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.renderer.StatPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersZeroAndNoValueNatively() {
        composeRule.setContent {
            StatPanel(
                results = listOf(
                    query("zero", listOf(12.0, 0.0, null)),
                    query("empty", listOf(null, null)),
                ),
                config = StatConfig(),
            )
        }

        composeRule.onNodeWithText("0").assertIsDisplayed()
        composeRule.onNodeWithText("无值").assertIsDisplayed()
    }

    private fun query(name: String, values: List<Double?>) = QuerySummary(
        refId = "A",
        frameCount = 1,
        pointCount = values.size,
        series = listOf(NumericSeries("A", name, values)),
    )
}
