package com.betterbgu.app.e2e.harness

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import org.robolectric.Shadows

/**
 * Deterministic Compose UI wait helpers for Robolectric E2E tests.
 *
 * Unlike bare `waitForIdle()`, these pump the Android main looper inside `waitUntil`
 * so asynchronous `Dispatchers.IO` Room/OkHttp updates settle cleanly even while an
 * indeterminate progress indicator is animating.
 */
fun ComposeTestRule.waitUntilCondition(
    timeoutMs: Long = 8_000L,
    condition: () -> Boolean,
) {
    waitUntil(timeoutMillis = timeoutMs) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
}

fun ComposeTestRule.waitUntilNodeExists(
    matcher: SemanticsMatcher,
    useUnmergedTree: Boolean = false,
    timeoutMs: Long = 8_000L,
): SemanticsNodeInteraction {
    waitUntilCondition(timeoutMs = timeoutMs) {
        onAllNodes(matcher, useUnmergedTree = useUnmergedTree)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .isNotEmpty()
    }
    return onAllNodes(matcher, useUnmergedTree = useUnmergedTree)[0]
}

fun ComposeTestRule.waitUntilNodeDoesNotExist(
    matcher: SemanticsMatcher,
    useUnmergedTree: Boolean = false,
    timeoutMs: Long = 8_000L,
) {
    waitUntilCondition(timeoutMs = timeoutMs) {
        onAllNodes(matcher, useUnmergedTree = useUnmergedTree)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .isEmpty()
    }
}

fun ComposeTestRule.waitUntilText(
    text: String,
    substring: Boolean = false,
    ignoreCase: Boolean = false,
    useUnmergedTree: Boolean = false,
    timeoutMs: Long = 8_000L,
): SemanticsNodeInteraction = waitUntilNodeExists(
    matcher = hasText(text, substring = substring, ignoreCase = ignoreCase),
    useUnmergedTree = useUnmergedTree,
    timeoutMs = timeoutMs,
)

fun ComposeTestRule.waitUntilTextGone(
    text: String,
    substring: Boolean = false,
    ignoreCase: Boolean = false,
    useUnmergedTree: Boolean = false,
    timeoutMs: Long = 8_000L,
) = waitUntilNodeDoesNotExist(
    matcher = hasText(text, substring = substring, ignoreCase = ignoreCase),
    useUnmergedTree = useUnmergedTree,
    timeoutMs = timeoutMs,
)

fun ComposeTestRule.waitUntilContentDescription(
    label: String,
    substring: Boolean = false,
    ignoreCase: Boolean = false,
    useUnmergedTree: Boolean = false,
    timeoutMs: Long = 8_000L,
): SemanticsNodeInteraction = waitUntilNodeExists(
    matcher = hasContentDescription(label, substring = substring, ignoreCase = ignoreCase),
    useUnmergedTree = useUnmergedTree,
    timeoutMs = timeoutMs,
)

/**
 * Clicks a [LinkAnnotation.Url] span matching [urlSubstring] inside a Compose `Text` node
 * using its real laid-out character bounding box.
 */
fun SemanticsNodeInteraction.performLinkClick(urlSubstring: String) {
    val node = fetchSemanticsNode("Expected text node containing link '$urlSubstring'")
    val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
    val annotated = texts.firstOrNull { text ->
        text.getLinkAnnotations(0, text.length).any { range ->
            (range.item as? LinkAnnotation.Url)?.url?.contains(urlSubstring) == true
        }
    } ?: error("No LinkAnnotation.Url containing '$urlSubstring' found in node texts: $texts")

    val match = annotated.getLinkAnnotations(0, annotated.length).first { range ->
        (range.item as? LinkAnnotation.Url)?.url?.contains(urlSubstring) == true
    }

    val layoutResults = mutableListOf<TextLayoutResult>()
    val getLayoutAction = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
    val gotLayout = getLayoutAction?.invoke(layoutResults) == true && layoutResults.isNotEmpty()
    if (gotLayout) {
        val charIndex = ((match.start + match.end) / 2).coerceIn(match.start, (match.end - 1).coerceAtLeast(match.start))
        val targetOffset = layoutResults.first().getBoundingBox(charIndex).center
        performTouchInput { click(targetOffset) }
    } else {
        val link = match.item as LinkAnnotation.Url
        link.linkInteractionListener?.onClick(link)
            ?: error("Link '$urlSubstring' has neither layout result nor linkInteractionListener")
    }
}

