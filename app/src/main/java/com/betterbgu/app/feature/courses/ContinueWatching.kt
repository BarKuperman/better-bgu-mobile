package com.betterbgu.app.feature.courses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.betterbgu.app.core.database.ContinueWatchingItem
import com.betterbgu.app.ui.theme.BidiText

// Draw the ribbon only in the trailing part of the banner. Geometry is cached until resize.
private fun Modifier.lectureWave(color: Color) = drawWithCache {
    val w = size.width
    val h = size.height
    val ribbon = Path().apply {
        repeat(48) { index ->
            val t = index / 47f
            moveTo(w * 0.35f, h * 0.52f)
            cubicTo(w * 0.58f, h * (0.05f + t), w * 0.67f, h * (0.65f - t * 0.5f), w * 0.79f, h * (0.24f + t * 0.4f))
            cubicTo(w * 0.88f, h * (0.01f + t * 0.9f), w * 0.92f, h * (0.6f - t * 0.22f), w * 1.01f, h * (0.6f - t * 0.1f))
        }
    }
    val brush = Brush.horizontalGradient(
        0.42f to Color.Transparent,
        0.7f to color.copy(alpha = 0.16f),
        0.87f to color.copy(alpha = 0.72f),
        1f to color.copy(alpha = 0.35f),
    )
    val stroke = Stroke(width = 0.6.dp.toPx())
    onDrawBehind { drawPath(ribbon, brush, style = stroke) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContinueWatching(
    lectures: List<ContinueWatchingItem>,
    onPlay: (ContinueWatchingItem) -> Unit,
    onDismiss: (ContinueWatchingItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest = lectures.firstOrNull() ?: return
    val progress = LectureProgress.from(latest.positionMs, latest.durationMs)
    var showAll by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    // This artwork always has a dark background, including in light mode.
    val highlight = if (scheme.surface.luminance() < 0.18f) scheme.primary else scheme.inversePrimary
    val start = highlight.copy(alpha = 0.10f).compositeOver(Color(0xFF080D07))
    val end = highlight.copy(alpha = 0.24f).compositeOver(Color(0xFF080D07))
    Surface(
        onClick = { onPlay(latest) },
        shape = RoundedCornerShape(16.dp),
        color = start,
        contentColor = Color.White,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.background(Brush.horizontalGradient(listOf(start, end)))
                .lectureWave(highlight)
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = highlight, modifier = Modifier.size(14.dp))
                Text(
                    "CONTINUE WATCHING",
                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                    color = highlight,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                    softWrap = false,
                )
                if (lectures.size > 1) {
                    TextButton(
                        onClick = { showAll = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 32.dp),
                    ) {
                        Text(
                            "All (${lectures.size})",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                IconButton(
                    onClick = { onDismiss(latest) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss continue watching",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            BidiText(
                text = latest.lectureTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
            )
            if (latest.courseName.isNotBlank()) {
                BidiText(
                    text = latest.courseName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(28.dp).background(highlight, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Resume lecture",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp),
                    )
                }
                progress.fraction?.let { fraction ->
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.weight(1f).height(4.dp),
                        color = highlight,
                        trackColor = Color.White.copy(alpha = 0.28f),
                    )
                }
                Text(
                    progress.label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }

    if (showAll) {
        ModalBottomSheet(onDismissRequest = { showAll = false }) {
            Text(
                "Continue watching",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            LazyColumn {
                items(lectures, key = { it.lectureId }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showAll = false
                                onPlay(item)
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LectureThumbnail(item)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            BidiText(
                                text = item.lectureTitle,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (item.courseName.isNotBlank()) {
                                BidiText(
                                    text = item.courseName,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Text(
                            LectureProgress.from(item.positionMs, item.durationMs).label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LectureThumbnail(item: ContinueWatchingItem) {
    Box(
        modifier = Modifier.size(68.dp, 46.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        val url = item.thumbnailUrl
        if (!url.isNullOrBlank()) {
            val context = LocalContext.current
            val request = remember(context, url, item.lectureId) {
                val key = "lecture_thumb_${item.lectureId}"
                ImageRequest.Builder(context).data(url).memoryCacheKey(key).diskCacheKey(key).build()
            }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}
