package de.henni9000.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

private fun wcagContrast(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    val hi = maxOf(l1, l2)
    val lo = minOf(l1, l2)
    return (hi + 0.05f) / (lo + 0.05f)
}

fun computeOnAccentColor(accent: Color): Color {
    return if (wcagContrast(SlateBg, accent) >= wcagContrast(SlateWhite, accent)) SlateBg else SlateWhite
}

@Composable
fun PySlateTheme(
    accentColor: Color = Color(0xFF38BDF8),
    content: @Composable () -> Unit
) {
    val onAccent = computeOnAccentColor(accentColor)
    val dynamicDarkScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = onAccent,
        primaryContainer = accentColor.copy(alpha = 0.18f),
        onPrimaryContainer = accentColor,
        secondary = SlateLightGray,
        onSecondary = SlateBg,
        secondaryContainer = SlateSurfaceHigh,
        onSecondaryContainer = SlateTextPrimary,
        tertiary = SlateMutedGray,
        onTertiary = SlateBg,
        tertiaryContainer = SlateSurfaceContainer,
        onTertiaryContainer = SlateLightGray,
        background = SlateBg,
        onBackground = SlateTextPrimary,
        surface = SlateSurface,
        onSurface = SlateTextPrimary,
        surfaceVariant = SlateSurfaceContainer,
        onSurfaceVariant = SlateMutedGray,
        surfaceContainerLowest = SlateBg,
        surfaceContainerLow = SlateSurfaceLow,
        surfaceContainer = SlateSurfaceContainer,
        surfaceContainerHigh = SlateSurfaceHigh,
        surfaceContainerHighest = SlateSurfaceHighest,
        outline = SlateBorderStrong,
        outlineVariant = SlateBorder,
        error = Color(0xFFFB7185),
        onError = SlateBg,
        errorContainer = Color(0xFF3B1822),
        onErrorContainer = Color(0xFFFECDD3)
    )

    val pySlateShapes = Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(20.dp)
    )

    MaterialTheme(
        colorScheme = dynamicDarkScheme,
        typography = Typography,
        shapes = pySlateShapes,
        content = content
    )
}
