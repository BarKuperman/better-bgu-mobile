package com.betterbgu.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Better BGU Indigo-Slate Palette
val BguIndigo = Color(0xFF3949AB)
val BguIndigoDark = Color(0xFF9FA8DA)
val BguIndigoContainer = Color(0xFFE0E5FF)
val BguIndigoContainerDark = Color(0xFF232F6E)

val BguSlate = Color(0xFF4F5D75)
val BguSlateDark = Color(0xFFB7C4DC)
val BguSlateContainer = Color(0xFFDDE5F4)
val BguSlateContainerDark = Color(0xFF333F54)

val BguAmber = Color(0xFFD97706)
val BguAmberDark = Color(0xFFFBBF24)
val BguAmberContainer = Color(0xFFFEF3C7)
val BguAmberContainerDark = Color(0xFF5C3A06)

val BetterBguLightColorScheme = lightColorScheme(
    primary = BguIndigo,
    onPrimary = Color.White,
    primaryContainer = BguIndigoContainer,
    onPrimaryContainer = Color(0xFF0E1B61),
    secondary = BguSlate,
    onSecondary = Color.White,
    secondaryContainer = BguSlateContainer,
    onSecondaryContainer = Color(0xFF152236),
    tertiary = BguAmber,
    onTertiary = Color.White,
    tertiaryContainer = BguAmberContainer,
    onTertiaryContainer = Color(0xFF3B2100),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF161922),
    surface = Color(0xFFF8F9FC),
    onSurface = Color(0xFF161922),
    surfaceVariant = Color(0xFFE7EAF2),
    onSurfaceVariant = Color(0xFF454C5C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F4FA),
    surfaceContainer = Color(0xFFECEFF7),
    surfaceContainerHigh = Color(0xFFE5E9F3),
    surfaceContainerHighest = Color(0xFFDFE3EE),
    outline = Color(0xFF757D8F),
    outlineVariant = Color(0xFFC7CDD9),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

val BetterBguDarkColorScheme = darkColorScheme(
    primary = BguIndigoDark,
    onPrimary = Color(0xFF0E1A5C),
    primaryContainer = BguIndigoContainerDark,
    onPrimaryContainer = Color(0xFFE0E5FF),
    secondary = BguSlateDark,
    onSecondary = Color(0xFF1E293B),
    secondaryContainer = BguSlateContainerDark,
    onSecondaryContainer = Color(0xFFDDE5F4),
    tertiary = BguAmberDark,
    onTertiary = Color(0xFF3D2200),
    tertiaryContainer = BguAmberContainerDark,
    onTertiaryContainer = Color(0xFFFEF3C7),
    background = Color(0xFF10131C),
    onBackground = Color(0xFFE6E8F0),
    surface = Color(0xFF10131C),
    onSurface = Color(0xFFE6E8F0),
    surfaceVariant = Color(0xFF232838),
    onSurfaceVariant = Color(0xFFC2C8D8),
    surfaceContainerLowest = Color(0xFF0B0E16),
    surfaceContainerLow = Color(0xFF161A26),
    surfaceContainer = Color(0xFF1B202E),
    surfaceContainerHigh = Color(0xFF23293A),
    surfaceContainerHighest = Color(0xFF2C3347),
    outline = Color(0xFF8A92A6),
    outlineVariant = Color(0xFF3A4154),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

fun androidx.compose.material3.ColorScheme.toAmoledDark(): androidx.compose.material3.ColorScheme =
    copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF0A0A0D),
        surfaceContainer = Color(0xFF111217),
        surfaceContainerHigh = Color(0xFF181A22),
        surfaceContainerHighest = Color(0xFF20232E),
    )
