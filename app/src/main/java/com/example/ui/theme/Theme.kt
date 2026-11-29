package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val CamBridgeColorScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = Color(0xFF00201A),
    primaryContainer = SignalCyanContainer,
    onPrimaryContainer = SignalCyanOnContainer,
    secondary = LensBlue,
    onSecondary = Color(0xFF001F2E),
    secondaryContainer = LensBlueContainer,
    onSecondaryContainer = LensBlueOnContainer,
    tertiary = StandbyAmber,
    onTertiary = Color(0xFF291800),
    error = LiveCoral,
    onError = Color.White,
    background = StudioBackground,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = StudioOutline,
    outlineVariant = StudioSurfaceHighlight
)

@Composable
fun CamBridgeTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = CamBridgeColorScheme,
        typography = Typography,
        content = content
    )
}
