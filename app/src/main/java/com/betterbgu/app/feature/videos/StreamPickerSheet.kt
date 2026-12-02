package com.betterbgu.app.feature.videos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.download.DualStreamDownloadChoice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamPickerSheet(
    prompt: PendingDownloadPrompt,
    onSelectStreamChoice: (DualStreamDownloadChoice) -> Unit,
    onMeteredDataDecision: (downloadNowAnyway: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        when (prompt) {
            is PendingDownloadPrompt.StreamChoice -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Dual-Stream Lecture Download",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (prompt.lectures.size == 1) {
                            "This lecture includes two camera feeds. Choose which stream(s) to save offline:"
                        } else {
                            "Your selection includes dual-stream lectures. Choose which camera feeds to download:"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            headlineContent = { Text("Main Camera (with audio)", fontWeight = FontWeight.Medium) },
                            supportingContent = { Text("Recommended — smaller download size") },
                            leadingContent = { Icon(Icons.Outlined.Videocam, contentDescription = null) },
                            modifier = Modifier.clickable {
                                onSelectStreamChoice(DualStreamDownloadChoice.PRIMARY_ONLY)
                            },
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            headlineContent = { Text("Secondary Camera (board / slides)", fontWeight = FontWeight.Medium) },
                            supportingContent = { Text("Video-only secondary feed") },
                            leadingContent = { Icon(Icons.AutoMirrored.Outlined.ViewSidebar, contentDescription = null) },
                            modifier = Modifier.clickable {
                                onSelectStreamChoice(DualStreamDownloadChoice.DUAL_ONLY)
                            },
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            headlineContent = { Text("Both Cameras (full dual-stream offline)", fontWeight = FontWeight.Medium) },
                            supportingContent = { Text("Enables instant camera switch & mini-overlay offline") },
                            leadingContent = { Icon(Icons.Outlined.Cameraswitch, contentDescription = null) },
                            modifier = Modifier.clickable {
                                onSelectStreamChoice(DualStreamDownloadChoice.BOTH)
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            is PendingDownloadPrompt.MeteredDataWarning -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SignalCellularAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            text = "You're on mobile data",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Text(
                        text = "Wi-Fi-only downloads are enabled in Settings. Would you like to download now using mobile data or wait until you connect to Wi-Fi?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onMeteredDataDecision(false) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Wait for Wi-Fi")
                        }
                        Button(
                            onClick = { onMeteredDataDecision(true) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Download anyway")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
