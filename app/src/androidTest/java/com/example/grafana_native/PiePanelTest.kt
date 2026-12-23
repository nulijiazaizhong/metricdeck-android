package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.renderer.PiePanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PiePanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersValuesAndPercentages() {
        val query = QuerySummary(
            refId = "A",
            frameCount = 3,
            pointCount = 3,
            series = listOf(50.0, 30.0, 20.0).mapIndexed { index, value ->
                NumericSeries("A", "series-$index", listOf(value))
            },
        )
        composeRule.setContent { PiePanel(listOf(query), StatConfig()) }

        composeRule.onNodeWithTag("pieCanvas").assertIsDisplayed()
        composeRule.onNodeWithText("50%", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("30%", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("20%", substring = true).assertIsDisplayed()
    }

    @Test
    fun zeroSumShowsExplanation() {
        val query = QuerySummary(
            refId = "A",
            frameCount = 1,
            pointCount = 1,
            series = listOf(NumericSeries("A", "zero", listOf(0.0))),
        )
        composeRule.setContent { PiePanel(listOf(query), StatConfig()) }

        composeRule.onNodeWithText("总和为 0", substring = true).assertIsDisplayed()
    }
}
