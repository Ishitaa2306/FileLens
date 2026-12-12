package com.example.intelligentfileorganizer.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = DustyTerracotta,
    onPrimary = SoftOffWhite,
    primaryContainer = DustyTerracottaWash,
    onPrimaryContainer = DeepTaupe,
    secondary = MutedClay,
    onSecondary = SoftOffWhite,
    secondaryContainer = MutedSand,
    onSecondaryContainer = DeepTaupe,
    tertiary = MutedSage,
    onTertiary = SoftOffWhite,
    tertiaryContainer = MutedSageWash,
    onTertiaryContainer = DeepTaupe,
    background = SoftStone,
    onBackground = DeepTaupe,
    surface = SoftOffWhite,
    onSurface = DeepTaupe,
    surfaceVariant = MutedSand,
    onSurfaceVariant = WarmGrey,
    surfaceContainerLowest = SoftOffWhite,
    surfaceContainerLow = SoftStone,
    surfaceContainer = MutedSand,
    surfaceContainerHigh = MutedSand,
    outline = MutedStone,
    outlineVariant = MutedStone,
    error = MutedTerracottaError,
    onError = SoftOffWhite,
    errorContainer = MutedErrorWash,
    onErrorContainer = MutedTerracottaError
)

private val DarkColorScheme = darkColorScheme(
    primary = EspressoTerracotta,
    onPrimary = EspressoBackground,
    primaryContainer = EspressoTerracottaWash,
    onPrimaryContainer = EspressoTextPrimary,
    secondary = EspressoClay,
    onSecondary = EspressoBackground,
    secondaryContainer = EspressoSurfaceVariant,
    onSecondaryContainer = EspressoTextPrimary,
    tertiary = EspressoSage,
    onTertiary = EspressoBackground,
    tertiaryContainer = EspressoSurfaceVariant,
    onTertiaryContainer = EspressoTextPrimary,
    background = EspressoBackground,
    onBackground = EspressoTextPrimary,
    surface = EspressoSurface,
    onSurface = EspressoTextPrimary,
    surfaceVariant = EspressoSurfaceVariant,
    onSurfaceVariant = EspressoTextSecondary,
    surfaceContainerLowest = EspressoBackground,
    surfaceContainerLow = EspressoSurface,
    surfaceContainer = EspressoSurfaceVariant,
    surfaceContainerHigh = EspressoSurfaceVariant,
    outline = EspressoOutline,
    outlineVariant = EspressoOutline,
    error = EspressoError,
    onError = EspressoBackground,
    errorContainer = EspressoTerracottaWash,
    onErrorContainer = EspressoError
)

@Composable
fun IntelligentFileOrganizerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = FileLensShapes,
        content = content
    )
}
