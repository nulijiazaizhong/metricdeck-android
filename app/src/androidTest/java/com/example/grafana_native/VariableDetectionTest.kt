package com.example.grafana_native

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.grafana_native.domain.QueryTarget
import com.example.grafana_native.domain.unresolvedVariables
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VariableDetectionTest {
    @Test
    fun supportedSyntaxesWorkOnAndroidRuntime() {
        val target = QueryTarget(
            refId = "A",
            expression = """up{job="${'$'}job",instance=~"${'$'}{instance:regex}",other="${'$'}{other}"}""",
            datasourceUid = "prom",
            datasourceType = "prometheus",
            instant = false,
            hidden = false,
        )

        assertEquals(setOf("job", "instance", "other"), target.unresolvedVariables())
    }
}
