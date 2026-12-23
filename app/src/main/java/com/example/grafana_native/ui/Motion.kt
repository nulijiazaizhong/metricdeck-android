package com.example.grafana_native.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

@Composable
internal fun Reveal(target: Any?, depth: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val last = remember { intArrayOf(depth) }
    val direction = remember(target) { depth.compareTo(last[0]) }
    SideEffect { last[0] = depth }
    val progress = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { progress.animateTo(1f, tween(240, easing = LinearOutSlowInEasing)) }
    Box(modifier.graphicsLayer {
        val remaining = 1f - progress.value
        alpha = 1f - remaining * .72f
        translationX = direction * 24.dp.toPx() * remaining
        translationY = if (direction == 0) 8.dp.toPx() * remaining else 0f
    }) { content() }
}
