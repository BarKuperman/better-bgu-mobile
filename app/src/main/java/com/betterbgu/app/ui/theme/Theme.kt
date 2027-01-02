package com.betterbgu.app.ui.theme

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.betterbgu.app.core.settings.AcademicYearFormat
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.core.settings.ThemeMode

val LocalAcademicYearFormat = staticCompositionLocalOf { AcademicYearFormat.HEBREW }

private val AppTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(
            fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp,
        ),
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        bodySmall = bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    )
}

@Composable
fun BetterBguTheme(
    settings: AppSettings = AppSettings(),
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when {
        forceDark -> true
        settings.themeMode == ThemeMode.DARK -> true
        settings.themeMode == ThemeMode.LIGHT -> false
        else -> systemDark
    }

    val context = LocalContext.current
    val baseScheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDarkTheme -> betterBguDarkColorScheme(settings.accentColor)
        else -> betterBguLightColorScheme(settings.accentColor)
    }

    val colorScheme = if (useDarkTheme && settings.amoledDark) {
        baseScheme.toAmoledDark()
    } else {
        baseScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.setBackgroundDrawable(ColorDrawable(colorScheme.background.toArgb()))
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDarkTheme
                isAppearanceLightNavigationBars = !useDarkTheme
            }
        }
    }

    // Keep overall UI LTR (English) while BidiText renders Hebrew content cleanly
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalAcademicYearFormat provides settings.academicYearFormat,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
