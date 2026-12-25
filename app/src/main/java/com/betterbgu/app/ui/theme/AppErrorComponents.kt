package com.betterbgu.app.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorTone

internal fun errorIconFor(kind: AppErrorKind): ImageVector = when (kind) {
    AppErrorKind.OFFLINE -> Icons.Outlined.CloudOff
    AppErrorKind.TIMEOUT,
    AppErrorKind.RATE_LIMITED,
    -> Icons.Outlined.Schedule
    AppErrorKind.AUTH_EXPIRED,
    AppErrorKind.INVALID_CREDENTIALS,
    AppErrorKind.TLS_ERROR,
    -> Icons.Outlined.Lock
    else -> Icons.Outlined.ErrorOutline
}

internal fun defaultErrorTitle(kind: AppErrorKind): String = when (kind) {
    AppErrorKind.OFFLINE -> "You're offline"
    AppErrorKind.TIMEOUT -> "Connection timed out"
    AppErrorKind.RATE_LIMITED -> "Temporarily rate-limited"
    AppErrorKind.AUTH_EXPIRED,
    AppErrorKind.INVALID_CREDENTIALS,
    -> "Sign-in required"
    AppErrorKind.TLS_ERROR -> "Connection isn't secure"
    AppErrorKind.MEDIA_UNSUPPORTED -> "Unavailable for download"
    AppErrorKind.DOWNLOAD_INTERRUPTED -> "Download interrupted"
    else -> "Couldn't load content"
}

/**
 * Shared inline banner used when cached content is still on screen and a refresh or action failed.
 * Enforces `StudyCardShape`, `BidiText`, 48dp dismiss tap target, and high-contrast action colors.
 */
@Composable
fun AppErrorBanner(
    error: AppError,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    dismissContentDescription: String = "Dismiss",
) {
    AppErrorBanner(
        message = error.message,
        modifier = modifier,
        tone = error.tone,
        kind = error.kind,
        onRetry = if (error.isRetryable) onRetry else null,
        retryLabel = retryLabel,
        actionLabel = actionLabel,
        onAction = onAction,
        onDismiss = onDismiss,
        dismissContentDescription = dismissContentDescription,
    )
}

@Composable
fun AppErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: AppErrorTone = AppErrorTone.ERROR,
    kind: AppErrorKind = AppErrorKind.UNKNOWN,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    dismissContentDescription: String = "Dismiss",
) {
    val isWarning = tone == AppErrorTone.WARNING
    val containerColor = if (isWarning) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isWarning) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    val iconColor = if (isWarning) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    val hasActions = onRetry != null || (!actionLabel.isNullOrBlank() && onAction != null)

    Surface(
        shape = StudyCardShape,
        color = containerColor,
        border = if (isWarning) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        } else {
            null
        },
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 14.dp,
                    end = if (onDismiss != null) 4.dp else 14.dp,
                    top = if (onDismiss != null) 6.dp else 12.dp,
                    bottom = if (hasActions) 6.dp else if (onDismiss != null) 6.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = errorIconFor(kind),
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(20.dp),
                )
                BidiText(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp),
                )
                if (onDismiss != null) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = dismissContentDescription,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (hasActions) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp, end = if (onDismiss != null) 10.dp else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onRetry != null) {
                        TextButton(
                            onClick = onRetry,
                            colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = retryLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (!actionLabel.isNullOrBlank() && onAction != null) {
                        OutlinedButton(
                            onClick = onAction,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
                            border = BorderStroke(1.dp, contentColor.copy(alpha = 0.45f)),
                        ) {
                            Text(text = actionLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Centered full-area error state used when a list or detail screen has no cached content
 * and loading failed—replacing confusing double "banner + empty state" layouts.
 */
@Composable
fun AppErrorState(
    error: AppError,
    modifier: Modifier = Modifier,
    title: String = defaultErrorTitle(error.kind),
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    AppErrorState(
        message = error.message,
        modifier = modifier,
        kind = error.kind,
        title = title,
        onRetry = if (error.isRetryable) onRetry else null,
        retryLabel = retryLabel,
        secondaryActionLabel = secondaryActionLabel,
        onSecondaryAction = onSecondaryAction,
    )
}

@Composable
fun AppErrorState(
    message: String,
    modifier: Modifier = Modifier,
    kind: AppErrorKind = AppErrorKind.UNKNOWN,
    title: String = defaultErrorTitle(kind),
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Retry",
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val isCalmKind = kind == AppErrorKind.OFFLINE || kind == AppErrorKind.TIMEOUT || kind == AppErrorKind.RATE_LIMITED
    val badgeBg = if (isCalmKind) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val badgeFg = if (isCalmKind) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = badgeBg,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = errorIconFor(kind),
                        contentDescription = null,
                        tint = badgeFg,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            BidiText(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onRetry != null || (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    if (onRetry != null) {
                        Button(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(retryLabel)
                        }
                    }
                    if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                        OutlinedButton(onClick = onSecondaryAction) {
                            Text(secondaryActionLabel)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact animated inline error container for authentication forms, Gezer ID onboarding,
 * settings dialogs, and modal sheets. Always renders via `BidiText`.
 */
@Composable
fun InlineFormError(
    message: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = !message.isNullOrBlank()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
                BidiText(
                    text = message.orEmpty(),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
