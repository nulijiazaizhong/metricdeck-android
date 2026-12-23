package com.example.grafana_native.renderer

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.example.grafana_native.domain.StatConfig

private val day = listOf(0xFF087965, 0xFF275DB4, 0xFFC24B0B, 0xFF814BB0, 0xFFBD3448, 0xFF027B9D, 0xFFAB3678, 0xFF8B6200).map(::Color)
private val night = listOf(0xFF54D5AC, 0xFF81AEFF, 0xFFFFA264, 0xFFC6A3FF, 0xFFFF858F, 0xFF57D4EA, 0xFFFF98CA, 0xFFEEC765).map(::Color)

@Composable
internal fun paletteColor(index: Int): Color {
    val palette = if (MaterialTheme.colorScheme.surface.luminance() < .5f) night else day
    return palette[index % palette.size]
}

@Composable
internal fun seriesColor(index: Int, config: StatConfig, raw: Double?): Color {
    val name = config.fixedColor ?: if (config.colorMode == "thresholds" && raw != null) thresholdColor(config, raw) else null
    return if (name != null) panelColor(name) else paletteColor(index)
}
