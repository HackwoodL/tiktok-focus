package io.github.hackwoodl.tiktokfocus.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val CalmDarkColors = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF003735),
    primaryContainer = Color(0xFF0F4C4A),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFB0CCC9),
    onSecondary = Color(0xFF1C3533),
    secondaryContainer = Color(0xFF2B4644),
    onSecondaryContainer = Color(0xFFCCE8E5),
    tertiary = Color(0xFFB4C8E8),
    onTertiary = Color(0xFF1E324B),
    background = Color(0xFF0E1115),
    onBackground = Color(0xFFE3E7EC),
    surface = Color(0xFF0E1115),
    onSurface = Color(0xFFE3E7EC),
    surfaceContainerLowest = Color(0xFF090B0E),
    surfaceContainerLow = Color(0xFF14181E),
    surfaceContainer = Color(0xFF181D24),
    surfaceContainerHigh = Color(0xFF20262F),
    surfaceContainerHighest = Color(0xFF2A313C),
    onSurfaceVariant = Color(0xFF9AA4B2),
    outline = Color(0xFF424B57),
    outlineVariant = Color(0xFF2B323D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF531E21),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val CalmLightColors = lightColorScheme(
    primary = Color(0xFF006A66),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9DF2EC),
    onPrimaryContainer = Color(0xFF00201E),
    secondary = Color(0xFF4A6361),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E5),
    onSecondaryContainer = Color(0xFF051F1E),
    tertiary = Color(0xFF47617A),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF171C20),
    surface = Color(0xFFF6F8FA),
    onSurface = Color(0xFF171C20),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F7),
    surfaceContainer = Color(0xFFEAEFF3),
    surfaceContainerHigh = Color(0xFFE3E9EE),
    surfaceContainerHighest = Color(0xFFDCE3E9),
    onSurfaceVariant = Color(0xFF525D67),
    outline = Color(0xFF7B8691),
    outlineVariant = Color(0xFFCBD3DB)
)

@Composable
fun TikTokFocusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> CalmDarkColors
        else -> CalmLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
