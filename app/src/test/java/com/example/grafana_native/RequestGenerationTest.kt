package com.example.grafana_native

import com.example.grafana_native.ui.RequestGeneration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestGenerationTest {
    @Test
    fun refreshIntervalsRejectDisabledMalformedAndOverflowingDurations() {
        fun parse(value: String) = com.example.grafana_native.ui.refreshMillis(value)
        org.junit.Assert.assertEquals(5000L, parse("5s"))
        org.junit.Assert.assertEquals(120000L, parse("2m"))
        org.junit.Assert.assertEquals(3600000L, parse("1h"))
        listOf("false", "", "0s", "-2s", "1ms", "9223372036854775807h").forEach {
            org.junit.Assert.assertNull(parse(it))
        }
    }

    @Test
    fun onlyLatestRequestCanWriteResults() {
        val generation = RequestGeneration()
        val first = generation.next()
        val second = generation.next()

        assertFalse(generation.isCurrent(first))
        assertTrue(generation.isCurrent(second))
    }
}
