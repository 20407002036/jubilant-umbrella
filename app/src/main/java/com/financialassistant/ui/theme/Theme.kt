package com.financialassistant.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LumaLightColorScheme = lightColorScheme(
    primary = LumaPrimary,
    onPrimary = LumaOnPrimary,
    primaryContainer = LumaPrimaryContainer,
    onPrimaryContainer = LumaOnPrimaryContainer,
    secondary = LumaSecondary,
    onSecondary = LumaOnSecondary,
    secondaryContainer = LumaSecondaryContainer,
    onSecondaryContainer = LumaOnSecondaryContainer,
    tertiary = LumaTertiary,
    onTertiary = LumaOnTertiary,
    tertiaryContainer = LumaTertiaryContainer,
    onTertiaryContainer = LumaOnTertiaryContainer,
    background = LumaBackground,
    onBackground = LumaOnBackground,
    surface = LumaSurface,
    onSurface = LumaOnSurface,
    surfaceVariant = LumaSurfaceVariant,
    onSurfaceVariant = LumaOnSurfaceVariant,
    surfaceContainerLowest = LumaSurfaceContainerLowest,
    surfaceContainerLow = LumaSurfaceContainerLow,
    surfaceContainer = LumaSurfaceContainer,
    surfaceContainerHigh = LumaSurfaceContainerHigh,
    surfaceContainerHighest = LumaSurfaceContainerHighest,
    outline = LumaOutline,
    outlineVariant = LumaOutlineVariant,
    error = LumaError,
    onError = LumaOnError,
    errorContainer = LumaErrorContainer,
    onErrorContainer = LumaOnErrorContainer,
    inverseSurface = LumaInverseSurface,
    inverseOnSurface = LumaInverseOnSurface,
    inversePrimary = LumaInversePrimary,
    surfaceTint = LumaSurfaceTint,
)

private val LumaDarkColorScheme = darkColorScheme(
    primary = LumaPrimaryFixedDim,
    onPrimary = LumaOnPrimaryFixed,
    primaryContainer = LumaPrimaryContainer,
    onPrimaryContainer = LumaPrimaryFixed,
    secondary = LumaSecondaryFixedDim,
    onSecondary = LumaOnSecondaryFixed,
    secondaryContainer = LumaOnSecondaryFixedVariant,
    onSecondaryContainer = LumaSecondaryFixed,
    tertiary = LumaTertiaryFixedDim,
    onTertiary = LumaOnTertiaryFixed,
    tertiaryContainer = LumaTertiaryContainer,
    onTertiaryContainer = LumaTertiaryFixed,
    background = LumaDarkBackground,
    onBackground = LumaDarkOnSurface,
    surface = LumaDarkSurface,
    onSurface = LumaDarkOnSurface,
    surfaceVariant = LumaDarkSurfaceContainer,
    onSurfaceVariant = LumaDarkOnSurfaceVariant,
    surfaceContainerLowest = LumaDarkSurface,
    surfaceContainerLow = LumaDarkSurfaceContainer,
    surfaceContainer = LumaDarkSurfaceContainer,
    surfaceContainerHigh = Color(0xFF2F2A36),
    surfaceContainerHighest = Color(0xFF393342),
    outline = LumaOutline,
    outlineVariant = Color(0xFF4A4252),
)

val LumaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun FinancialAssistantTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) LumaDarkColorScheme else LumaLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = LumaSurfaceContainerLowest.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = LumaShapes,
        content = content
    )
}
