package com.betterbgu.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.betterbgu.app.core.settings.AppAccentColor

private data class AccentRoleTokens(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
)

fun AppAccentColor.swatchColor(): Color = when (this) {
    AppAccentColor.BGU_ORANGE -> Color(0xFFF47B20)
    AppAccentColor.LIME -> Color(0xFF7ED321)
    AppAccentColor.INDIGO -> Color(0xFF3949AB)
    AppAccentColor.BLUE -> Color(0xFF2563EB)
    AppAccentColor.TEAL -> Color(0xFF0D9488)
    AppAccentColor.VIOLET -> Color(0xFF7C3AED)
    AppAccentColor.ROSE -> Color(0xFFE11D48)
}

private fun lightAccentTokens(accent: AppAccentColor): AccentRoleTokens = when (accent) {
    AppAccentColor.BGU_ORANGE -> AccentRoleTokens(
        primary = Color(0xFFBC4700),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDEC6),
        onPrimaryContainer = Color(0xFF3E1500),
        inversePrimary = Color(0xFFFF9A47),
        secondary = Color(0xFF705647),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFCE0CE),
        onSecondaryContainer = Color(0xFF28170D),
        tertiary = Color(0xFF0E6774),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFCDEFF4),
        onTertiaryContainer = Color(0xFF002025),
    )
    AppAccentColor.LIME -> AccentRoleTokens(
        primary = Color(0xFF36680C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD8F5B8),
        onPrimaryContainer = Color(0xFF193800),
        inversePrimary = Color(0xFFBAFA72),
        secondary = Color(0xFF525D49),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE1EBD8),
        onSecondaryContainer = Color(0xFF202A19),
        tertiary = Color(0xFFAA3A0E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE4D7),
        onTertiaryContainer = Color(0xFF6F2100),
    )
    AppAccentColor.INDIGO -> AccentRoleTokens(
        primary = Color(0xFF3949AB),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0E5FF),
        onPrimaryContainer = Color(0xFF0E1B61),
        inversePrimary = Color(0xFF9FA8DA),
        secondary = Color(0xFF4F5D75),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDE5F4),
        onSecondaryContainer = Color(0xFF152236),
        tertiary = Color(0xFF9E4700),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE3CC),
        onTertiaryContainer = Color(0xFF3A1600),
    )
    AppAccentColor.BLUE -> AccentRoleTokens(
        primary = Color(0xFF1D56C8),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD9E6FF),
        onPrimaryContainer = Color(0xFF081D4D),
        inversePrimary = Color(0xFF96BCFF),
        secondary = Color(0xFF4F5D75),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDE6F6),
        onSecondaryContainer = Color(0xFF172236),
        tertiary = Color(0xFF9A4400),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE2CC),
        onTertiaryContainer = Color(0xFF381500),
    )
    AppAccentColor.TEAL -> AccentRoleTokens(
        primary = Color(0xFF0A6D65),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFC3F2EC),
        onPrimaryContainer = Color(0xFF00201D),
        inversePrimary = Color(0xFF64E0D3),
        secondary = Color(0xFF4A6360),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD7EAE7),
        onSecondaryContainer = Color(0xFF112624),
        tertiary = Color(0xFFA94306),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE2D1),
        onTertiaryContainer = Color(0xFF3B1500),
    )
    AppAccentColor.VIOLET -> AccentRoleTokens(
        primary = Color(0xFF6839C2),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEADDFF),
        onPrimaryContainer = Color(0xFF24005B),
        inversePrimary = Color(0xFFCDB4FF),
        secondary = Color(0xFF5F5670),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE8DFF5),
        onSecondaryContainer = Color(0xFF1D172B),
        tertiary = Color(0xFFB03F0C),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE3D6),
        onTertiaryContainer = Color(0xFF3D1400),
    )
    AppAccentColor.ROSE -> AccentRoleTokens(
        primary = Color(0xFFB31B4A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFD9E2),
        onPrimaryContainer = Color(0xFF3E0017),
        inversePrimary = Color(0xFFFF98B4),
        secondary = Color(0xFF6E555C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF8DCE3),
        onSecondaryContainer = Color(0xFF27151A),
        tertiary = Color(0xFF0D6A70),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFC9EFF2),
        onTertiaryContainer = Color(0xFF002022),
    )
}

private fun darkAccentTokens(accent: AppAccentColor): AccentRoleTokens = when (accent) {
    AppAccentColor.BGU_ORANGE -> AccentRoleTokens(
        primary = Color(0xFFFF9A47),
        onPrimary = Color(0xFF3A1400),
        primaryContainer = Color(0xFF6B2A00),
        onPrimaryContainer = Color(0xFFFFDEC6),
        inversePrimary = Color(0xFFBC4700),
        secondary = Color(0xFFDFBFA9),
        onSecondary = Color(0xFF3E291C),
        secondaryContainer = Color(0xFF564031),
        onSecondaryContainer = Color(0xFFFCE0CE),
        tertiary = Color(0xFF83D4E0),
        onTertiary = Color(0xFF00363D),
        tertiaryContainer = Color(0xFF004F59),
        onTertiaryContainer = Color(0xFFCDEFF4),
    )
    AppAccentColor.LIME -> AccentRoleTokens(
        primary = Color(0xFFBAFA72),
        onPrimary = Color(0xFF132401),
        primaryContainer = Color(0xFF293E16),
        onPrimaryContainer = Color(0xFFD8F5B8),
        inversePrimary = Color(0xFF36680C),
        secondary = Color(0xFFC0CBB6),
        onSecondary = Color(0xFF242E1F),
        secondaryContainer = Color(0xFF323D2C),
        onSecondaryContainer = Color(0xFFE1EBD8),
        tertiary = Color(0xFFFF986E),
        onTertiary = Color(0xFF421600),
        tertiaryContainer = Color(0xFF58270F),
        onTertiaryContainer = Color(0xFFFFE4D7),
    )
    AppAccentColor.INDIGO -> AccentRoleTokens(
        primary = Color(0xFF9FA8DA),
        onPrimary = Color(0xFF0E1A5C),
        primaryContainer = Color(0xFF232F6E),
        onPrimaryContainer = Color(0xFFE0E5FF),
        inversePrimary = Color(0xFF3949AB),
        secondary = Color(0xFFB7C4DC),
        onSecondary = Color(0xFF1E293B),
        secondaryContainer = Color(0xFF333F54),
        onSecondaryContainer = Color(0xFFDDE5F4),
        tertiary = Color(0xFFFFB27D),
        onTertiary = Color(0xFF451A00),
        tertiaryContainer = Color(0xFF662900),
        onTertiaryContainer = Color(0xFFFFE3CC),
    )
    AppAccentColor.BLUE -> AccentRoleTokens(
        primary = Color(0xFF96BCFF),
        onPrimary = Color(0xFF08245B),
        primaryContainer = Color(0xFF183C85),
        onPrimaryContainer = Color(0xFFD9E6FF),
        inversePrimary = Color(0xFF1D56C8),
        secondary = Color(0xFFB8C6DF),
        onSecondary = Color(0xFF202D43),
        secondaryContainer = Color(0xFF37455C),
        onSecondaryContainer = Color(0xFFDDE6F6),
        tertiary = Color(0xFFFFB27D),
        onTertiary = Color(0xFF461B00),
        tertiaryContainer = Color(0xFF662A00),
        onTertiaryContainer = Color(0xFFFFE2CC),
    )
    AppAccentColor.TEAL -> AccentRoleTokens(
        primary = Color(0xFF64E0D3),
        onPrimary = Color(0xFF003732),
        primaryContainer = Color(0xFF00504A),
        onPrimaryContainer = Color(0xFFC3F2EC),
        inversePrimary = Color(0xFF0A6D65),
        secondary = Color(0xFFB2CCC8),
        onSecondary = Color(0xFF1D3532),
        secondaryContainer = Color(0xFF334B48),
        onSecondaryContainer = Color(0xFFD7EAE7),
        tertiary = Color(0xFFFFAE80),
        onTertiary = Color(0xFF481900),
        tertiaryContainer = Color(0xFF692800),
        onTertiaryContainer = Color(0xFFFFE2D1),
    )
    AppAccentColor.VIOLET -> AccentRoleTokens(
        primary = Color(0xFFCDB4FF),
        onPrimary = Color(0xFF35087A),
        primaryContainer = Color(0xFF4E2299),
        onPrimaryContainer = Color(0xFFEADDFF),
        inversePrimary = Color(0xFF6839C2),
        secondary = Color(0xFFC9BEDB),
        onSecondary = Color(0xFF312940),
        secondaryContainer = Color(0xFF473F58),
        onSecondaryContainer = Color(0xFFE8DFF5),
        tertiary = Color(0xFFFFAD87),
        onTertiary = Color(0xFF4A1800),
        tertiaryContainer = Color(0xFF6B2500),
        onTertiaryContainer = Color(0xFFFFE3D6),
    )
    AppAccentColor.ROSE -> AccentRoleTokens(
        primary = Color(0xFFFF98B4),
        onPrimary = Color(0xFF5A0622),
        primaryContainer = Color(0xFF830E35),
        onPrimaryContainer = Color(0xFFFFD9E2),
        inversePrimary = Color(0xFFB31B4A),
        secondary = Color(0xFFDCBDC5),
        onSecondary = Color(0xFF3E292F),
        secondaryContainer = Color(0xFF553E45),
        onSecondaryContainer = Color(0xFFF8DCE3),
        tertiary = Color(0xFF7ED6DC),
        onTertiary = Color(0xFF00373A),
        tertiaryContainer = Color(0xFF004F54),
        onTertiaryContainer = Color(0xFFC9EFF2),
    )
}

fun betterBguLightColorScheme(accent: AppAccentColor = AppAccentColor.BGU_ORANGE): ColorScheme {
    val roles = lightAccentTokens(accent)
    return lightColorScheme(
        primary = roles.primary,
        onPrimary = roles.onPrimary,
        primaryContainer = roles.primaryContainer,
        onPrimaryContainer = roles.onPrimaryContainer,
        inversePrimary = roles.inversePrimary,
        secondary = roles.secondary,
        onSecondary = roles.onSecondary,
        secondaryContainer = roles.secondaryContainer,
        onSecondaryContainer = roles.onSecondaryContainer,
        tertiary = roles.tertiary,
        onTertiary = roles.onTertiary,
        tertiaryContainer = roles.tertiaryContainer,
        onTertiaryContainer = roles.onTertiaryContainer,
        background = Color(0xFFF6F7F9),
        onBackground = Color(0xFF151719),
        surface = Color(0xFFF6F7F9),
        onSurface = Color(0xFF151719),
        surfaceVariant = Color(0xFFEBEDF1),
        onSurfaceVariant = Color(0xFF5F626B),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color.White,
        surfaceContainer = Color(0xFFEBEDF1),
        surfaceContainerHigh = Color(0xFFE6E8EC),
        surfaceContainerHighest = Color(0xFFDEE1E6),
        outline = Color(0xFF747780),
        outlineVariant = Color(0xFFE0E2E7),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
    )
}

fun betterBguDarkColorScheme(accent: AppAccentColor = AppAccentColor.BGU_ORANGE): ColorScheme {
    val roles = darkAccentTokens(accent)
    return darkColorScheme(
        primary = roles.primary,
        onPrimary = roles.onPrimary,
        primaryContainer = roles.primaryContainer,
        onPrimaryContainer = roles.onPrimaryContainer,
        inversePrimary = roles.inversePrimary,
        secondary = roles.secondary,
        onSecondary = roles.onSecondary,
        secondaryContainer = roles.secondaryContainer,
        onSecondaryContainer = roles.onSecondaryContainer,
        tertiary = roles.tertiary,
        onTertiary = roles.onTertiary,
        tertiaryContainer = roles.tertiaryContainer,
        onTertiaryContainer = roles.onTertiaryContainer,
        background = Color(0xFF101113),
        onBackground = Color(0xFFF5F6F7),
        surface = Color(0xFF101113),
        onSurface = Color(0xFFF5F6F7),
        surfaceVariant = Color(0xFF28292C),
        onSurfaceVariant = Color(0xFFB0B2B9),
        surfaceContainerLowest = Color(0xFF0A0B0C),
        surfaceContainerLow = Color(0xFF191A1D),
        surfaceContainer = Color(0xFF202124),
        surfaceContainerHigh = Color(0xFF28292C),
        surfaceContainerHighest = Color(0xFF323438),
        outline = Color(0xFF8B8E96),
        outlineVariant = Color(0xFF343639),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
    )
}

val BetterBguLightColorScheme: ColorScheme = betterBguLightColorScheme(AppAccentColor.BGU_ORANGE)
val BetterBguDarkColorScheme: ColorScheme = betterBguDarkColorScheme(AppAccentColor.BGU_ORANGE)

// Keep the selected scheme's accent roles, including Material You, on neutral OLED surfaces.
fun ColorScheme.toAmoledDark(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF28292C),
    onBackground = Color(0xFFF5F6F7),
    onSurface = Color(0xFFF5F6F7),
    onSurfaceVariant = Color(0xFFA3A5AC),
    outlineVariant = Color(0xFF28292C),
    surfaceVariant = Color(0xFF202124),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF131415),
    surfaceContainer = Color(0xFF191A1C),
    surfaceContainerHigh = Color(0xFF202124),
    surfaceContainerHighest = Color(0xFF28292C),
)
