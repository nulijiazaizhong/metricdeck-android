package com.example.grafana_native

import com.example.grafana_native.domain.DashboardSummary
import com.example.grafana_native.domain.QueryTarget
import com.example.grafana_native.domain.unresolvedVariables
import com.example.grafana_native.ui.AppScreen
import com.example.grafana_native.ui.AppViewModel
import com.example.grafana_native.ui.findDashboardByReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrafanaModelsTest {
    @Test
    fun unresolvedVariablesRecognizeBothSyntaxesAndFormats() {
        val target = target("""up{job="${'$'}job",instance=~"${'$'}{instance:regex}",job2="${'$'}job2"}""")

        assertEquals(setOf("job", "instance", "job2"), target.unresolvedVariables())
    }

    @Test
    fun unresolvedVariablesIncludeBuiltinsWithoutMatchingDollarText() {
        assertEquals(setOf("__rate_interval"), target("""rate(up[${'$'}__rate_interval])""").unresolvedVariables())
        assertTrue(target("up{job=\"static\"}").unresolvedVariables().isEmpty())
    }

    @Test
    fun switchingDashboardReplacesDetailInsteadOfGrowingBackStack() {
        val viewModel = AppViewModel()
        viewModel.navigate(AppScreen.Dashboards("instance"))
        viewModel.openDashboard("instance", "a")
        viewModel.openDashboard("instance", "b")

        assertEquals(AppScreen.DashboardDetail("instance", "b"), viewModel.current)
        viewModel.back()
        assertEquals(AppScreen.Dashboards("instance"), viewModel.current)
    }

    @Test
    fun stage4DashboardCanBeFoundByUidOrTitle() {
        val dashboard = DashboardSummary("gn-stage4-lab-v1", "Stage 4")
        val titled = DashboardSummary("other", "gn-stage4-lab-v1")

        assertEquals(dashboard, findDashboardByReference(listOf(dashboard), "gn-stage4-lab-v1"))
        assertEquals(titled, findDashboardByReference(listOf(titled), "gn-stage4-lab-v1"))
        assertEquals(null, findDashboardByReference(emptyList(), "gn-stage4-lab-v1"))
    }

    private fun target(expression: String) = QueryTarget(
        refId = "A",
        expression = expression,
        datasourceUid = "prom",
        datasourceType = "prometheus",
        instant = false,
        hidden = false,
    )
}
