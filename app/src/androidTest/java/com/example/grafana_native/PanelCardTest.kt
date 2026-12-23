package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.grafana_native.domain.NumericSeries
import com.example.grafana_native.domain.PanelSummary
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.ui.PanelCard
import com.example.grafana_native.ui.PanelStatus
import com.example.grafana_native.ui.PanelUiState
import org.junit.Rule
import org.junit.Test

class PanelCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun expansionHasIntermediateFramesAndSettles() {
        val panel = PanelSummary("1", "CPU", "stat", emptyList(), description = "一分钟均值")
        val state = PanelUiState(panel, PanelStatus.EMPTY, "1 帧")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.foundation.layout.Column {
                PanelCard(state, {}, {}, false)
                androidx.compose.material3.Text("Next")
            }
        }
        fun nextTop() = compose.onNodeWithText("Next").fetchSemanticsNode().boundsInRoot.top
        val start = nextTop()
        compose.onNodeWithContentDescription("面板详情 · stat · 空数据").performClick()
        compose.mainClock.advanceTimeBy(112)
        val middle = nextTop()
        compose.mainClock.advanceTimeBy(300)
        val end = nextTop()
        org.junit.Assert.assertTrue("$start < $middle < $end", start < middle && middle < end)
    }

    @Test
    fun showsReadingFirstAndRevealsDescriptionOnDemand() {
        val panel = PanelSummary("1", "CPU", "stat", emptyList(), description = "一分钟均值")
        val data = QuerySummary("A", 1, 1, series = listOf(NumericSeries("A", "cpu", listOf(42.0))))
        val state = PanelUiState(panel, PanelStatus.SUCCESS, "1 帧", listOf(data))
        compose.setContent { PanelCard(state, {}, {}, false) }
        compose.onNodeWithText("42").assertIsDisplayed()
        compose.onNodeWithText("1 帧").assertDoesNotExist()
        val info = compose.onNodeWithContentDescription("面板详情 · stat · 成功")
        info.performClick()
        compose.onNodeWithText("一分钟均值").assertIsDisplayed()
        compose.onNodeWithText("1 帧").assertIsDisplayed()
        info.performClick()
        compose.onNodeWithText("1 帧").assertDoesNotExist()
    }
}
