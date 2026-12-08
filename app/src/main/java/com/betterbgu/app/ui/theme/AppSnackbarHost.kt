package com.betterbgu.app.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ScaffoldDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pure inset rules for positioning snackbars cleanly above Samsung One UI's taskbar,
 * mandatory gesture zone, and soft keyboard (IME) without double-padding insets already
 * handled by a parent NavigationBar or Scaffold.
 */
object AppSnackbarInsetRules {
    fun computeExtraBottomPx(
        consumedBottomPx: Int,
        systemBarsBottomPx: Int,
        tappableBottomPx: Int,
        mandatoryGesturesBottomPx: Int,
        imeBottomPx: Int,
        scaffoldHandlesSystemBars: Boolean,
    ): Int {
        val systemBasePx = maxOf(systemBarsBottomPx, tappableBottomPx)
        val alreadyHandledPx = if (scaffoldHandlesSystemBars) {
            maxOf(consumedBottomPx, systemBasePx)
        } else {
            consumedBottomPx
        }
        val desiredBottomPx = maxOf(systemBasePx, mandatoryGesturesBottomPx, imeBottomPx)
        return (desiredBottomPx - alreadyHandledPx).coerceAtLeast(0)
    }
}

/**
 * Standard app-wide Scaffold contentWindowInsets that covers both standard system bars
 * and Samsung One UI's tappable taskbar / 3-button navigation bar.
 * When nested under a phone bottom NavigationBar with `consumeWindowInsets`, Scaffold
 * automatically excludes the consumed bottom inset so zero double-padding occurs.
 */
@Composable
fun appScaffoldContentWindowInsets(): WindowInsets =
    ScaffoldDefaults.contentWindowInsets.union(WindowInsets.tappableElement)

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
 * Upgraded Material 3 SnackbarHost supporting horizontal swipe-to-dismiss, rounded styling,
 * readable tablet max-width, and automatic clearance above One UI taskbar / gesture bar / IME.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    scaffoldHandlesSystemBars: Boolean = true,
) {
    val density = LocalDensity.current
    var consumedBottomPx by remember { mutableIntStateOf(0) }
    val systemBarsBottomPx = WindowInsets.systemBars.getBottom(density)
    val tappableBottomPx = WindowInsets.tappableElement.getBottom(density)
    val mandatoryGesturesBottomPx = WindowInsets.mandatorySystemGestures.getBottom(density)
    val imeBottomPx = WindowInsets.ime.getBottom(density)

    val extraBottomDp = with(density) {
        AppSnackbarInsetRules.computeExtraBottomPx(
            consumedBottomPx = consumedBottomPx,
            systemBarsBottomPx = systemBarsBottomPx,
            tappableBottomPx = tappableBottomPx,
            mandatoryGesturesBottomPx = mandatoryGesturesBottomPx,
            imeBottomPx = imeBottomPx,
            scaffoldHandlesSystemBars = scaffoldHandlesSystemBars,
        ).toDp()
    }

    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .onConsumedWindowInsetsChanged { consumed ->
                consumedBottomPx = consumed.getBottom(density)
            }
            .widthIn(max = 560.dp)
            .padding(bottom = extraBottomDp + 8.dp),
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
