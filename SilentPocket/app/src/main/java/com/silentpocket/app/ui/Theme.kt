package com.silentpocket.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.silentpocket.app.data.ThemeChoice

private val Light = lightColorScheme(
    primary = Color(0xFF176B45),
    onPrimary = Color(0xFFF9FCF9),
    primaryContainer = Color(0xFFE3F0E7),
    onPrimaryContainer = Color(0xFF113820),
    secondary = Color(0xFF36634C),
    secondaryContainer = Color(0xFFDCECE0),
    onSecondaryContainer = Color(0xFF193527),
    tertiary = Color(0xFF319B68),
    onTertiary = Color(0xFF081E13),
    tertiaryContainer = Color(0xFFD7F0DF),
    onTertiaryContainer = Color(0xFF133C27),
    background = Color(0xFFF4F7F4),
    onBackground = Color(0xFF17241B),
    surface = Color(0xFFF4F7F4),
    onSurface = Color(0xFF17241B),
    surfaceVariant = Color(0xFFE0EAE2),
    onSurfaceVariant = Color(0xFF414F45),
    surfaceContainerLowest = Color(0xFFF9FBF9),
    surfaceContainerLow = Color(0xFFEDF3EE),
    surfaceContainer = Color(0xFFE8F0E9),
    surfaceContainerHigh = Color(0xFFE3ECE4),
    surfaceContainerHighest = Color(0xFFDCE8DF),
    outline = Color(0xFF697B6E),
    outlineVariant = Color(0xFFBACBBF),
    inverseSurface = Color(0xFF2D3C31),
    inverseOnSurface = Color(0xFFECF4ED),
    inversePrimary = Color(0xFFA5D5B4)
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CD4AA),
    onPrimary = Color(0xFF0C3520),
    primaryContainer = Color(0xFF1E4430),
    onPrimaryContainer = Color(0xFFD8F1DF),
    secondary = Color(0xFFAFCCB9),
    secondaryContainer = Color(0xFF233B2D),
    onSecondaryContainer = Color(0xFFD9EDDF),
    tertiary = Color(0xFF7ECCA1),
    tertiaryContainer = Color(0xFF234A35),
    onTertiaryContainer = Color(0xFFD8F3E2),
    background = Color(0xFF121815),
    onBackground = Color(0xFFE5EEE6),
    surface = Color(0xFF121815),
    onSurface = Color(0xFFE5EEE6),
    surfaceVariant = Color(0xFF27362D),
    onSurfaceVariant = Color(0xFFBDCDC1),
    surfaceContainerLowest = Color(0xFF0E1410),
    surfaceContainerLow = Color(0xFF19221D),
    surfaceContainer = Color(0xFF1D2720),
    surfaceContainerHigh = Color(0xFF243029),
    surfaceContainerHighest = Color(0xFF2C3A31),
    outline = Color(0xFF90A296),
    outlineVariant = Color(0xFF46594C),
    inverseSurface = Color(0xFFE5EEE6),
    inverseOnSurface = Color(0xFF17241B),
    inversePrimary = Color(0xFF176B45)
)

private val Amoled = Dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0D120F),
    surfaceContainer = Color(0xFF111914),
    surfaceContainerHigh = Color(0xFF19251D),
    surfaceContainerHighest = Color(0xFF223028)
)

@Composable
internal fun usesDarkColors(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    ThemeChoice.LIGHT -> false
    ThemeChoice.DARK, ThemeChoice.AMOLED -> true
}

@Composable
internal fun SilentTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val scheme = when {
        choice == ThemeChoice.AMOLED -> Amoled
        usesDarkColors(choice) -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
