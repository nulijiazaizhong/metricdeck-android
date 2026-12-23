package com.example.grafana_native.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun AppRoot(
    appViewModel: AppViewModel = viewModel(),
    instancesViewModel: InstancesViewModel = viewModel(),
    dashboardViewModel: DashboardViewModel = viewModel(),
) {
    val current = appViewModel.current
    val window = (LocalContext.current as Activity).window
    LaunchedEffect(current) {
        if (current is AppScreen.InstanceForm) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    BackHandler(enabled = appViewModel.canGoBack) {
        when (current) {
            is AppScreen.InstanceForm -> instancesViewModel.cancelForm()
            is AppScreen.Dashboards -> dashboardViewModel.reset()
            is AppScreen.DashboardDetail -> dashboardViewModel.closeDetail()
            AppScreen.Instances -> Unit
        }
        appViewModel.back()
    }
    val depth = when (current) {
        AppScreen.Instances -> 0
        is AppScreen.DashboardDetail -> 2
        else -> 1
    }
    androidx.compose.material3.Surface {
        Reveal(current, depth) {
            AppPage(current, appViewModel, instancesViewModel, dashboardViewModel)
        }
    }
}

@Composable
private fun AppPage(screen: AppScreen, appViewModel: AppViewModel, instancesViewModel: InstancesViewModel, dashboardViewModel: DashboardViewModel) {
    when (screen) {
        AppScreen.Instances -> InstancesScreen(
            viewModel = instancesViewModel,
            onAdd = { appViewModel.navigate(AppScreen.InstanceForm(null)) },
            onOpen = { id ->
                dashboardViewModel.loadInstance(id)
                appViewModel.navigate(AppScreen.Dashboards(id))
            },
            onEdit = { id -> appViewModel.navigate(AppScreen.InstanceForm(id)) },
        )
        is AppScreen.InstanceForm -> InstanceFormScreen(
            instanceId = screen.instanceId,
            viewModel = instancesViewModel,
            onBack = {
                instancesViewModel.cancelForm()
                appViewModel.back()
            },
        )
        is AppScreen.Dashboards -> {
            LaunchedEffect(dashboardViewModel.state.selectedUid) {
                val uid = dashboardViewModel.state.selectedUid
                if (uid != null) appViewModel.openDashboard(screen.instanceId, uid)
            }
            DashboardListScreen(
                viewModel = dashboardViewModel,
                onBack = {
                    dashboardViewModel.reset()
                    appViewModel.back()
                },
                onOpen = { uid ->
                    dashboardViewModel.openDashboard(screen.instanceId, uid)
                    appViewModel.openDashboard(screen.instanceId, uid)
                },
                onOpenLab = {
                    val uid = dashboardViewModel.openStage4Dashboard()
                    if (uid != null) appViewModel.openDashboard(screen.instanceId, uid)
                },
                onOpenStage5 = {
                    val uid = dashboardViewModel.openStage5Dashboard()
                    if (uid != null) appViewModel.openDashboard(screen.instanceId, uid)
                },
            )
        }
        is AppScreen.DashboardDetail -> DashboardDetailScreen(
            viewModel = dashboardViewModel,
            onBack = {
                dashboardViewModel.closeDetail()
                appViewModel.back()
            },
            onSwitch = { uid ->
                dashboardViewModel.openDashboard(screen.instanceId, uid)
                appViewModel.openDashboard(screen.instanceId, uid)
            },
            onOpenLab = {
                val uid = dashboardViewModel.openStage4Dashboard()
                if (uid != null) appViewModel.openDashboard(screen.instanceId, uid)
            },
            onOpenStage5 = {
                val uid = dashboardViewModel.openStage5Dashboard()
                if (uid != null) appViewModel.openDashboard(screen.instanceId, uid)
            },
        )
    }
}
