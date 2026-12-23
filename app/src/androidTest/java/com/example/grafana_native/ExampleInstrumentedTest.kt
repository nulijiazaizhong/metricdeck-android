package com.example.grafana_native

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.example.grafana_native", appContext.packageName)
    }

    @Test
    fun credentialsScreenBlocksCaptureUntilClosed() {
        fun secure() = composeRule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        composeRule.onNodeWithText("添加实例").performClick()
        composeRule.onNodeWithText("Service Account Token").assertExists()
        composeRule.runOnIdle { assertTrue(secure()) }
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithText("MetricDeck").assertIsDisplayed()
        composeRule.runOnIdle { assertFalse(secure()) }
    }

    @Test
    fun instancesScreenDisplaysAddAction() {
        composeRule.onNodeWithText("MetricDeck").assertIsDisplayed()
        composeRule.onNodeWithText("添加实例").assertIsDisplayed()
    }
}