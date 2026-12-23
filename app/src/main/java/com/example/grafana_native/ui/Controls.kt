package com.example.grafana_native.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.grafana_native.ui.theme.*

internal enum class Mark(val path: String) {
    Signal("M2 13H6L10 4L14 20L18 10L20 13H22"),
    Back("M20 12H4M11 5L4 12L11 19"),
    Add("M5 12H19M12 5V19"),
    Auto("M20 5V10H15M20 10A8.3 8.3 0 1 0 19 17M12 8V12L15 14"),
    Server("M4 3H20Q21 3 21 4V9Q21 10 20 10H4Q3 10 3 9V4Q3 3 4 3ZM4 14H20Q21 14 21 15V20Q21 21 20 21H4Q3 21 3 20V15Q3 14 4 14ZM7 6.5H8M7 17.5H8"),
    More("M5 12h.5M12 12h.5M19 12h.5"),
    Down("M6 9L12 15L18 9"), Right("M9 6L15 12L9 18"),
    Refresh("M20 5V10H15M20 10A8.3 8.3 0 1 0 19 17"),
    Search("M17 10.5A6.5 6.5 0 1 1 4 10.5A6.5 6.5 0 1 1 17 10.5M15.5 15.5L21 21"),
    Grid("M3 3H10V10H3ZM14 3H21V14H14ZM3 14H10V21H3ZM14 18H21V21H14Z"),
    Star("M12 2.5L15 8.6L21.8 9.5L16.9 14.3L18.1 21L12 17.8L5.9 21L7.1 14.3L2.2 9.5L9 8.6Z"),
    Clock("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 7V12L15.5 14"),
    Filter("M3 7H7M11 7H21M3 17H13M17 17H21M11 7A2 2 0 1 1 7 7A2 2 0 1 1 11 7M17 17A2 2 0 1 1 13 17A2 2 0 1 1 17 17"),
    Close("M6 6L18 18M18 6L6 18"),
    Theme("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 3V21M15 5V19M18 7V17"),
    Info("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 11V16M12 7.5V8"),
    Check("M4 12L10 18L20 6"),
}

@Composable
internal fun Glyph(mark: Mark, tint: Color = LocalContentColor.current, size: Int = 20, filled: Boolean = false) {
    val path = remember(mark) { PathParser().parsePathString(mark.path).toPath() }
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            if (filled) drawPath(path, tint)
            drawPath(path, tint, style = Stroke(if (mark == Mark.More) 3f else 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun Action(mark: Mark, label: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    var turns by remember { mutableIntStateOf(0) }
    LaunchedEffect(enabled) { if (mark == Mark.Refresh && !enabled) turns++ }
    val turn by androidx.compose.animation.core.animateFloatAsState(
        if (mark == Mark.Refresh) turns * 360f else if (active && mark == Mark.Star) 8f else 0f,
        androidx.compose.animation.core.tween(if (mark == Mark.Refresh) 480 else 180), label = "操作反馈")
    IconButton(onClick, Modifier.semantics { contentDescription = label }, enabled = enabled) {
        Box(Modifier.graphicsLayer { rotationZ = turn; scaleX = if (mark == Mark.Star) 1f + turn / 120 else 1f; scaleY = scaleX }) {
            Glyph(mark, if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current, 22, active && mark == Mark.Star)
        }
    }
}

@Composable
internal fun Header(title: String, subtitle: String = "", back: (() -> Unit)? = null, select: (() -> Unit)? = null,
                    actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) Action(Mark.Back, "返回", onClick = back)
        else Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Glyph(Mark.Signal, MaterialTheme.colorScheme.primary, 30) }
        Column(Modifier.weight(1f).then(if (select == null) Modifier else Modifier.clickable(onClickLabel = "切换看板", onClick = select).heightIn(min = 48.dp))
            .padding(horizontal = 4.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = if (select == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
                if (select != null) Glyph(Mark.Down, size = 16)
            }
            if (subtitle.isNotBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun ThemeMenu() {
    var open by remember { mutableStateOf(false) }
    val select = LocalSetAppearance.current
    Box {
        Action(Mark.Theme, "外观") { open = true }
        DropdownMenu(open, { open = false }) {
            Appearance.entries.forEach { mode ->
                DropdownMenuItem(text = { Text(mode.label) }, trailingIcon = {
                    if (LocalAppearance.current == mode) Glyph(Mark.Check, MaterialTheme.colorScheme.primary)
                }, onClick = { select(mode); open = false })
            }
        }
    }
}
