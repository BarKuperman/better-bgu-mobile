package com.betterbgu.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.ui.theme.BidiText
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerOverlayPanel {
    SPEED_AND_AUDIO,
    SUBTITLES,
}

object PlayerSpeedPresets {
    val CYCLE_SPEEDS = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    val PANEL_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
    const val MIN_SPEED = 0.5f
    const val MAX_SPEED = 3.0f
    const val FINE_STEP = 0.05f

    /**
     * Cycles through 1.0x -> 1.25x -> 1.5x -> 1.75x -> 2.0x -> 1.0x.
     * If currentSpeed is outside the preset list, advances to the next higher preset (or wraps to 1.0x).
     */
    fun nextCycledSpeed(currentSpeed: Float): Float {
        val exactIndex = CYCLE_SPEEDS.indexOfFirst { abs(it - currentSpeed) < 0.015f }
        if (exactIndex >= 0) {
            return CYCLE_SPEEDS[(exactIndex + 1) % CYCLE_SPEEDS.size]
        }
        return CYCLE_SPEEDS.firstOrNull { it > currentSpeed + 0.015f } ?: CYCLE_SPEEDS.first()
    }

    fun stepSpeed(currentSpeed: Float, delta: Float): Float {
        return snapToFineStep(currentSpeed + delta)
    }

    fun snapToFineStep(rawSpeed: Float): Float {
        val snapped = (rawSpeed / FINE_STEP).roundToInt() * FINE_STEP
        return snapped.coerceIn(MIN_SPEED, MAX_SPEED)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    title: String,
    courseName: String,
    snapshot: PlaybackSnapshot,
    defaultSpeed: Float,
    subtitles: List<PlayerSubtitleOption>,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSeekBySeconds: (Int) -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onSaveDefaultSpeed: (Float) -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSubtitleSelected: (String?) -> Unit,
    onToggleDualCamera: () -> Unit,
    onToggleMiniOverlay: () -> Unit,
    onEnterPipClick: () -> Unit,
    onToggleOrientationClick: () -> Unit,
    onOverlayModalVisibilityChange: (Boolean) -> Unit,
    onAnyInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    canUseSideBySide: Boolean = false,
    onToggleDualLayout: () -> Unit = {},
    isTranscriptOpen: Boolean = false,
    activeTranscriptPanelMode: TranscriptPanelMode? = null,
    onToggleTranscript: () -> Unit = {},
    transcriptMatchTimestampsMs: List<Long> = emptyList(),
) {
    var activePanel by remember { mutableStateOf<PlayerOverlayPanel?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(activePanel) {
        onOverlayModalVisibilityChange(activePanel != null)
    }

    val displayedPositionMs = if (isScrubbing) scrubPositionMs.toLong() else snapshot.positionMs
    val totalDurationMs = snapshot.durationMs.coerceAtLeast(1L)

    // Never include IME insets in the video controls overlay; when the transcript search keyboard
    // opens, the transcript panel handles IME padding while video controls stay anchored inside the video frame.
    val baseSystemInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val controlsInsets = when (activeTranscriptPanelMode) {
        TranscriptPanelMode.BOTTOM_SHEET ->
            baseSystemInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        TranscriptPanelMode.COMPACT_SIDE_DRAWER,
        TranscriptPanelMode.EXPANDED_SIDE_PANEL,
        -> baseSystemInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
        null -> baseSystemInsets
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible && activePanel != PlayerOverlayPanel.SPEED_AND_AUDIO,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            0.32f to Color.Black.copy(alpha = 0.15f),
                            0.68f to Color.Black.copy(alpha = 0.15f),
                            1f to Color.Black.copy(alpha = 0.82f),
                        ),
                    )
                    .windowInsetsPadding(controlsInsets)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                // Top bar (adapts to 2 compact rows on narrow/portrait/transcript-split panes so title is never crushed)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                ) {
                    val stackTopActions = maxWidth < 520.dp
                    val topBarActions: @Composable () -> Unit = {
                        if (snapshot.hasDualStream) {
                            val isSideBySide = canUseSideBySide &&
                                snapshot.dualLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE

                            Surface(
                                onClick = {
                                    onAnyInteraction()
                                    onToggleDualCamera()
                                },
                                color = if (snapshot.isDualActiveInMain) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.18f)
                                },
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Cameraswitch,
                                        contentDescription = "Switch camera",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (snapshot.isDualActiveInMain) "Cam 2" else "Cam 1",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }

                            if (canUseSideBySide) {
                                Surface(
                                    onClick = {
                                        onAnyInteraction()
                                        onToggleDualLayout()
                                    },
                                    color = if (isSideBySide) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.18f)
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ViewColumn,
                                            contentDescription = if (isSideBySide) {
                                                "Switch to floating overlay"
                                            } else {
                                                "Switch to side-by-side split"
                                            },
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = if (isSideBySide) "Split" else "Overlay",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            if (!isSideBySide) {
                                IconButton(onClick = {
                                    onAnyInteraction()
                                    onToggleMiniOverlay()
                                }) {
                                    Icon(
                                        imageVector = Icons.Outlined.ViewInAr,
                                        contentDescription = "Toggle mini camera overlay",
                                        tint = if (snapshot.isMiniOverlayVisible) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White
                                        },
                                    )
                                }
                            }
                        }

                        if (subtitles.isNotEmpty()) {
                            IconButton(onClick = {
                                onAnyInteraction()
                                activePanel = PlayerOverlayPanel.SUBTITLES
                            }) {
                                Icon(
                                    imageVector = Icons.Outlined.ClosedCaption,
                                    contentDescription = "Subtitles",
                                    tint = if (snapshot.selectedSubtitleLanguage != null) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.White.copy(alpha = 0.7f)
                                    },
                                )
                            }

                            IconButton(onClick = {
                                onAnyInteraction()
                                activePanel = null
                                onToggleTranscript()
                            }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Subject,
                                    contentDescription = "Transcript",
                                    tint = if (isTranscriptOpen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White
                                    },
                                )
                            }
                        }

                        IconButton(onClick = {
                            onAnyInteraction()
                            onEnterPipClick()
                        }) {
                            Icon(
                                imageVector = Icons.Outlined.PictureInPictureAlt,
                                contentDescription = "Picture in Picture",
                                tint = Color.White,
                            )
                        }
                    }

                    if (stackTopActions) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IconButton(onClick = {
                                    onAnyInteraction()
                                    onBackClick()
                                }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back",
                                        tint = Color.White,
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    BidiText(
                                        text = title,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (courseName.isNotBlank()) {
                                        BidiText(
                                            text = courseName,
                                            color = Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                topBarActions()
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(onClick = {
                                onAnyInteraction()
                                onBackClick()
                            }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White,
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                BidiText(
                                    text = title,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (courseName.isNotBlank()) {
                                    BidiText(
                                        text = courseName,
                                        color = Color.White.copy(alpha = 0.75f),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            topBarActions()
                        }
                    }
                }

                // Center transport controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    IconButton(
                        onClick = {
                            onAnyInteraction()
                            onSeekBySeconds(-10)
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Replay10,
                            contentDescription = "Back 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable {
                                onAnyInteraction()
                                onPlayPauseClick()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (snapshot.isBuffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(34.dp),
                            )
                        } else {
                            Icon(
                                imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            onAnyInteraction()
                            onSeekBySeconds(10)
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                // Bottom scrub bar & quick controls (tap speed to cycle, long-press for full speed/audio panel)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${formatDurationMs(displayedPositionMs)} / ${formatDurationMs(snapshot.durationMs)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val isModifiedSpeed = abs(snapshot.playbackSpeed - 1.0f) > 0.01f
                            val isBoosted = snapshot.audioBoostPercent > 100
                            Surface(
                                color = if (isModifiedSpeed) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                } else {
                                    Color.White.copy(alpha = 0.18f)
                                },
                                border = if (isBoosted) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                                } else {
                                    null
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .combinedClickable(
                                        onClick = {
                                            onAnyInteraction()
                                            onSpeedSelected(PlayerSpeedPresets.nextCycledSpeed(snapshot.playbackSpeed))
                                        },
                                        onLongClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onAnyInteraction()
                                            activePanel = PlayerOverlayPanel.SPEED_AND_AUDIO
                                        },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Speed,
                                        contentDescription = "Playback speed (tap to cycle, hold for options)",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = formatSpeedLabel(snapshot.playbackSpeed),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    onAnyInteraction()
                                    onToggleOrientationClick()
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ScreenRotation,
                                    contentDescription = "Rotate screen",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    val matchFractions = remember(transcriptMatchTimestampsMs, snapshot.durationMs) {
                        TranscriptLayoutRules.computeTimelineMatchFractions(
                            matchTimestampsMs = transcriptMatchTimestampsMs,
                            durationMs = snapshot.durationMs,
                        )
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Slider(
                            value = displayedPositionMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                            onValueChange = { value ->
                                isScrubbing = true
                                scrubPositionMs = value
                                onAnyInteraction()
                            },
                            onValueChangeFinished = {
                                isScrubbing = false
                                onSeekToMs(scrubPositionMs.toLong())
                            },
                            valueRange = 0f..totalDurationMs.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (matchFractions.isNotEmpty()) {
                            val markerColor = Color(0xFFFFB574)
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp)
                                    .height(14.dp),
                            ) {
                                val tickWidth = 3.dp.toPx()
                                val tickHeight = 10.dp.toPx()
                                val corner = androidx.compose.ui.geometry.CornerRadius(tickWidth / 2f)
                                val top = (size.height - tickHeight) / 2f
                                for (fraction in matchFractions) {
                                    val x = (fraction * size.width - tickWidth / 2f)
                                        .coerceIn(0f, (size.width - tickWidth).coerceAtLeast(0f))
                                    drawRoundRect(
                                        color = markerColor,
                                        topLeft = androidx.compose.ui.geometry.Offset(x, top),
                                        size = androidx.compose.ui.geometry.Size(tickWidth, tickHeight),
                                        cornerRadius = corner,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sleek compact floating card overlay for long-press Speed & Audio Boost
        AnimatedVisibility(
            visible = activePanel == PlayerOverlayPanel.SPEED_AND_AUDIO,
            enter = fadeIn() + scaleIn(initialScale = 0.94f),
            exit = fadeOut() + scaleOut(targetScale = 0.94f),
            modifier = Modifier.fillMaxSize(),
        ) {
            SpeedAndAudioFloatingPanel(
                currentSpeed = snapshot.playbackSpeed,
                defaultSpeed = defaultSpeed,
                audioBoostPercent = snapshot.audioBoostPercent,
                onSpeedChange = onSpeedSelected,
                onSaveDefaultSpeed = onSaveDefaultSpeed,
                onAudioBoostChange = onAudioBoostChange,
                onDismiss = {
                    activePanel = null
                    onAnyInteraction()
                },
            )
        }
    }

    if (activePanel == PlayerOverlayPanel.SUBTITLES) {
        ModalBottomSheet(onDismissRequest = { activePanel = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "Captions (WebVTT)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                ListItem(
                    headlineContent = { Text("Off") },
                    trailingContent = {
                        RadioButton(
                            selected = snapshot.selectedSubtitleLanguage == null,
                            onClick = {
                                onSubtitleSelected(null)
                                activePanel = null
                            },
                        )
                    },
                    modifier = Modifier.clickable {
                        onSubtitleSelected(null)
                        activePanel = null
                    },
                )
                subtitles.forEach { track ->
                    val selected = snapshot.selectedSubtitleLanguage.equals(track.srclang, ignoreCase = true)
                    ListItem(
                        headlineContent = { Text(track.label) },
                        supportingContent = { Text(track.srclang.uppercase()) },
                        trailingContent = {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSubtitleSelected(track.srclang)
                                    activePanel = null
                                },
                            )
                        },
                        modifier = Modifier.clickable {
                            onSubtitleSelected(track.srclang)
                            activePanel = null
                        },
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedAndAudioFloatingPanel(
    currentSpeed: Float,
    defaultSpeed: Float,
    audioBoostPercent: Int,
    onSpeedChange: (Float) -> Unit,
    onSaveDefaultSpeed: (Float) -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDefaultSpeed = abs(currentSpeed - defaultSpeed) < 0.015f
    val isNormalSpeed = abs(currentSpeed - 1.0f) < 0.015f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = Color(0xF2151822),
            contentColor = Color.White,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 390.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Playback Speed",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = String.format("%.2f×", currentSpeed),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close speed panel",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Fine-step slider with - / + stepper buttons (0.05x steps)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            onSpeedChange(PlayerSpeedPresets.stepSpeed(currentSpeed, -PlayerSpeedPresets.FINE_STEP))
                        },
                        enabled = currentSpeed > PlayerSpeedPresets.MIN_SPEED + 0.005f,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f)),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = "Decrease speed by 0.05x",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Slider(
                        value = currentSpeed.coerceIn(
                            PlayerSpeedPresets.MIN_SPEED,
                            PlayerSpeedPresets.MAX_SPEED,
                        ),
                        onValueChange = { raw ->
                            onSpeedChange(PlayerSpeedPresets.snapToFineStep(raw))
                        },
                        valueRange = PlayerSpeedPresets.MIN_SPEED..PlayerSpeedPresets.MAX_SPEED,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                        ),
                        modifier = Modifier.weight(1f),
                    )

                    IconButton(
                        onClick = {
                            onSpeedChange(PlayerSpeedPresets.stepSpeed(currentSpeed, PlayerSpeedPresets.FINE_STEP))
                        },
                        enabled = currentSpeed < PlayerSpeedPresets.MAX_SPEED - 0.005f,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f)),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Increase speed by 0.05x",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Quick preset pills
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PlayerSpeedPresets.PANEL_PRESETS.forEach { preset ->
                        val selected = abs(currentSpeed - preset) < 0.015f
                        Surface(
                            onClick = { onSpeedChange(preset) },
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.1f)
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = formatSpeedLabel(preset),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // Reset 1.0x + Save as default row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onSpeedChange(1.0f) },
                        enabled = !isNormalSpeed,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            Color.White.copy(alpha = if (isNormalSpeed) 0.12f else 0.28f),
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color.White,
                            disabledContentColor = Color.White.copy(alpha = 0.35f),
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            "Reset 1.0×",
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }

                    FilledTonalButton(
                        onClick = { onSaveDefaultSpeed(currentSpeed) },
                        enabled = !isDefaultSpeed,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isDefaultSpeed) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                "Default",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        } else {
                            Text(
                                "Save as default",
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // Audio Boost section (moved here from player bar)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.GraphicEq,
                                contentDescription = null,
                                tint = if (audioBoostPercent > 100) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    Color.White.copy(alpha = 0.75f)
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Audio Boost",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (audioBoostPercent > 100) {
                                TextButton(
                                    onClick = { onAudioBoostChange(100) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.heightIn(min = 32.dp),
                                ) {
                                    Text(
                                        text = "Reset",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Text(
                                text = "$audioBoostPercent%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (audioBoostPercent > 100) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    Color.White.copy(alpha = 0.85f)
                                },
                            )
                        }
                    }

                    Slider(
                        value = audioBoostPercent.toFloat(),
                        onValueChange = { raw ->
                            val stepped = ((raw / 10f).roundToInt() * 10).coerceIn(100, 300)
                            onAudioBoostChange(stepped)
                        },
                        valueRange = 100f..300f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = if (audioBoostPercent > 100) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

fun formatSpeedLabel(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (rounded % 1f == 0f) {
        String.format(java.util.Locale.US, "%.1f×", rounded)
    } else {
        val number = String.format(java.util.Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        "${number}×"
    }
}
