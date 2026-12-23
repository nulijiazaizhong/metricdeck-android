package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.renderer.GaugePanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GaugePanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersCurrentValue() {
        composeRule.setContent { GaugePanel(listOf(query(80.0)), config()) }

        composeRule.onNodeWithText("80%").assertIsDisplayed()
    }

    @Test
    fun keepsOutOfRangeValueAndShowsWarning() {
        composeRule.setContent { GaugePanel(listOf(query(120.0)), config()) }

        composeRule.onNodeWithText("120%").assertIsDisplayed()
        composeRule.onNodeWithText("超量程，指针定位到边界").assertIsDisplayed()
    }

    private fun config() = StatConfig(min = 0.0, max = 100.0, unit = "percent", decimals = 0)

    private fun query(value: Double) = QuerySummary(
        refId = "A",
        frameCount = 1,
        pointCount = 1,
        series = listOf(NumericSeries("A", "synthetic", listOf(value))),
    )
}
