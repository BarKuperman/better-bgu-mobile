package com.betterbgu.app.feature.player

import android.view.LayoutInflater
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.betterbgu.app.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Draggable rounded 16:9 corner mini-window (~32% screen width) hosting the secondary camera stream,
 * snapping smoothly to the nearest corner with 1-tap swap and close actions.
 */
@Composable
fun DraggableDualOverlay(
    player: Player,
    onSwapClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()

        val marginDp = 14.dp
        val overlayWidthDp = (maxWidth * 0.32f).coerceIn(136.dp, 260.dp)
        val overlayHeightDp = overlayWidthDp * (9f / 16f)

        val marginPx = with(density) { marginDp.toPx() }
        val overlayWidthPx = with(density) { overlayWidthDp.toPx() }
        val overlayHeightPx = with(density) { overlayHeightDp.toPx() }
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }

        val minX = marginPx
        val maxX = (containerWidthPx - overlayWidthPx - marginPx).coerceAtLeast(minX)
        val minY = marginPx + with(density) { 44.dp.toPx() }
        val maxY = (containerHeightPx - overlayHeightPx - marginPx - with(density) { 64.dp.toPx() }).coerceAtLeast(minY)

        val offsetX = remember { Animatable(maxX) }
        val offsetY = remember { Animatable(minY) }

        LaunchedEffect(maxX, maxY) {
            offsetX.snapTo(offsetX.value.coerceIn(minX, maxX))
            offsetY.snapTo(offsetY.value.coerceIn(minY, maxY))
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .width(overlayWidthDp)
                .aspectRatio(16f / 9f)
                .shadow(10.dp, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .pointerInput(minX, maxX, minY, maxY) {
                    detectDragGestures(
                        onDragEnd = {
                            val snapX = if (offsetX.value + overlayWidthPx / 2f < containerWidthPx / 2f) minX else maxX
                            val snapY = if (offsetY.value + overlayHeightPx / 2f < containerHeightPx / 2f) minY else maxY
                            scope.launch {
                                launch {
                                    offsetX.animateTo(
                                        snapX,
                                        spring(stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                                launch {
                                    offsetY.animateTo(
                                        snapY,
                                        spring(stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo((offsetX.value + dragAmount.x).coerceIn(minX, maxX))
                                offsetY.snapTo((offsetY.value + dragAmount.y).coerceIn(minY, maxY))
                            }
                        },
                    )
                },
        ) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.view_texture_player, null) as PlayerView).apply {
                        this.player = player
                    }
                },
                update = { view ->
                    if (view.player !== player) {
                        view.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onSwapClick,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = "Swap camera",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = onCloseClick,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close mini-overlay",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}
