package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val WorkstationDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = OnAmberGold,
    primaryContainer = AmberGoldContainer,
    onPrimaryContainer = AmberGoldBright,
    secondary = StatusInfo,
    onSecondary = ObsidianBlack,
    secondaryContainer = StatusInfoContainer,
    onSecondaryContainer = StatusInfo,
    tertiary = StatusApproved,
    onTertiary = ObsidianBlack,
    tertiaryContainer = StatusApprovedContainer,
    onTertiaryContainer = StatusApproved,
    background = ObsidianBlack,
    onBackground = InkPrimary,
    surface = StudioCharcoal,
    onSurface = InkPrimary,
    surfaceVariant = PanelSurface,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = StudioCharcoal,
    surfaceContainer = PanelSurface,
    surfaceContainerHigh = PanelElevated,
    surfaceContainerHighest = PanelHighest,
    outline = HairlineBorder,
    outlineVariant = HairlineSubtle,
    error = StatusRejected,
    onError = InkPrimary,
    errorContainer = StatusRejectedContainer,
    onErrorContainer = StatusRejected
)

private val ColorHexAmberDark = androidx.compose.ui.graphics.Color(0xFFB45309)

private val WorkstationLightColorScheme = lightColorScheme(
    primary = ColorHexAmberDark,
    onPrimary = LightSurface,
    primaryContainer = AmberGoldContainer,
    onPrimaryContainer = AmberGoldBright,
    secondary = StatusInfo,
    onSecondary = LightSurface,
    background = LightBg,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightInkSecondary,
    outline = LightBorder,
    error = StatusRejected,
    onError = LightSurface
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun AIPhotoReviewTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) WorkstationDarkColorScheme else WorkstationLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
