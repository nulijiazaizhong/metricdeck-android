package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.renderer.BarChartPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BarChartPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersGroupedBarsAndLegend() {
        composeRule.setContent { BarChartPanel(listOf(query()), StatConfig(), "none") }

        composeRule.onNodeWithText("分组").assertIsDisplayed()
        composeRule.onNodeWithText("positive").assertIsDisplayed()
        composeRule.onNodeWithText("negative").assertIsDisplayed()
        composeRule.onNodeWithTag("barChartCanvas").assertIsDisplayed()
    }

    @Test
    fun rendersStackedMode() {
        composeRule.setContent { BarChartPanel(listOf(query()), StatConfig(), "normal") }

        composeRule.onNodeWithText("堆叠").assertIsDisplayed()
    }

    private fun query(): QuerySummary {
        val frame = DataFrame(
            "A", "synthetic",
            listOf(
                DataField("label", "string", listOf(TextCell("a"), TextCell("b"))),
                DataField("positive", "number", listOf(NumberCell(2.0), NumberCell(0.0))),
                DataField("negative", "number", listOf(NumberCell(-1.0), NumberCell(1.0))),
            ),
        )
        return QuerySummary("A", 1, 2, frames = listOf(frame))
    }
}
