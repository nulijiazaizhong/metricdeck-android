package com.example.grafana_native.renderer

import androidx.compose.runtime.staticCompositionLocalOf
import java.time.DateTimeException
import java.time.ZoneId

internal val LocalDashboardZone = staticCompositionLocalOf { ZoneId.systemDefault() }

internal fun dashboardZone(value: String, device: ZoneId = ZoneId.systemDefault()): ZoneId = when {
    value.isBlank() || value.equals("browser", true) -> device
    value.equals("utc", true) -> ZoneId.of("UTC")
    else -> try {
        ZoneId.of(value)
    } catch (_: DateTimeException) {
        device
    }
}
