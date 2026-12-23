package com.example.grafana_native.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal fun refreshMillis(value: String): Long? {
    val unit = when (value.lastOrNull()) {
        's' -> 1000L
        'm' -> 60000L
        'h' -> 3600000L
        'd' -> 86400000L
        else -> return null
    }
    val count = value.dropLast(1).toLongOrNull() ?: return null
    return count.takeIf { it in 1..Long.MAX_VALUE / unit }?.times(unit)
}

@Composable
internal fun DashboardRefresh(lifecycle: Lifecycle, uid: String, interval: Long, refresh: suspend () -> Unit) {
    val currentRefresh by rememberUpdatedState(refresh)
    LaunchedEffect(lifecycle, uid, interval) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(interval)
                currentRefresh()
            }
        }
    }
}
