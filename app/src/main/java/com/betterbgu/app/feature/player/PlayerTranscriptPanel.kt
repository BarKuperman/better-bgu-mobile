package com.betterbgu.app.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.defaultErrorTitle
import com.betterbgu.app.ui.theme.errorIconFor
import kotlinx.coroutines.launch
import java.util.Locale

private val TranscriptSheetBg = Color(0xFF15171B)
private val TranscriptSearchBarBg = Color(0xFF111317)
private val TranscriptInputBg = Color(0xFF1E2128)
private val TranscriptHighlightBg = Color(0x5CF47B20)
private val TranscriptHighlightFg = Color(0xFFFFE4CC)
private val TranscriptLiveGreen = Color(0xFF34D399)

@Composable
internal fun PlayerTranscriptPanel(
    transcript: TranscriptUiState,
    subtitles: List<PlayerSubtitleOption>,
    currentPositionMs: Long,
    panelMode: TranscriptPanelMode,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onSelectTrack: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onStepMatch: (Int) -> Unit,
    onCueClick: (Int, TranscriptCue) -> Unit,
    onCopyCue: (TranscriptCue) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }
    var autoFollow by remember { mutableStateOf(true) }
    var trackMenuExpanded by remember { mutableStateOf(false) }

    val activeCueIdx = remember(transcript.cues, currentPositionMs) {
        TranscriptParser.activeCueIndex(transcript.cues, currentPositionMs)
    }

    val selectedMatchCueIdx = remember(transcript.matchingIndices, transcript.activeMatchPosition) {
        transcript.matchingIndices.getOrNull(transcript.activeMatchPosition) ?: -1
    }

    // Pause auto-follow as soon as the user manually drags the transcript list
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                autoFollow = false
            }
        }
    }

    // Smoothly follow active cue while auto-follow is enabled and no search filter jump is overriding
    LaunchedEffect(activeCueIdx, autoFollow, transcript.cues.size) {
        if (autoFollow && activeCueIdx in transcript.cues.indices) {
            val target = (activeCueIdx - 1).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    // Scroll to the active search match when user steps through matches or types a query
    LaunchedEffect(selectedMatchCueIdx, transcript.searchQuery) {
        if (transcript.searchQuery.isNotBlank() && selectedMatchCueIdx in transcript.cues.indices) {
            autoFollow = false
            val target = (selectedMatchCueIdx - 1).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    // Focus search input when triggered via Ctrl+F keyboard shortcut
    LaunchedEffect(transcript.focusSearchToken) {
        if (transcript.focusSearchToken > 0L) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val selectedTrack = remember(subtitles, transcript.selectedTrackId) {
        subtitles.firstOrNull { it.id == transcript.selectedTrackId }
            ?: subtitles.firstOrNull { it.isDefault }
            ?: subtitles.firstOrNull()
    }

    val shape = if (panelMode == TranscriptPanelMode.BOTTOM_SHEET) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    } else {
        RoundedCornerShape(0.dp)
    }

    val sidePanelCutoutInsets = WindowInsets.displayCutout.only(
        WindowInsetsSides.End + WindowInsetsSides.Vertical,
    )

    Surface(
        color = TranscriptSheetBg,
        contentColor = Color.White,
        shape = shape,
        modifier = modifier
            .then(
                if (panelMode == TranscriptPanelMode.BOTTOM_SHEET) {
                    Modifier.navigationBarsPadding().imePadding()
                } else {
                    Modifier.imePadding()
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (panelMode != TranscriptPanelMode.BOTTOM_SHEET) {
                        Modifier.windowInsetsPadding(sidePanelCutoutInsets)
                    } else {
                        Modifier
                    },
                ),
        ) {
            if (panelMode == TranscriptPanelMode.BOTTOM_SHEET) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f)),
                    )
                }
            }

            // Header bar: Title + Track switcher + Live/Sync pill + Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 14.dp,
                        end = 8.dp,
                        top = if (panelMode == TranscriptPanelMode.BOTTOM_SHEET) 4.dp else 10.dp,
                        bottom = 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Transcript",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (selectedTrack != null) {
                        Box {
                            val badgeLabel = selectedTrack.srclang
                                .ifBlank { selectedTrack.label }
                                .uppercase(Locale.US)
                                .take(6)
                            Surface(
                                color = Color.White.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .then(
                                        if (subtitles.size > 1) {
                                            Modifier.clickable(role = Role.Button) {
                                                trackMenuExpanded = true
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                Text(
                                    text = if (subtitles.size > 1) "$badgeLabel ▾" else badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = trackMenuExpanded,
                                onDismissRequest = { trackMenuExpanded = false },
                            ) {
                                subtitles.forEach { track ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = track.label.ifBlank { track.srclang.uppercase(Locale.US) },
                                                fontWeight = if (track.id == selectedTrack.id) {
                                                    FontWeight.SemiBold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                            )
                                        },
                                        onClick = {
                                            trackMenuExpanded = false
                                            onSelectTrack(track.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (transcript.cues.isNotEmpty()) {
                        if (autoFollow) {
                            Text(
                                text = "● Live",
                                style = MaterialTheme.typography.labelSmall,
                                color = TranscriptLiveGreen,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        } else {
                            Surface(
                                onClick = {
                                    autoFollow = true
                                    if (activeCueIdx in transcript.cues.indices) {
                                        scope.launch {
                                            listState.animateScrollToItem((activeCueIdx - 1).coerceAtLeast(0))
                                        }
                                    }
                                },
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = "Sync",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    if (panelMode == TranscriptPanelMode.EXPANDED_SIDE_PANEL) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "T",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close transcript",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

            // Search bar & match stepper
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TranscriptSearchBarBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Surface(
                    color = TranscriptInputBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val matchCounter = when {
                        transcript.searchQuery.isNotBlank() && transcript.matchingIndices.isNotEmpty() ->
                            "${transcript.activeMatchPosition + 1} / ${transcript.matchingIndices.size}"
                        transcript.searchQuery.isNotBlank() -> "0 matches"
                        transcript.cues.isNotEmpty() -> "${transcript.cues.size} lines"
                        else -> ""
                    }
                    val compactTwoRowSearch = panelMode == TranscriptPanelMode.COMPACT_SIDE_DRAWER &&
                        transcript.searchQuery.isNotEmpty()

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(16.dp),
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (transcript.searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search transcript...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.45f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = transcript.searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.merge(
                                        TextStyle(
                                            color = Color.White,
                                            textDirection = TextDirection.Content,
                                        ),
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { onStepMatch(1) },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(searchFocusRequester)
                                        .onFocusChanged { state -> onSearchFocusChange(state.isFocused) },
                                )
                            }

                            if (!compactTwoRowSearch) {
                                if (matchCounter.isNotEmpty()) {
                                    Text(
                                        text = matchCounter,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color.White.copy(alpha = 0.65f),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (transcript.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onStepMatch(-1) },
                                        enabled = transcript.matchingIndices.isNotEmpty(),
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowUp,
                                            contentDescription = "Previous match",
                                            tint = Color.White.copy(
                                                alpha = if (transcript.matchingIndices.isNotEmpty()) 0.85f else 0.3f,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onStepMatch(1) },
                                        enabled = transcript.matchingIndices.isNotEmpty(),
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "Next match",
                                            tint = Color.White.copy(
                                                alpha = if (transcript.matchingIndices.isNotEmpty()) 0.85f else 0.3f,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onSearchQueryChange("") },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Clear,
                                            contentDescription = "Clear transcript search",
                                            tint = Color.White.copy(alpha = 0.65f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear transcript search",
                                        tint = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        if (compactTwoRowSearch) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = matchCounter,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color.White.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onStepMatch(-1) },
                                        enabled = transcript.matchingIndices.isNotEmpty(),
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowUp,
                                            contentDescription = "Previous match",
                                            tint = Color.White.copy(
                                                alpha = if (transcript.matchingIndices.isNotEmpty()) 0.85f else 0.3f,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onStepMatch(1) },
                                        enabled = transcript.matchingIndices.isNotEmpty(),
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "Next match",
                                            tint = Color.White.copy(
                                                alpha = if (transcript.matchingIndices.isNotEmpty()) 0.85f else 0.3f,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Transcript body (Loading / Error / Empty / Scrollable Cues)
            when {
                transcript.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = "Loading transcript...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                    }
                }

                transcript.error != null -> {
                    val err = transcript.error
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = errorIconFor(err.kind),
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = defaultErrorTitle(err.kind),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            BidiText(
                                text = err.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                            )
                            if (err.isRetryable) {
                                Button(onClick = onRetry) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                transcript.cues.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No transcript text found in this caption track.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                else -> {
                    val matchIndexSet = remember(transcript.matchingIndices) {
                        transcript.matchingIndices.toHashSet()
                    }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = transcript.cues,
                            key = { _, cue -> cue.id },
                        ) { index, cue ->
                            val isActive = index == activeCueIdx
                            val isSelectedMatch = index == selectedMatchCueIdx
                            val isMatch = index in matchIndexSet
                            TranscriptCueRow(
                                cue = cue,
                                searchQuery = transcript.searchQuery,
                                isActive = isActive,
                                isSelectedMatch = isSelectedMatch,
                                isMatch = isMatch,
                                onClick = {
                                    autoFollow = true
                                    onCueClick(index, cue)
                                },
                                onCopy = { onCopyCue(cue) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptCueRow(
    cue: TranscriptCue,
    searchQuery: String,
    isActive: Boolean,
    isSelectedMatch: Boolean,
    isMatch: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val containerColor = when {
        isActive -> primary.copy(alpha = 0.16f)
        isSelectedMatch -> Color.White.copy(alpha = 0.10f)
        isMatch -> Color.White.copy(alpha = 0.05f)
        else -> Color.Transparent
    }
    val border = when {
        isActive -> BorderStroke(1.dp, primary.copy(alpha = 0.45f))
        isSelectedMatch -> BorderStroke(1.dp, primary.copy(alpha = 0.40f))
        isMatch -> BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        else -> null
    }

    val annotatedText = remember(cue.text, searchQuery) {
        buildHighlightedCueText(cue.text, searchQuery)
    }

    Surface(
        onClick = onClick,
        color = containerColor,
        border = border,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = if (isActive) primary else Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.padding(top = 1.dp),
            ) {
                Text(
                    text = TranscriptParser.formatTimestampMs(cue.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimary else primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }

            BidiText(
                text = annotatedText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isActive) Color.White else Color.White.copy(alpha = 0.86f),
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
            )

            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy quote at ${TranscriptParser.formatTimestampMs(cue.startMs)}",
                    tint = Color.White.copy(alpha = 0.48f),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

private fun buildHighlightedCueText(text: String, query: String): AnnotatedString {
    val ranges = TranscriptParser.findHighlightRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (range in ranges) {
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            if (start < end) {
                addStyle(
                    style = SpanStyle(
                        background = TranscriptHighlightBg,
                        color = TranscriptHighlightFg,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    start = start,
                    end = end,
                )
            }
        }
    }
}
