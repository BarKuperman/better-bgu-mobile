package com.betterbgu.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class VerticalHudKind {
    BRIGHTNESS,
    VOLUME,
}

data class SeekRippleState(
    val activeSide: Int = 0, // -1 left, 0 hidden, +1 right
    val leftDisplayedSeconds: Int = -10,
    val rightDisplayedSeconds: Int = 10,
) {
    fun onDoubleTap(side: Int, stepSeconds: Int = 10): SeekRippleState = when {
        side < 0 -> {
            val next = if (activeSide == -1) leftDisplayedSeconds - stepSeconds else -stepSeconds
            copy(activeSide = -1, leftDisplayedSeconds = next)
        }
        side > 0 -> {
            val next = if (activeSide == 1) rightDisplayedSeconds + stepSeconds else stepSeconds
            copy(activeSide = 1, rightDisplayedSeconds = next)
        }
        else -> this
    }

    /**
     * Hides the indicator without zeroing [leftDisplayedSeconds] / [rightDisplayedSeconds],
     * preventing the text from flashing `0s` while `AnimatedVisibility` runs its `fadeOut()`.
     */
    fun onHide(): SeekRippleState = copy(activeSide = 0)
}

/**
 * Pure-JVM hit-testing and state rules for [PlayerGestureLayer].
 */
object PlayerGestureRules {
    const val VERTICAL_DRAG_EDGE_FRACTION = 0.20f
    const val VERTICAL_DRAG_MAX_EDGE_DP = 120f
    const val VERTICAL_DRAG_GUARD_FRACTION = 0.10f
    const val VERTICAL_DRAG_MAX_GUARD_DP = 32f

    /**
     * Only activates vertical brightness (left) or volume (right) drags when the gesture starts
     * inside the left/right edge strip and outside the top/bottom system-gesture guard band.
     */
    fun resolveVerticalDragHudKind(
        startX: Float,
        startY: Float,
        containerWidth: Float,
        containerHeight: Float,
        maxEdgeWidthPx: Float,
        maxVerticalGuardPx: Float,
    ): VerticalHudKind? {
        if (containerWidth <= 0f || containerHeight <= 0f) return null
        val verticalGuard = minOf(containerHeight * VERTICAL_DRAG_GUARD_FRACTION, maxVerticalGuardPx)
            .coerceAtLeast(0f)
        if (startY < verticalGuard || startY > (containerHeight - verticalGuard)) {
            return null
        }
        val edgeWidth = minOf(containerWidth * VERTICAL_DRAG_EDGE_FRACTION, maxEdgeWidthPx)
            .coerceAtLeast(0f)
        return when {
            startX <= edgeWidth -> VerticalHudKind.BRIGHTNESS
            startX >= (containerWidth - edgeWidth) -> VerticalHudKind.VOLUME
            else -> null
        }
    }
}

/**
 * Fullscreen mobile player gesture surface:
 * - Single tap: toggle controls overlay
 * - Double-tap left/right third: ±10s with animated translucent ripple & cumulative delta
 * - Press-and-hold: temporary 2.0x (or max(speed, 2.0x)) with top pill indicator
 * - Vertical drag near left edge: brightness HUD (0.01..1.0)
 * - Vertical drag near right edge: volume HUD (0.0..1.0)
 */
@Composable
fun PlayerGestureLayer(
    isTempSpeedActive: Boolean,
    tempSpeedValue: Float,
    onSingleTap: () -> Unit,
    onDoubleTapSeek: (deltaSeconds: Int) -> Unit,
    onCenterDoubleTap: () -> Unit,
    onStartTempSpeed: () -> Unit,
    onEndTempSpeed: () -> Unit,
    getCurrentBrightness: () -> Float,
    onBrightnessChange: (Float) -> Unit,
    getCurrentVolumeFraction: () -> Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var seekRippleState by remember { mutableStateOf(SeekRippleState()) }
    var seekRippleToken by remember { mutableIntStateOf(0) }

    var isHudVisible by remember { mutableStateOf(false) }
    var isDraggingHud by remember { mutableStateOf(false) }
    var displayedHudKind by remember { mutableStateOf(VerticalHudKind.VOLUME) }
    var activeHudValue by remember { mutableFloatStateOf(0.5f) }
    var hudHideToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(seekRippleToken) {
        if (seekRippleToken > 0) {
            delay(800L)
            seekRippleState = seekRippleState.onHide()
        }
    }

    LaunchedEffect(hudHideToken, isDraggingHud) {
        if (hudHideToken > 0 && !isDraggingHud) {
            delay(700L)
            isHudVisible = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var longPressActive = false
                detectTapGestures(
                    onPress = {
                        longPressActive = false
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (longPressActive) {
                                longPressActive = false
                                onEndTempSpeed()
                            }
                        }
                    },
                    onLongPress = {
                        longPressActive = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStartTempSpeed()
                    },
                    onTap = {
                        onSingleTap()
                    },
                    onDoubleTap = { offset ->
                        val third = size.width / 3f
                        when {
                            offset.x < third -> {
                                seekRippleState = seekRippleState.onDoubleTap(side = -1)
                                seekRippleToken++
                                onDoubleTapSeek(-10)
                            }
                            offset.x > third * 2f -> {
                                seekRippleState = seekRippleState.onDoubleTap(side = 1)
                                seekRippleToken++
                                onDoubleTapSeek(10)
                            }
                            else -> onCenterDoubleTap()
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                var draggingKind: VerticalHudKind? = null
                var startFraction = 0.5f
                var totalDragY = 0f

                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        totalDragY = 0f
                        val resolved = PlayerGestureRules.resolveVerticalDragHudKind(
                            startX = startOffset.x,
                            startY = startOffset.y,
                            containerWidth = size.width.toFloat(),
                            containerHeight = size.height.toFloat(),
                            maxEdgeWidthPx = PlayerGestureRules.VERTICAL_DRAG_MAX_EDGE_DP.dp.toPx(),
                            maxVerticalGuardPx = PlayerGestureRules.VERTICAL_DRAG_MAX_GUARD_DP.dp.toPx(),
                        )
                        draggingKind = resolved
                        if (resolved != null) {
                            startFraction = when (resolved) {
                                VerticalHudKind.BRIGHTNESS -> getCurrentBrightness().coerceIn(0.01f, 1f)
                                VerticalHudKind.VOLUME -> getCurrentVolumeFraction().coerceIn(0f, 1f)
                            }
                            displayedHudKind = resolved
                            activeHudValue = startFraction
                            isDraggingHud = true
                            isHudVisible = true
                        }
                    },
                    onDragEnd = {
                        if (draggingKind != null) {
                            draggingKind = null
                            isDraggingHud = false
                            hudHideToken++
                        }
                    },
                    onDragCancel = {
                        if (draggingKind != null) {
                            draggingKind = null
                            isDraggingHud = false
                            hudHideToken++
                        }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        val kind = draggingKind ?: return@detectVerticalDragGestures
                        change.consume()
                        totalDragY -= dragAmount
                        val sensitivityHeight = (size.height * 0.65f).coerceAtLeast(240f)
                        val deltaFraction = totalDragY / sensitivityHeight
                        when (kind) {
                            VerticalHudKind.BRIGHTNESS -> {
                                val next = (startFraction + deltaFraction).coerceIn(0.01f, 1f)
                                activeHudValue = next
                                onBrightnessChange(next)
                            }
                            VerticalHudKind.VOLUME -> {
                                val next = (startFraction + deltaFraction).coerceIn(0f, 1f)
                                activeHudValue = next
                                onVolumeChange(next)
                            }
                        }
                    },
                )
            },
    ) {
        // Left double-tap -10s translucent ripple indicator
        AnimatedVisibility(
            visible = seekRippleState.activeSide == -1,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 32.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.FastRewind,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = "${seekRippleState.leftDisplayedSeconds}s",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Right double-tap +10s translucent ripple indicator
        AnimatedVisibility(
            visible = seekRippleState.activeSide == 1,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 32.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = "+${seekRippleState.rightDisplayedSeconds}s",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Press-and-hold temporary 2.0x pill indicator
        AnimatedVisibility(
            visible = isTempSpeedActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(20.dp),
            ) {
                Text(
                    text = String.format("%.1f× >>", tempSpeedValue),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        // Brightness / Volume vertical HUD bar
        AnimatedVisibility(
            visible = isHudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(
                    if (displayedHudKind == VerticalHudKind.BRIGHTNESS) {
                        Alignment.CenterStart
                    } else {
                        Alignment.CenterEnd
                    },
                )
                .padding(horizontal = 28.dp),
        ) {
            val isBrightness = displayedHudKind == VerticalHudKind.BRIGHTNESS
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (isBrightness) {
                            Icons.Outlined.Brightness6
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(110.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(6.dp)
                                .fillMaxHeight(activeHudValue.coerceIn(0f, 1f))
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White),
                        )
                    }
                    Text(
                        text = "${(activeHudValue * 100).toInt()}%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
