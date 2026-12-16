package com.piip.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

val PiipBg = Color(0xFF0D1117)
val PiipSurface = Color(0xFF161E2E)
val PiipSurfaceAlt = Color(0xFF1F2B3E)
val PiipAccent = Color(0xFF38BDF8)
val PiipGold = Color(0xFFFBBF24)
val PiipGreen = Color(0xFF22C55E)
val PiipRed = Color(0xFFF87171)
val PiipText = Color(0xFFF8FAFC)
val PiipMuted = Color(0xFFCBD5E1)
val PiipBorder = Color(0xFF334155)

private val PiipDarkColors = darkColorScheme(
    primary = PiipAccent,
    onPrimary = Color(0xFF062032),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = PiipText,
    secondary = PiipGold,
    onSecondary = Color(0xFF3B1D04),
    secondaryContainer = Color(0xFF3B2F0B),
    onSecondaryContainer = PiipText,
    background = PiipBg,
    onBackground = PiipText,
    surface = PiipSurface,
    onSurface = PiipText,
    surfaceVariant = PiipSurfaceAlt,
    onSurfaceVariant = PiipMuted,
    outline = PiipBorder,
    error = PiipRed,
    onError = Color(0xFF2B0707)
)

@Composable
fun PiipTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PiipDarkColors) {
        CompositionLocalProvider(LocalContentColor provides PiipText) {
            content()
        }
    }
}

/**
 * Visible, high-contrast Back button usable on both touchscreens and Android TV remotes.
 */
@Composable
fun PiipBackButton(
    onClick: () -> Unit,
    label: String = "بازگشت",
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    FilledTonalButton(
        onClick = onClick,
        shape = shape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        border = BorderStroke(1.dp, PiipAccent.copy(alpha = 0.55f)),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = PiipSurfaceAlt.copy(alpha = 0.95f),
            contentColor = PiipText
        ),
        modifier = modifier.tvFocusBorder(shape, PiipGold)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = label,
            tint = PiipAccent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = PiipText,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun piipTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = PiipText,
    unfocusedTextColor = PiipText,
    focusedContainerColor = PiipSurface.copy(alpha = 0.94f),
    unfocusedContainerColor = PiipSurface.copy(alpha = 0.88f),
    focusedBorderColor = PiipAccent,
    unfocusedBorderColor = PiipBorder,
    focusedLabelColor = PiipAccent,
    unfocusedLabelColor = PiipMuted,
    focusedPlaceholderColor = PiipMuted,
    unfocusedPlaceholderColor = PiipMuted,
    focusedLeadingIconColor = PiipAccent,
    unfocusedLeadingIconColor = PiipMuted,
    cursorColor = PiipAccent
)

@Composable
fun piipFilterChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = PiipSurface.copy(alpha = 0.92f),
    labelColor = PiipText,
    iconColor = PiipText,
    selectedContainerColor = Color(0xFF0C4A6E),
    selectedLabelColor = PiipText,
    selectedLeadingIconColor = PiipAccent
)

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
