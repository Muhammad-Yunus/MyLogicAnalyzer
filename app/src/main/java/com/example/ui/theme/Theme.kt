package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LogicAnalyzerDarkScheme = darkColorScheme(
    primary = CoralPrimary,
    onPrimary = Color.White,
    primaryContainer = CoralTintBg,
    onPrimaryContainer = CoralPrimary,
    secondary = ChannelCyan,
    onSecondary = BackgroundCharcoal,
    secondaryContainer = PillCyanBg,
    onSecondaryContainer = ChannelCyan,
    tertiary = ChannelAmber,
    onTertiary = BackgroundCharcoal,
    background = BackgroundCharcoal,
    onBackground = TextPrimary,
    surface = SurfaceSlate,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceSlateElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderStroke,
    outlineVariant = BorderSubtle,
    error = StopRed,
    onError = Color.White,
)

val LogicAnalyzerShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun MyLogicAnalyzerTheme(
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = BackgroundCharcoal.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = SurfaceBottomBar.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = LogicAnalyzerDarkScheme,
        typography = LogicAnalyzerTypography,
        shapes = LogicAnalyzerShapes,
        content = content,
    )
}
