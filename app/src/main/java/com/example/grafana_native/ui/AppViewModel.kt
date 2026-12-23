package com.example.grafana_native.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel

sealed interface AppScreen {
    data object Instances : AppScreen
    data class InstanceForm(val instanceId: String?) : AppScreen
    data class Dashboards(val instanceId: String) : AppScreen
    data class DashboardDetail(val instanceId: String, val uid: String) : AppScreen
}

class AppViewModel : ViewModel() {
    private val stack = mutableStateListOf<AppScreen>(AppScreen.Instances)
    val current: AppScreen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun navigate(screen: AppScreen) {
        stack += screen
    }

    fun openDashboard(instanceId: String, uid: String) {
        val screen = AppScreen.DashboardDetail(instanceId, uid)
        if (stack.last() is AppScreen.DashboardDetail) stack[stack.lastIndex] = screen else stack += screen
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}
