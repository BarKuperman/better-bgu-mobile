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

/**
 * Fullscreen mobile player gesture surface:
 * - Single tap: toggle controls overlay
 * - Double-tap left/right third: ±10s with animated translucent ripple & cumulative delta
 * - Press-and-hold: temporary 2.0x (or max(speed, 2.0x)) with top pill indicator
 * - Vertical drag left half: brightness HUD (0.01..1.0)
 * - Vertical drag right half: volume HUD (0.0..1.0)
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
    var seekSide by remember { mutableIntStateOf(0) } // -1 left, +1 right, 0 none
    var cumulativeSeekSeconds by remember { mutableIntStateOf(0) }
    var seekRippleToken by remember { mutableIntStateOf(0) }

    var activeHudKind by remember { mutableStateOf<VerticalHudKind?>(null) }
    var activeHudValue by remember { mutableFloatStateOf(0.5f) }
    var hudHideToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(seekRippleToken) {
        if (seekRippleToken > 0) {
            delay(800L)
            seekSide = 0
            cumulativeSeekSeconds = 0
        }
    }

    LaunchedEffect(hudHideToken) {
        if (hudHideToken > 0) {
            delay(700L)
            activeHudKind = null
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
                                val nextCumulative = if (seekSide == -1) cumulativeSeekSeconds - 10 else -10
                                seekSide = -1
                                cumulativeSeekSeconds = nextCumulative
                                seekRippleToken++
                                onDoubleTapSeek(-10)
                            }
                            offset.x > third * 2f -> {
                                val nextCumulative = if (seekSide == 1) cumulativeSeekSeconds + 10 else 10
                                seekSide = 1
                                cumulativeSeekSeconds = nextCumulative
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
                        if (startOffset.x < size.width / 2f) {
                            draggingKind = VerticalHudKind.BRIGHTNESS
                            startFraction = getCurrentBrightness().coerceIn(0.01f, 1f)
                        } else {
                            draggingKind = VerticalHudKind.VOLUME
                            startFraction = getCurrentVolumeFraction().coerceIn(0f, 1f)
                        }
                        activeHudKind = draggingKind
                        activeHudValue = startFraction
                    },
                    onDragEnd = {
                        draggingKind = null
                        hudHideToken++
                    },
                    onDragCancel = {
                        draggingKind = null
                        hudHideToken++
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        totalDragY -= dragAmount
                        val sensitivityHeight = (size.height * 0.65f).coerceAtLeast(240f)
                        val deltaFraction = totalDragY / sensitivityHeight
                        when (draggingKind) {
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
                            null -> Unit
                        }
                    },
                )
            },
    ) {
        // Left double-tap -10s translucent ripple indicator
        AnimatedVisibility(
            visible = seekSide == -1,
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
                        text = "${cumulativeSeekSeconds}s",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Right double-tap +10s translucent ripple indicator
        AnimatedVisibility(
            visible = seekSide == 1,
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
                        text = "+${cumulativeSeekSeconds}s",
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
            visible = activeHudKind != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(
                    if (activeHudKind == VerticalHudKind.BRIGHTNESS) {
                        Alignment.CenterStart
                    } else {
                        Alignment.CenterEnd
                    },
                )
                .padding(horizontal = 28.dp),
        ) {
            val isBrightness = activeHudKind == VerticalHudKind.BRIGHTNESS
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
