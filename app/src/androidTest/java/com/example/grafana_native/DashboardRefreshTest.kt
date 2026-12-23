package com.example.grafana_native

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.grafana_native.ui.DashboardRefresh
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DashboardRefreshTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun stopsInBackgroundRestartsOnceAndDisposes() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val visible = mutableStateOf(true)
        var calls = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            if (visible.value) DashboardRefresh(owner.lifecycle, "lab", 1000L) { calls++ }
        }
        fun advance(state: Lifecycle.State, expected: Int) {
            compose.runOnUiThread { owner.lifecycle.currentState = state }
            compose.mainClock.advanceTimeBy(1100)
            compose.runOnIdle { assertEquals(expected, calls) }
        }
        advance(Lifecycle.State.RESUMED, 1)
        advance(Lifecycle.State.CREATED, 1)
        advance(Lifecycle.State.RESUMED, 2)
        advance(Lifecycle.State.RESUMED, 3)
        compose.runOnUiThread { visible.value = false }
        advance(Lifecycle.State.RESUMED, 3)
    }
}
