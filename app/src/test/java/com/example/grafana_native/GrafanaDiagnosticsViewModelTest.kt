package com.example.grafana_native

import com.example.grafana_native.ui.GrafanaDiagnosticsViewModel
import org.junit.Assert.assertEquals
import org.junit.Test

class GrafanaDiagnosticsViewModelTest {
    @Test
    fun changingInstanceUrlClearsToken() {
        val viewModel = GrafanaDiagnosticsViewModel()
        viewModel.updateBaseUrl("https://first.example.com")
        viewModel.updateToken("synthetic-token")

        viewModel.updateBaseUrl("https://second.example.com")

        assertEquals("", viewModel.token)
    }
}
