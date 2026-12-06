package com.betterbgu.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Structured snackbar payload supporting optional 1-tap actions (e.g., "Undo").
 * Unique [id] guarantees consecutive identical messages still re-trigger LaunchedEffect.
 */
data class AppSnackbarEvent(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val id: Long = System.nanoTime(),
)

/**
 * Upgraded Material 3 SnackbarHost supporting horizontal swipe-to-dismiss and rounded styling.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { snackbarData ->
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { target ->
                if (target != SwipeToDismissBoxValue.Settled) {
                    snackbarData.dismiss()
                    true
                } else {
                    false
                }
            },
        )
        LaunchedEffect(snackbarData) {
            if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
        }
        SwipeToDismissBox(
            state = dismissState,
            backgroundContent = {},
        ) {
            Snackbar(
                snackbarData = snackbarData,
                shape = RoundedCornerShape(14.dp),
            )
        }
    }
}

/**
 * Shows a snackbar immediately by dismissing any active one first (never queues).
 * - Info-only snackbars auto-dismiss cleanly after ~2.2 seconds.
 * - Actionable snackbars (e.g., "Undo") stay for standard ~4s (`SnackbarDuration.Short`)
 *   and invoke [onAction] if the user taps the action button.
 */
suspend fun SnackbarHostState.showReplacingSnackbar(
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    currentSnackbarData?.dismiss()
    if (actionLabel == null) {
        coroutineScope {
            val autoDismissJob = launch {
                delay(2_200L)
                currentSnackbarData?.dismiss()
            }
            try {
                showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short,
                )
            } finally {
                autoDismissJob.cancel()
            }
        }
    } else {
        val result = showSnackbar(
            message = message,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            onAction?.invoke()
        }
    }
}

suspend fun SnackbarHostState.showReplacingSnackbar(event: AppSnackbarEvent) {
    showReplacingSnackbar(
        message = event.message,
        actionLabel = event.actionLabel,
        onAction = event.onAction,
    )
}
