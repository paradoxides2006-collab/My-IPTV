package com.piip.android.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

val PiipBg = Color(0xFF0D1117)
val PiipSurface = Color(0xFF161B22)
val PiipSurfaceAlt = Color(0xFF1F2937)
val PiipAccent = Color(0xFF38BDF8)
val PiipGold = Color(0xFFFBBF24)
val PiipGreen = Color(0xFF22C55E)
val PiipRed = Color(0xFFEF4444)
val PiipText = Color(0xFFF1F5F9)
val PiipMuted = Color(0xFF94A3B8)

private val PiipDarkColors = darkColorScheme(
    primary = PiipAccent,
    onPrimary = Color(0xFF082F49),
    secondary = PiipGold,
    onSecondary = Color(0xFF422006),
    background = PiipBg,
    onBackground = PiipText,
    surface = PiipSurface,
    onSurface = PiipText,
    surfaceVariant = PiipSurfaceAlt,
    onSurfaceVariant = PiipMuted,
    error = PiipRed
)

@Composable
fun PiipTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PiipDarkColors,
        content = content
    )
}

/**
 * Adds a high-visibility border when focused via Android TV D-Pad remote.
 */
fun Modifier.tvFocusBorder(
    shape: Shape = RoundedCornerShape(12.dp),
    focusColor: Color = PiipAccent
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .then(
            if (focused) Modifier.border(2.5.dp, focusColor, shape)
            else Modifier
        )
}
