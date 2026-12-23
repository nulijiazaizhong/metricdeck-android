package com.example.grafana_native

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.NumberCell
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.TableConfig
import com.example.grafana_native.renderer.TablePanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TablePanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersHeadersZeroAndEmptyCellWithHorizontalScroll() {
        val frame = DataFrame(
            "A", "synthetic",
            listOf(
                DataField("value", "number", listOf(NumberCell(0.0), null)),
                DataField("other", "number", listOf(null, NumberCell(2.0))),
            ),
        )
        composeRule.setContent {
            TablePanel(
                results = listOf(QuerySummary("A", 1, 2, frames = listOf(frame))),
                config = TableConfig(),
                valueConfig = StatConfig(),
            )
        }

        composeRule.onNodeWithText("value").assertIsDisplayed()
        composeRule.onNodeWithText("0").assertIsDisplayed()
        composeRule.onAllNodesWithText("—").assertCountEquals(2)
        composeRule.onNodeWithTag("tableHorizontalScroll").assertIsDisplayed()
    }
}
