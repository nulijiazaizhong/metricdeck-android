package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.grafana_native.domain.DataField
import com.example.grafana_native.domain.DataFrame
import com.example.grafana_native.domain.QuerySummary
import com.example.grafana_native.domain.TextCell
import com.example.grafana_native.domain.TimeCell
import com.example.grafana_native.renderer.LogsPanel
import com.example.grafana_native.renderer.logLines
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LogsPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun displaysTimeOrderedLinesFromMultipleStreams() {
        fun frame(time: Long, text: String) = DataFrame("A", "logs", listOf(
            DataField("Time", "time", listOf(TimeCell(time))),
            DataField("Line", "string", listOf(TextCell(text))),
        ))
        val results = listOf(QuerySummary("A", 2, 2, frames = listOf(frame(1, "first"), frame(2, "second"))))
        assertEquals("second", logLines(results, false).first().second)
        assertEquals("first", logLines(results, true).first().second)
        compose.setContent { LogsPanel(results, false) }
        compose.onNodeWithText("2 条日志").assertIsDisplayed()
        compose.onNodeWithText("first").assertIsDisplayed()
        compose.onNodeWithText("second").assertIsDisplayed()
    }
}
