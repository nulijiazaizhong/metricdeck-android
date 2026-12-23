package com.example.grafana_native.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.view.WindowCompat

internal enum class Appearance(val label: String) { System("跟随系统"), Light("浅色"), Dark("深色") }
internal val LocalAppearance = compositionLocalOf { Appearance.System }
internal val LocalSetAppearance = staticCompositionLocalOf<(Appearance) -> Unit> { {} }

@Composable
fun GrafanaNativeTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var mode by remember { mutableStateOf(Appearance.entries.find { it.name == prefs.getString("mode", null) } ?: Appearance.System) }
    val dark = when (mode) {
        Appearance.System -> isSystemInDarkTheme()
        Appearance.Dark -> true
        Appearance.Light -> false
    }
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val select: (Appearance) -> Unit = remember {
        { next ->
            mode = next
            prefs.edit { putString("mode", next.name) }
        }
    }
    CompositionLocalProvider(LocalAppearance provides mode, LocalSetAppearance provides select) {
        MaterialTheme(
            colorScheme = if (dark) Night else Day,
            typography = Typography,
            shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp)),
            content = content,
        )
    }
}
