package com.betterbgu.app.feature.courses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.CourseAccentColors
import com.betterbgu.app.ui.theme.rememberCourseAccent

@Composable
fun CourseAccentPickerDialog(
    courseName: String,
    initialHex: String?,
    courseId: Long?,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val startArgb = remember(initialHex, courseId) {
        CourseAccentColors.parseArgbOrNull(initialHex)
            ?: CourseAccentColors.parseArgbOrNull(CourseAccentColors.defaultHex(courseId ?: 0L))!!
    }
    val startHsv = remember(startArgb) { CourseAccentColors.argbToHsv(startArgb) }

    var hue by remember { mutableFloatStateOf(startHsv.first) }
    var saturation by remember { mutableFloatStateOf(startHsv.second) }
    var value by remember { mutableFloatStateOf(startHsv.third) }
    var hexInput by remember { mutableStateOf(CourseAccentColors.formatHex(startArgb)) }
    var hexError by remember { mutableStateOf(false) }

    fun syncFromHsv(h: Float, s: Float, v: Float) {
        hue = h.coerceIn(0f, 360f)
        saturation = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        val argb = CourseAccentColors.hsvToArgb(hue, saturation, value)
        hexInput = CourseAccentColors.formatHex(argb)
        hexError = false
    }

    val currentHex = CourseAccentColors.formatHex(CourseAccentColors.hsvToArgb(hue, saturation, value))
    val previewAccent = rememberCourseAccent(currentHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Course Accent Color", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Live preview pill
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = previewAccent?.container ?: MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(previewAccent?.accent ?: MaterialTheme.colorScheme.primary),
                        )
                        BidiText(
                            text = courseName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewAccent?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Curated palette grid (2 rows x 6)
                Text(
                    text = "Palette",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CourseAccentColors.PRESET_PALETTE.chunked(6).forEach { rowSwatches ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            rowSwatches.forEach { (swatchHex, label) ->
                                val swatchArgb = CourseAccentColors.parseArgbOrNull(swatchHex)!!
                                val swatchColor = Color(swatchArgb)
                                val isSelected = currentHex.equals(swatchHex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                Color.Black.copy(alpha = 0.15f)
                                            },
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            val (h, s, v) = CourseAccentColors.argbToHsv(swatchArgb)
                                            syncFromHsv(h, s, v)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = label,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Free-choice HSV Saturation x Value picker + Hue slider
                Text(
                    text = "Free Choice",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val pureHueColor = Color(CourseAccentColors.hsvToArgb(hue, 1f, 1f))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(128.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .pointerInput(hue) {
                            detectTapGestures { offset ->
                                val s = (offset.x / size.width).coerceIn(0f, 1f)
                                val v = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                syncFromHsv(hue, s, v)
                            }
                        }
                        .pointerInput(hue) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val pos = change.position
                                val s = (pos.x / size.width).coerceIn(0f, 1f)
                                val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
                                syncFromHsv(hue, s, v)
                            }
                        },
                ) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.White, pureHueColor),
                        ),
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                        ),
                    )
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 10.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.5f),
                        radius = 11.5.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Red,
                                        Color.Yellow,
                                        Color.Green,
                                        Color.Cyan,
                                        Color.Blue,
                                        Color.Magenta,
                                        Color.Red,
                                    ),
                                ),
                            ),
                    )
                    Slider(
                        value = hue,
                        onValueChange = { nextHue -> syncFromHsv(nextHue, saturation, value) },
                        valueRange = 0f..360f,
                        colors = SliderDefaults.colors(
                            thumbColor = pureHueColor,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Direct Hex input
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw.take(7)
                        val parsed = CourseAccentColors.parseArgbOrNull(raw)
                        if (parsed != null) {
                            val (h, s, v) = CourseAccentColors.argbToHsv(parsed)
                            hue = h
                            saturation = s
                            value = v
                            hexError = false
                        } else {
                            hexError = true
                        }
                    },
                    label = { Text("Hex color") },
                    placeholder = { Text("#2563EB") },
                    isError = hexError,
                    supportingText = if (hexError) {
                        { Text("Enter a valid 6-digit hex (e.g. #2563EB)") }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!initialHex.isNullOrBlank()) {
                    TextButton(onClick = { onSave(null) }) {
                        Text("Reset")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val normalized = CourseAccentColors.normalizeHexOrNull(hexInput) ?: currentHex
                    onSave(normalized)
                },
                enabled = !hexError,
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
