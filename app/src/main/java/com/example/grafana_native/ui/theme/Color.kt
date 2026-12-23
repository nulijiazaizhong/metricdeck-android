package com.example.grafana_native.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val Day = lightColorScheme(
    primary = Color(0xFF006A64), onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F4EC), onPrimaryContainer = Color(0xFF004C49),
    background = Color(0xFFF0F4F8), onBackground = Color(0xFF102339),
    surface = Color.White, onSurface = Color(0xFF102339),
    surfaceVariant = Color(0xFFE8EFF4), onSurfaceVariant = Color(0xFF506378),
    surfaceContainer = Color(0xFFF4F8FB), surfaceContainerHigh = Color(0xFFE7EFF5),
    surfaceContainerHighest = Color(0xFFDFE9F1), surfaceContainerLow = Color(0xFFF9FBFD),
    outline = Color(0xFF728497), outlineVariant = Color(0xFFD7E2EB),
    secondary = Color(0xFF345E94), secondaryContainer = Color(0xFFDEEAFB), onSecondaryContainer = Color(0xFF183958),
    error = Color(0xFFAE243B), errorContainer = Color(0xFFFFE9ED),
)

internal val Night = darkColorScheme(
    primary = Color(0xFF69E3CB), onPrimary = Color(0xFF003730),
    primaryContainer = Color(0xFF143D40), onPrimaryContainer = Color(0xFF94F2DE),
    background = Color(0xFF09121D), onBackground = Color(0xFFE6EFF9),
    surface = Color(0xFF121F2E), onSurface = Color(0xFFE6EFF9),
    surfaceVariant = Color(0xFF1D2E40), onSurfaceVariant = Color(0xFFA7BBD1),
    surfaceContainer = Color(0xFF182839), surfaceContainerHigh = Color(0xFF203247),
    surfaceContainerHighest = Color(0xFF293E54), surfaceContainerLow = Color(0xFF101D2D),
    outline = Color(0xFF8399B0), outlineVariant = Color(0xFF2A3B4D),
    secondary = Color(0xFF9FC5FC), secondaryContainer = Color(0xFF263F5E), onSecondaryContainer = Color(0xFFDCEBFF),
    error = Color(0xFFFF9296), errorContainer = Color(0xFF481F29),
)
