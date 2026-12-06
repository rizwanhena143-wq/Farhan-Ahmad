package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val FamDarkColorScheme = darkColorScheme(
    primary = NeonPurple,
    onPrimary = ObsidianBlack,
    primaryContainer = DeepPurple,
    onPrimaryContainer = LavenderText,
    secondary = ElectricViolet,
    onSecondary = LavenderText,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = LavenderText,
    tertiary = UsbCyan,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = LavenderText,
    surface = SurfaceObsidian,
    onSurface = LavenderText,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = MutedLavender,
    surfaceContainerLow = SurfaceObsidian,
    surfaceContainer = SurfaceElevated,
    surfaceContainerHigh = SurfaceHighest,
    outline = SubtleOutline,
    outlineVariant = DeepPurple,
    error = ErrorCoral,
    onError = ObsidianBlack
)

val FamShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun FamSoundTrackerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = FamDarkColorScheme,
        typography = FamTypography,
        shapes = FamShapes,
        content = content
    )
}
