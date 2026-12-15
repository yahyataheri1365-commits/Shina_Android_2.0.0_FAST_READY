package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private val ShinaDarkColorScheme = darkColorScheme(
    primary = ShinaCyan,
    onPrimary = ShinaOnCyan,
    primaryContainer = ShinaCyanContainer,
    onPrimaryContainer = ShinaOnCyanContainer,
    secondary = ShinaIndigo,
    onSecondary = ShinaOnIndigo,
    secondaryContainer = ShinaIndigoContainer,
    onSecondaryContainer = ShinaOnIndigoContainer,
    tertiary = ShinaEmerald,
    onTertiary = ShinaOnCyan,
    background = ShinaObsidian,
    onBackground = ShinaTextPrimary,
    surface = ShinaMidnightSurface,
    onSurface = ShinaTextPrimary,
    surfaceVariant = ShinaCardSurface,
    onSurfaceVariant = ShinaTextSecondary,
    surfaceContainer = ShinaCardSurface,
    surfaceContainerHigh = ShinaElevatedSurface,
    error = ShinaCrimson,
    onError = ShinaTextPrimary,
    errorContainer = ShinaCrimsonContainer,
    onErrorContainer = ShinaTextPrimary,
    outline = ShinaOutline
)

@Composable
fun ShinaTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = ShinaDarkColorScheme,
            typography = ShinaTypography,
            content = content
        )
    }
}
