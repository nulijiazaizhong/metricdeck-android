package com.example.grafana_native

import com.example.grafana_native.domain.StatConfig
import com.example.grafana_native.domain.StatThreshold
import com.example.grafana_native.renderer.gaugePosition
import com.example.grafana_native.renderer.gaugeSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GaugeEvaluatorTest {
    @Test
    fun positionUsesRangeAndClampsOnlyTheIndicator() {
        assertEquals(0.5f, gaugePosition(50.0, 0.0, 100.0))
        assertEquals(0.0f, gaugePosition(-1.0, 0.0, 100.0))
        assertEquals(1.0f, gaugePosition(120.0, 0.0, 100.0))
    }

    @Test
    fun invalidRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { gaugePosition(1.0, 100.0, 100.0) }
        assertThrows(IllegalArgumentException::class.java) { gaugeSegments(StatConfig(min = 10.0, max = 0.0)) }
    }

    @Test
    fun thresholdsProduceOrderedColoredSegments() {
        val segments = gaugeSegments(
            StatConfig(
                min = 0.0,
                max = 100.0,
                thresholds = listOf(
                    StatThreshold(null, "green"),
                    StatThreshold(50.0, "orange"),
                    StatThreshold(80.0, "red"),
                ),
            ),
        )

        assertEquals(listOf(0.0, 50.0, 80.0, 100.0), segments.flatMap { listOf(it.from, it.to) }.distinct())
        assertEquals(listOf("green", "orange", "red"), segments.map { it.color })
    }
}
