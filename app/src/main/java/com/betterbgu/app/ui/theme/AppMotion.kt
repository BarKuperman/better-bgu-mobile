package com.betterbgu.app.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Centralized Material 3 motion curves, durations, and Shared Axis X transitions
 * shared across phones and tablets so navigation never exposes bezel gaps or oversized slides.
 */
object AppMotion {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardEasing = FastOutSlowInEasing

    const val STANDARD_FADE_MS = 90
    const val DETAIL_FADE_MS = 90
    const val SIDEBAR_WIDTH_MS = 180

    val TABLET_TRAVEL_DP: Dp = 32.dp
    val PHONE_TRAVEL_DP: Dp = 48.dp

    fun travelDp(isTablet: Boolean): Dp = if (isTablet) TABLET_TRAVEL_DP else PHONE_TRAVEL_DP

    fun screenEnter(travelPx: Int): EnterTransition {
        return slideInHorizontally(
            animationSpec = tween(durationMillis = 260, easing = StandardEasing),
        ) { travelPx } + fadeIn(
            animationSpec = tween(durationMillis = 200, easing = StandardEasing),
        )
    }

    fun screenExit(travelPx: Int): ExitTransition {
        return slideOutHorizontally(
            animationSpec = tween(durationMillis = 220, easing = StandardEasing),
        ) { -travelPx / 2 } + fadeOut(
            animationSpec = tween(durationMillis = 140, easing = StandardEasing),
        )
    }

    fun screenPopEnter(travelPx: Int): EnterTransition {
        return slideInHorizontally(
            animationSpec = tween(durationMillis = 240, easing = StandardEasing),
        ) { -travelPx / 2 } + fadeIn(
            animationSpec = tween(durationMillis = 180, easing = StandardEasing),
        )
    }

    fun screenPopExit(travelPx: Int, isTablet: Boolean): ExitTransition {
        val slideAndFade = slideOutHorizontally(
            animationSpec = tween(durationMillis = 220, easing = StandardEasing),
        ) { travelPx } + fadeOut(
            animationSpec = tween(durationMillis = 140, easing = StandardEasing),
        )
        return if (isTablet) {
            slideAndFade
        } else {
            scaleOut(
                targetScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0.5f),
                animationSpec = tween(durationMillis = 220, easing = StandardEasing),
            ) + slideAndFade
        }
    }
}
