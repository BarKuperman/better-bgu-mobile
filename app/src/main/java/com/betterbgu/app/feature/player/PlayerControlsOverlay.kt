package com.betterbgu.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.ui.theme.BidiText
import kotlin.math.roundToInt

private enum class PlayerSheetType {
    SPEED_AND_AUDIO,
    SUBTITLES,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    title: String,
    courseName: String,
    snapshot: PlaybackSnapshot,
    subtitles: List<PlayerSubtitleOption>,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSeekBySeconds: (Int) -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSubtitleSelected: (String?) -> Unit,
    onToggleDualCamera: () -> Unit,
    onToggleMiniOverlay: () -> Unit,
    onEnterPipClick: () -> Unit,
    onToggleOrientationClick: () -> Unit,
    onAnyInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeSheet by remember { mutableStateOf<PlayerSheetType?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }

    val displayedPositionMs = if (isScrubbing) scrubPositionMs.toLong() else snapshot.positionMs
    val totalDurationMs = snapshot.durationMs.coerceAtLeast(1L)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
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
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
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

                if (snapshot.hasDualStream) {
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
                            )
                        }
                    }

                    IconButton(onClick = {
                        onAnyInteraction()
                        onToggleMiniOverlay()
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.ViewInAr,
                            contentDescription = "Toggle mini camera overlay",
                            tint = if (snapshot.isMiniOverlayVisible) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.White
                            },
                        )
                    }
                }

                if (subtitles.isNotEmpty()) {
                    IconButton(onClick = {
                        onAnyInteraction()
                        activeSheet = PlayerSheetType.SUBTITLES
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

            // Bottom scrub bar & quick pills
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${formatDurationMs(displayedPositionMs)} / ${formatDurationMs(snapshot.durationMs)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            onClick = {
                                onAnyInteraction()
                                activeSheet = PlayerSheetType.SPEED_AND_AUDIO
                            },
                            color = Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Speed,
                                    contentDescription = "Playback speed",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = formatSpeedLabel(snapshot.playbackSpeed),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                onAnyInteraction()
                                activeSheet = PlayerSheetType.SPEED_AND_AUDIO
                            },
                            color = if (snapshot.audioBoostPercent > 100) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
                            } else {
                                Color.White.copy(alpha = 0.18f)
                            },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = "Audio boost",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "${snapshot.audioBoostPercent}%",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                onAnyInteraction()
                                onToggleOrientationClick()
                            },
                            modifier = Modifier.size(32.dp),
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
            }
        }
    }

    // Bottom sheets for Speed / Audio Boost and Subtitles
    when (activeSheet) {
        PlayerSheetType.SPEED_AND_AUDIO -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = null }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = "Playback Speed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    val speeds = listOf(
                        0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f, 2.75f, 3.0f,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        speeds.forEach { speed ->
                            val selected = kotlin.math.abs(snapshot.playbackSpeed - speed) < 0.01f
                            FilterChip(
                                selected = selected,
                                onClick = { onSpeedSelected(speed) },
                                label = { Text(formatSpeedLabel(speed)) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Audio Boost",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${snapshot.audioBoostPercent}%",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = snapshot.audioBoostPercent.toFloat(),
                        onValueChange = { raw ->
                            val stepped = ((raw / 10f).roundToInt() * 10).coerceIn(100, 300)
                            onAudioBoostChange(stepped)
                        },
                        valueRange = 100f..300f,
                    )
                    Text(
                        text = "Boosts quiet lecture room recordings up to 300% using hardware LoudnessEnhancer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        PlayerSheetType.SUBTITLES -> {
            ModalBottomSheet(onDismissRequest = { activeSheet = null }) {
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
                                    activeSheet = null
                                },
                            )
                        },
                        modifier = Modifier.clickable {
                            onSubtitleSelected(null)
                            activeSheet = null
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
                                        activeSheet = null
                                    },
                                )
                            },
                            modifier = Modifier.clickable {
                                onSubtitleSelected(track.srclang)
                                activeSheet = null
                            },
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }

        null -> Unit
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

private fun formatSpeedLabel(speed: Float): String {
    return if (speed % 1f == 0f) {
        String.format("%.1f×", speed)
    } else {
        String.format("%.2f×", speed).trimEnd('0').let { if (it.endsWith(".")) "${it}0×" else it }
    }
}
