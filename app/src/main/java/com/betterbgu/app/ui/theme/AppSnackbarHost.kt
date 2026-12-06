package com.betterbgu.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Structured snackbar payload supporting optional 1-tap actions (e.g., "Undo").
 * Unique [id] guarantees consecutive identical messages still re-trigger [AppSnackbarEffect].
 */
data class AppSnackbarEvent(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val id: Long = System.nanoTime(),
)

private class AppSnackbarVisuals(
    override val message: String,
    override val actionLabel: String?,
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
) : SnackbarVisuals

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
        key(snackbarData) {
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
}

/**
 * Safely displays a one-shot [message] in [hostState] using a composition-scoped coroutine so
 * calling [onConsumed] immediately does NOT cancel the running snackbar when the state resets to null.
 */
@Composable
fun AppSnackbarEffect(
    message: String?,
    onConsumed: () -> Unit,
    hostState: SnackbarHostState,
) {
    val scope = rememberCoroutineScope()
    val latestOnConsumed by rememberUpdatedState(onConsumed)
    LaunchedEffect(message) {
        if (!message.isNullOrBlank()) {
            latestOnConsumed()
            scope.launch {
                hostState.showReplacingSnackbar(message)
            }
        }
    }
}

/**
 * Safely displays a one-shot [AppSnackbarEvent] (including optional Undo actions) in [hostState]
 * using a composition-scoped coroutine so consuming the event immediately never cancels the snackbar.
 */
@Composable
fun AppSnackbarEffect(
    event: AppSnackbarEvent?,
    onConsumed: () -> Unit,
    hostState: SnackbarHostState,
) {
    val scope = rememberCoroutineScope()
    val latestOnConsumed by rememberUpdatedState(onConsumed)
    LaunchedEffect(event?.id) {
        if (event != null) {
            latestOnConsumed()
            scope.launch {
                hostState.showReplacingSnackbar(event)
            }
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
    val visuals = AppSnackbarVisuals(
        message = message,
        actionLabel = actionLabel,
        duration = SnackbarDuration.Short,
    )
    if (actionLabel == null) {
        coroutineScope {
            val autoDismissJob = launch {
                delay(2_200L)
                val active = currentSnackbarData
                if (active != null && active.visuals === visuals) {
                    active.dismiss()
                }
            }
            try {
                showSnackbar(visuals)
            } finally {
                autoDismissJob.cancel()
            }
        }
    } else {
        val result = showSnackbar(visuals)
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
