package com.betterbgu.app.feature.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.PlayerView
import com.betterbgu.app.BetterBguApplication
import com.betterbgu.app.R
import com.betterbgu.app.ui.theme.AdaptiveLayoutRules
import com.betterbgu.app.ui.theme.BetterBguTheme
import com.betterbgu.app.ui.theme.BidiText
import com.betterbgu.app.ui.theme.defaultErrorTitle
import com.betterbgu.app.ui.theme.errorIconFor
import com.betterbgu.app.ui.theme.showReplacingSnackbar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity() {

    private lateinit var dualStreamController: DualStreamController
    private lateinit var audioManager: AudioManager
    private var isInPipModeState by mutableStateOf(false)
    private var preparedMediaKey: String? = null
    private var keyboardOsdText by mutableStateOf<String?>(null)
    private var keyboardOsdToken by mutableLongStateOf(0L)
    private var currentCanUseSideBySide: Boolean = false
    private var isTranscriptSearchFocused: Boolean = false

    private val viewModel: PlayerViewModel by viewModels {
        val appContainer = (application as BetterBguApplication).appContainer
        PlayerViewModel.Factory(
            lectureId = intent.getLongExtra(EXTRA_LECTURE_ID, -1L),
            courseId = intent.getLongExtra(EXTRA_COURSE_ID, -1L),
            initialTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            initialCourseName = intent.getStringExtra(EXTRA_COURSE_NAME).orEmpty(),
            initialIsDual = intent.getBooleanExtra(EXTRA_IS_DUAL, false),
            initialViewUrl = intent.getStringExtra(EXTRA_VIEW_URL),
            repository = appContainer.repository,
            downloadCoordinator = appContainer.downloadCoordinator,
            settingsRepository = appContainer.settingsRepository,
            transcriptLoader = TranscriptLoader(
                moodleHttpClient = appContainer.httpClient,
                externalHttpClient = appContainer.externalImageHttpClient,
                isSameMoodleOrigin = appContainer.mobileClient::isSameMoodleOrigin,
            ),
        )
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            when (intent.getIntExtra(EXTRA_PIP_CONTROL_TYPE, -1)) {
                PIP_CONTROL_REWIND -> dualStreamController.seekBy(-10_000L)
                PIP_CONTROL_PLAY_PAUSE -> dualStreamController.togglePlayPause()
                PIP_CONTROL_FORWARD -> dualStreamController.seekBy(10_000L)
            }
            updatePipParams()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val appContainer = (application as BetterBguApplication).appContainer

        dualStreamController = DualStreamController(
            context = this,
            httpClient = appContainer.httpClient,
            scope = lifecycleScope,
            onProgressTickForPersistence = { positionMs, durationMs ->
                viewModel.saveWatchProgress(positionMs, durationMs)
            },
            onPlaybackError = { playbackErr ->
                lifecycleScope.launch {
                    appContainer.apiErrorLogger.record(
                        endpoint = "player/exoplayer",
                        httpStatus = null,
                        errorCode = playbackErr.errorCodeName,
                        errorMessage = playbackErr.message ?: playbackErr.errorCodeName,
                        requestSummary = "lectureId=${intent.getLongExtra(EXTRA_LECTURE_ID, -1L)}",
                    )
                }
            },
        )

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val playbackState by dualStreamController.state.collectAsStateWithLifecycle()

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = maxWidth.value.toInt()
                val heightDp = maxHeight.value.toInt()
                val isLandscape = widthDp > heightDp
                val canUseSideBySide = AdaptiveLayoutRules.shouldDefaultSplitVideoPlayer(
                    widthDp = widthDp,
                    isLandscape = isLandscape,
                )
                currentCanUseSideBySide = canUseSideBySide

                LaunchedEffect(uiState.mediaSource) {
                    val source = uiState.mediaSource ?: return@LaunchedEffect
                    val key = "${source.primaryUri}|${source.dualUri}"
                    if (preparedMediaKey != key) {
                        preparedMediaKey = key
                        dualStreamController.prepare(
                            mediaSource = source,
                            initialSeekMs = uiState.initialSeekPositionMs,
                            defaultSpeed = uiState.defaultSpeed,
                            captionsDefault = uiState.captionsDefault,
                            hideSpeakerNames = uiState.hideSpeakerNames,
                            audioBoostPercent = uiState.audioBoostPercent,
                            defaultSideBySide = canUseSideBySide,
                        )
                    }
                }

                LaunchedEffect(playbackState.isPlaying, playbackState.videoAspectRatio) {
                    updatePipParams(
                        isPlaying = playbackState.isPlaying,
                        aspectRatio = playbackState.videoAspectRatio,
                    )
                }

                BetterBguTheme(forceDark = true) {
                    PlayerScreenContent(
                        uiState = uiState,
                        snapshot = playbackState,
                        isInPipMode = isInPipModeState,
                        canUseSideBySide = canUseSideBySide,
                        keyboardOsdText = keyboardOsdText,
                        keyboardOsdToken = keyboardOsdToken,
                        onClearKeyboardOsd = { keyboardOsdText = null },
                        dualStreamController = dualStreamController,
                        onRetry = {
                            preparedMediaKey = null
                            dualStreamController.clearPlaybackError()
                            viewModel.retry()
                        },
                        onBack = { finish() },
                        onRestartFromZero = {
                            dualStreamController.seekTo(0L)
                            viewModel.dismissResumedBanner()
                        },
                        onDismissResumedBanner = viewModel::dismissResumedBanner,
                        onAudioBoostChange = { boost ->
                            dualStreamController.setAudioBoost(boost)
                            viewModel.updateAudioBoostSetting(boost)
                        },
                        onSaveDefaultSpeed = { speed ->
                            viewModel.saveDefaultSpeed(speed)
                        },
                        onEnterPip = { enterPipIfSupported() },
                        onToggleOrientation = { toggleScreenOrientation() },
                        onToggleTranscript = {
                            viewModel.toggleTranscript(
                                preferredLanguage = dualStreamController.state.value.selectedSubtitleLanguage,
                            )
                        },
                        onCloseTranscript = viewModel::closeTranscript,
                        onRetryTranscript = viewModel::retryTranscript,
                        onSelectTranscriptTrack = viewModel::selectTranscriptTrack,
                        onTranscriptSearchChange = viewModel::setTranscriptSearchQuery,
                        onStepTranscriptMatch = { delta ->
                            viewModel.stepTranscriptMatch(delta)?.let { targetMs ->
                                dualStreamController.seekTo(targetMs)
                            }
                        },
                        onTranscriptCueClick = { index, cue ->
                            viewModel.onTranscriptCueSelected(index)
                            dualStreamController.seekTo(cue.startMs)
                        },
                        onTranscriptSearchFocusChange = { focused ->
                            isTranscriptSearchFocused = focused
                        },
                        getBrightness = { currentWindowBrightness() },
                        setBrightness = { value -> setWindowBrightness(value) },
                        getVolumeFraction = { currentVolumeFraction() },
                        setVolumeFraction = { fraction -> setMusicVolumeFraction(fraction) },
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !isInPipModeState) {
            val action = PlayerKeyboardShortcuts.mapKeyCode(
                keyCode = event.keyCode,
                isCtrlPressed = event.isCtrlPressed,
                isAltPressed = event.isAltPressed,
                isMetaPressed = event.isMetaPressed,
            )
            val allowWhileSearchFocused = action == PlayerShortcutAction.FocusTranscriptSearch ||
                action == PlayerShortcutAction.ExitPlayer
            if (action != null && (!isTranscriptSearchFocused || allowWhileSearchFocused)) {
                if (handleKeyboardShortcut(action)) {
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleKeyboardShortcut(action: PlayerShortcutAction): Boolean {
        if (viewModel.uiState.value.mediaSource == null) return false
        val snap = dualStreamController.state.value
        when (action) {
            PlayerShortcutAction.TogglePlayPause -> {
                val willPlay = !snap.isPlaying
                dualStreamController.togglePlayPause()
                showKeyboardOsd(if (willPlay) "Playing" else "Paused")
            }

            is PlayerShortcutAction.SeekSeconds -> {
                dualStreamController.seekBy(action.deltaSeconds * 1000L)
                val prefix = if (action.deltaSeconds > 0) "+" else ""
                showKeyboardOsd("${prefix}${action.deltaSeconds}s")
            }

            is PlayerShortcutAction.StepSpeed -> {
                val next = PlayerSpeedPresets.stepSpeed(snap.playbackSpeed, action.deltaSpeed)
                dualStreamController.setPlaybackSpeed(next)
                showKeyboardOsd(String.format(Locale.US, "%.2gx", next))
            }

            PlayerShortcutAction.ToggleCaptions -> {
                val langs = viewModel.uiState.value.mediaSource?.subtitles?.map { it.srclang }.orEmpty()
                if (langs.isEmpty()) {
                    showKeyboardOsd("No captions available")
                } else {
                    val enabled = dualStreamController.toggleCaptions(langs)
                    showKeyboardOsd(if (enabled) "Captions: ON" else "Captions: OFF")
                }
            }

            PlayerShortcutAction.ToggleTranscript -> {
                val hasSubtitles = viewModel.uiState.value.mediaSource?.subtitles.orEmpty().isNotEmpty()
                if (!hasSubtitles) {
                    showKeyboardOsd("No transcript available")
                } else {
                    val willOpen = !viewModel.uiState.value.transcript.isOpen
                    viewModel.toggleTranscript(preferredLanguage = snap.selectedSubtitleLanguage)
                    showKeyboardOsd(if (willOpen) "Transcript: ON" else "Transcript: OFF")
                }
            }

            PlayerShortcutAction.FocusTranscriptSearch -> {
                val hasSubtitles = viewModel.uiState.value.mediaSource?.subtitles.orEmpty().isNotEmpty()
                if (!hasSubtitles) {
                    showKeyboardOsd("No transcript available")
                } else {
                    viewModel.openTranscript(
                        preferredLanguage = snap.selectedSubtitleLanguage,
                        focusSearch = true,
                    )
                }
            }

            PlayerShortcutAction.SwapDualCamera -> {
                if (!snap.hasDualStream) return false
                dualStreamController.toggleCameraSwap()
                showKeyboardOsd(if (!snap.isDualActiveInMain) "Main: Cam 2" else "Main: Cam 1")
            }

            PlayerShortcutAction.ToggleDualLayout -> {
                if (!snap.hasDualStream) return false
                if (currentCanUseSideBySide) {
                    val nextSplit = snap.dualLayoutMode != DualStreamLayoutMode.SIDE_BY_SIDE
                    dualStreamController.toggleDualLayoutMode()
                    showKeyboardOsd(if (nextSplit) "Split View" else "Floating Overlay")
                } else {
                    dualStreamController.toggleMiniOverlay()
                    showKeyboardOsd(if (!snap.isMiniOverlayVisible) "Overlay: ON" else "Overlay: OFF")
                }
            }

            PlayerShortcutAction.ToggleOrientation -> {
                toggleScreenOrientation()
                showKeyboardOsd("Rotated screen")
            }

            PlayerShortcutAction.ExitPlayer -> {
                if (viewModel.uiState.value.transcript.isOpen) {
                    viewModel.closeTranscript()
                } else {
                    finish()
                }
            }
        }
        return true
    }

    private fun showKeyboardOsd(label: String) {
        keyboardOsdText = label
        keyboardOsdToken++
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Fallback auto-PiP for API 26-30 when leaving while playing
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && dualStreamController.state.value.isPlaying) {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            hideSystemBars()
        }
    }

    override fun onPause() {
        super.onPause()
        dualStreamController.persistProgressNow()
        if (!isInPictureInPictureMode) {
            dualStreamController.pausePlayback()
        }
    }

    override fun onStop() {
        super.onStop()
        dualStreamController.pausePlayback()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        dualStreamController.release()
        super.onDestroy()
    }

    private fun enterPipIfSupported() {
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return
        }
        val state = dualStreamController.state.value
        val params = buildPipParams(state.isPlaying, state.videoAspectRatio)
        runCatching { enterPictureInPictureMode(params) }
    }

    private fun updatePipParams(
        isPlaying: Boolean = dualStreamController.state.value.isPlaying,
        aspectRatio: Rational = dualStreamController.state.value.videoAspectRatio,
    ) {
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return
        }
        runCatching {
            setPictureInPictureParams(buildPipParams(isPlaying, aspectRatio))
        }
    }

    private fun buildPipParams(isPlaying: Boolean, aspectRatio: Rational): PictureInPictureParams {
        val actions = listOf(
            createPipAction(
                iconRes = R.drawable.ic_pip_replay_10,
                title = "Back 10s",
                controlType = PIP_CONTROL_REWIND,
                requestCode = 101,
            ),
            createPipAction(
                iconRes = if (isPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play,
                title = if (isPlaying) "Pause" else "Play",
                controlType = PIP_CONTROL_PLAY_PAUSE,
                requestCode = 102,
            ),
            createPipAction(
                iconRes = R.drawable.ic_pip_forward_10,
                title = "Forward 10s",
                controlType = PIP_CONTROL_FORWARD,
                requestCode = 103,
            ),
        )

        return PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
            .setActions(actions)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(isPlaying)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun createPipAction(
        iconRes: Int,
        title: String,
        controlType: Int,
        requestCode: Int,
    ): RemoteAction {
        val intent = Intent(ACTION_PIP_CONTROL)
            .setPackage(packageName)
            .putExtra(EXTRA_PIP_CONTROL_TYPE, controlType)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pendingIntent)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun toggleScreenOrientation() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun currentWindowBrightness(): Float {
        val attr = window.attributes.screenBrightness
        return if (attr in 0.01f..1.0f) attr else 0.5f
    }

    private fun setWindowBrightness(brightness: Float) {
        val params = window.attributes
        params.screenBrightness = brightness.coerceIn(0.01f, 1.0f)
        window.attributes = params
    }

    private fun currentVolumeFraction(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    private fun setMusicVolumeFraction(fraction: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (fraction.coerceIn(0f, 1f) * max).roundToInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    companion object {
        private const val EXTRA_LECTURE_ID = "extra_lecture_id"
        private const val EXTRA_COURSE_ID = "extra_course_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_COURSE_NAME = "extra_course_name"
        private const val EXTRA_IS_DUAL = "extra_is_dual"
        private const val EXTRA_VIEW_URL = "extra_view_url"

        private const val ACTION_PIP_CONTROL = "com.betterbgu.app.PIP_CONTROL"
        private const val EXTRA_PIP_CONTROL_TYPE = "pip_control_type"
        private const val PIP_CONTROL_REWIND = 1
        private const val PIP_CONTROL_PLAY_PAUSE = 2
        private const val PIP_CONTROL_FORWARD = 3

        fun createIntent(
            context: Context,
            lectureId: Long,
            courseId: Long,
            title: String,
            courseName: String,
            isDualStream: Boolean,
            viewUrl: String? = null,
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_LECTURE_ID, lectureId)
                putExtra(EXTRA_COURSE_ID, courseId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_COURSE_NAME, courseName)
                putExtra(EXTRA_IS_DUAL, isDualStream)
                putExtra(EXTRA_VIEW_URL, viewUrl)
            }
        }
    }
}

@Composable
private fun PlayerScreenContent(
    uiState: PlayerUiState,
    snapshot: PlaybackSnapshot,
    isInPipMode: Boolean,
    canUseSideBySide: Boolean,
    keyboardOsdText: String?,
    keyboardOsdToken: Long,
    onClearKeyboardOsd: () -> Unit,
    dualStreamController: DualStreamController,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onRestartFromZero: () -> Unit,
    onDismissResumedBanner: () -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSaveDefaultSpeed: (Float) -> Unit,
    onEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onToggleTranscript: () -> Unit,
    onCloseTranscript: () -> Unit,
    onRetryTranscript: () -> Unit,
    onSelectTranscriptTrack: (String) -> Unit,
    onTranscriptSearchChange: (String) -> Unit,
    onStepTranscriptMatch: (Int) -> Unit,
    onTranscriptCueClick: (Int, TranscriptCue) -> Unit,
    onTranscriptSearchFocusChange: (Boolean) -> Unit,
    getBrightness: () -> Float,
    setBrightness: (Float) -> Unit,
    getVolumeFraction: () -> Float,
    setVolumeFraction: (Float) -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var isOverlayModalOpen by remember { mutableStateOf(false) }
    var interactionToken by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val showTranscript = uiState.transcript.isOpen && !isInPipMode && uiState.mediaSource != null

    BackHandler(enabled = showTranscript) {
        onCloseTranscript()
    }

    // Auto-hide controls after 3.5s while playing (paused while a modal/panel is open)
    LaunchedEffect(controlsVisible, isOverlayModalOpen, interactionToken, snapshot.isPlaying) {
        if (controlsVisible && !isOverlayModalOpen && snapshot.isPlaying) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    // Auto-clear keyboard OSD feedback pill after ~1.2s
    LaunchedEffect(keyboardOsdToken) {
        if (keyboardOsdText != null) {
            delay(1_200L)
            onClearKeyboardOsd()
        }
    }

    // Transient "Resumed from MM:SS · Restart" snackbar
    LaunchedEffect(uiState.resumedBannerMs) {
        val resumedMs = uiState.resumedBannerMs ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "Resumed from ${formatDurationMs(resumedMs)}",
            actionLabel = "Restart",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            onRestartFromZero()
        } else {
            onDismissResumedBanner()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val transcriptPanelMode = TranscriptLayoutRules.resolvePanelMode(
            widthDp = maxWidth.value.toInt(),
            heightDp = maxHeight.value.toInt(),
        )

        val activeError = uiState.error ?: snapshot.playbackError

        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Text(
                        text = "Loading lecture stream...",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            activeError != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 380.dp)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = errorIconFor(activeError.kind),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Text(
                        text = defaultErrorTitle(activeError.kind),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    BidiText(
                        text = activeError.message,
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        OutlinedButton(onClick = onBack) {
                            Text("Go Back", color = Color.White)
                        }
                        if (activeError.isRetryable) {
                            Button(onClick = onRetry) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Retry",
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            uiState.mediaSource != null -> {
                val mediaSource = uiState.mediaSource
                val mainPlayer = if (snapshot.isDualActiveInMain && dualStreamController.secondaryPlayer != null) {
                    dualStreamController.secondaryPlayer!!
                } else {
                    dualStreamController.primaryPlayer
                }
                val overlayPlayer = if (snapshot.isDualActiveInMain) {
                    dualStreamController.primaryPlayer
                } else {
                    dualStreamController.secondaryPlayer
                }
                val isSideBySideActive = snapshot.hasDualStream &&
                    canUseSideBySide &&
                    snapshot.dualLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE &&
                    !isInPipMode &&
                    overlayPlayer != null

                // Keep PlayerView instances intact when toggling the transcript panel open/closed,
                // while reading live recomposed values through rememberUpdatedState.
                val latestUiState by rememberUpdatedState(uiState)
                val latestMediaSource by rememberUpdatedState(mediaSource)
                val latestSnapshot by rememberUpdatedState(snapshot)
                val latestMainPlayer by rememberUpdatedState(mainPlayer)
                val latestOverlayPlayer by rememberUpdatedState(overlayPlayer)
                val latestIsSideBySide by rememberUpdatedState(isSideBySideActive)
                val latestIsInPip by rememberUpdatedState(isInPipMode)
                val latestCanUseSideBySide by rememberUpdatedState(canUseSideBySide)
                val latestShowTranscript by rememberUpdatedState(showTranscript)
                val latestTranscriptPanelMode by rememberUpdatedState(transcriptPanelMode)

                val videoPane = remember {
                    movableContentOf<Modifier> { paneModifier ->
                        val curUiState = latestUiState
                        val curMediaSource = latestMediaSource
                        val curSnapshot = latestSnapshot
                        val curMainPlayer = latestMainPlayer
                        val curOverlayPlayer = latestOverlayPlayer
                        val curSideBySide = latestIsSideBySide
                        val curInPip = latestIsInPip
                        val curCanSideBySide = latestCanUseSideBySide
                        val curShowTranscript = latestShowTranscript
                        val curTranscriptPanelMode = latestTranscriptPanelMode

                        BoxWithConstraints(modifier = paneModifier.background(Color.Black)) {
                            val paneWidthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)

                            if (curSideBySide && curOverlayPlayer != null) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    AndroidView(
                                        factory = { ctx ->
                                            PlayerView(ctx).apply {
                                                useController = false
                                                keepScreenOn = true
                                                player = curMainPlayer
                                            }
                                        },
                                        update = { view ->
                                            if (view.player !== curMainPlayer) {
                                                view.player = curMainPlayer
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(curSnapshot.splitRatio)
                                            .fillMaxHeight(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(Color.White.copy(alpha = 0.22f)),
                                    )
                                    AndroidView(
                                        factory = { ctx ->
                                            PlayerView(ctx).apply {
                                                useController = false
                                                keepScreenOn = true
                                                player = curOverlayPlayer
                                            }
                                        },
                                        update = { view ->
                                            if (view.player !== curOverlayPlayer) {
                                                view.player = curOverlayPlayer
                                            }
                                        },
                                        modifier = Modifier
                                            .weight((1f - curSnapshot.splitRatio).coerceAtLeast(0.15f))
                                            .fillMaxHeight(),
                                    )
                                }
                            } else {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = false
                                            keepScreenOn = true
                                            player = curMainPlayer
                                        }
                                    },
                                    update = { view ->
                                        if (view.player !== curMainPlayer) {
                                            view.player = curMainPlayer
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (!curInPip) {
                                PlayerGestureLayer(
                                    isTempSpeedActive = curSnapshot.isTempSpeedActive,
                                    tempSpeedValue = curSnapshot.tempSpeedValue,
                                    onSingleTap = {
                                        controlsVisible = !controlsVisible
                                        interactionToken++
                                    },
                                    onDoubleTapSeek = { deltaSeconds ->
                                        dualStreamController.seekBy(deltaSeconds * 1000L)
                                    },
                                    onCenterDoubleTap = {
                                        dualStreamController.togglePlayPause()
                                    },
                                    onStartTempSpeed = {
                                        dualStreamController.startTemporaryBoostSpeed()
                                    },
                                    onEndTempSpeed = {
                                        dualStreamController.endTemporaryBoostSpeed()
                                    },
                                    getCurrentBrightness = getBrightness,
                                    onBrightnessChange = setBrightness,
                                    getCurrentVolumeFraction = getVolumeFraction,
                                    onVolumeChange = setVolumeFraction,
                                )

                                // Draggable split divider handle overlaid on top of the seam
                                if (curSideBySide) {
                                    val handleWidthDp = 24.dp
                                    val handleWidthPx = with(LocalDensity.current) { handleWidthDp.toPx() }
                                    val seamX = (paneWidthPx * curSnapshot.splitRatio - handleWidthPx / 2f).roundToInt()

                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(seamX, 0) }
                                            .width(handleWidthDp)
                                            .fillMaxHeight()
                                            .pointerInput(paneWidthPx) {
                                                detectHorizontalDragGestures { change, dragAmount ->
                                                    change.consume()
                                                    val currentRatio = dualStreamController.state.value.splitRatio
                                                    dualStreamController.setSplitRatio(currentRatio + dragAmount / paneWidthPx)
                                                }
                                            }
                                            .pointerInput(Unit) {
                                                detectTapGestures(
                                                    onDoubleTap = { dualStreamController.resetSplitRatio() },
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(5.dp)
                                                .height(52.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(
                                                    if (controlsVisible) {
                                                        Color.White.copy(alpha = 0.85f)
                                                    } else {
                                                        Color.White.copy(alpha = 0.30f)
                                                    },
                                                ),
                                        )
                                    }
                                }

                                PlayerControlsOverlay(
                                    visible = controlsVisible,
                                    title = curMediaSource.title,
                                    courseName = curMediaSource.courseName,
                                    snapshot = curSnapshot,
                                    defaultSpeed = curUiState.defaultSpeed,
                                    subtitles = curMediaSource.subtitles,
                                    onBackClick = onBack,
                                    onPlayPauseClick = { dualStreamController.togglePlayPause() },
                                    onSeekBySeconds = { sec -> dualStreamController.seekBy(sec * 1000L) },
                                    onSeekToMs = { ms -> dualStreamController.seekTo(ms) },
                                    onSpeedSelected = { speed -> dualStreamController.setPlaybackSpeed(speed) },
                                    onSaveDefaultSpeed = onSaveDefaultSpeed,
                                    onAudioBoostChange = onAudioBoostChange,
                                    onSubtitleSelected = { lang -> dualStreamController.selectSubtitleLanguage(lang) },
                                    onToggleDualCamera = { dualStreamController.toggleCameraSwap() },
                                    onToggleMiniOverlay = { dualStreamController.toggleMiniOverlay() },
                                    onEnterPipClick = onEnterPip,
                                    onToggleOrientationClick = onToggleOrientation,
                                    onOverlayModalVisibilityChange = { open -> isOverlayModalOpen = open },
                                    onAnyInteraction = { interactionToken++ },
                                    canUseSideBySide = curCanSideBySide,
                                    onToggleDualLayout = { dualStreamController.toggleDualLayoutMode() },
                                    isTranscriptOpen = curShowTranscript,
                                    activeTranscriptPanelMode = if (curShowTranscript) {
                                        curTranscriptPanelMode
                                    } else {
                                        null
                                    },
                                    onToggleTranscript = onToggleTranscript,
                                    transcriptMatchTimestampsMs = if (curShowTranscript) {
                                        curUiState.transcript.matchTimestampsMs
                                    } else {
                                        emptyList()
                                    },
                                )

                                if (!curSideBySide && curSnapshot.isMiniOverlayVisible && curOverlayPlayer != null) {
                                    DraggableDualOverlay(
                                        player = curOverlayPlayer,
                                        onSwapClick = { dualStreamController.toggleCameraSwap() },
                                        onCloseClick = { dualStreamController.hideMiniOverlay() },
                                    )
                                }
                            }
                        }
                    }
                }

                val onCopyCue: (TranscriptCue) -> Unit = { cue ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val formatted = TranscriptParser.formatCopyText(cue)
                    cm?.setPrimaryClip(ClipData.newPlainText("Lecture quote", formatted))
                    scope.launch {
                        snackbarHostState.showReplacingSnackbar(
                            "Copied quote at ${TranscriptParser.formatTimestampMs(cue.startMs)}",
                        )
                    }
                }

                if (!showTranscript) {
                    videoPane(Modifier.fillMaxSize())
                } else {
                    when (transcriptPanelMode) {
                        TranscriptPanelMode.BOTTOM_SHEET -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                videoPane(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f),
                                )
                                PlayerTranscriptPanel(
                                    transcript = uiState.transcript,
                                    subtitles = mediaSource.subtitles,
                                    currentPositionMs = snapshot.positionMs,
                                    panelMode = transcriptPanelMode,
                                    onClose = onCloseTranscript,
                                    onRetry = onRetryTranscript,
                                    onSelectTrack = onSelectTranscriptTrack,
                                    onSearchQueryChange = onTranscriptSearchChange,
                                    onStepMatch = onStepTranscriptMatch,
                                    onCueClick = onTranscriptCueClick,
                                    onCopyCue = onCopyCue,
                                    onSearchFocusChange = onTranscriptSearchFocusChange,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                )
                            }
                        }

                        TranscriptPanelMode.COMPACT_SIDE_DRAWER -> {
                            Row(modifier = Modifier.fillMaxSize()) {
                                videoPane(
                                    Modifier
                                        .weight(TranscriptLayoutRules.COMPACT_VIDEO_WEIGHT)
                                        .fillMaxHeight(),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.12f)),
                                )
                                PlayerTranscriptPanel(
                                    transcript = uiState.transcript,
                                    subtitles = mediaSource.subtitles,
                                    currentPositionMs = snapshot.positionMs,
                                    panelMode = transcriptPanelMode,
                                    onClose = onCloseTranscript,
                                    onRetry = onRetryTranscript,
                                    onSelectTrack = onSelectTranscriptTrack,
                                    onSearchQueryChange = onTranscriptSearchChange,
                                    onStepMatch = onStepTranscriptMatch,
                                    onCueClick = onTranscriptCueClick,
                                    onCopyCue = onCopyCue,
                                    onSearchFocusChange = onTranscriptSearchFocusChange,
                                    modifier = Modifier
                                        .weight(TranscriptLayoutRules.COMPACT_DRAWER_WEIGHT)
                                        .fillMaxHeight(),
                                )
                            }
                        }

                        TranscriptPanelMode.EXPANDED_SIDE_PANEL -> {
                            Row(modifier = Modifier.fillMaxSize()) {
                                videoPane(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.12f)),
                                )
                                PlayerTranscriptPanel(
                                    transcript = uiState.transcript,
                                    subtitles = mediaSource.subtitles,
                                    currentPositionMs = snapshot.positionMs,
                                    panelMode = transcriptPanelMode,
                                    onClose = onCloseTranscript,
                                    onRetry = onRetryTranscript,
                                    onSelectTrack = onSelectTranscriptTrack,
                                    onSearchQueryChange = onTranscriptSearchChange,
                                    onStepMatch = onStepTranscriptMatch,
                                    onCueClick = onTranscriptCueClick,
                                    onCopyCue = onCopyCue,
                                    onSearchFocusChange = onTranscriptSearchFocusChange,
                                    modifier = Modifier
                                        .width(TranscriptLayoutRules.TABLET_PANEL_WIDTH_DP.dp)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    }
                }

                if (!isInPipMode) {
                    // Transient keyboard shortcut OSD pill
                    AnimatedVisibility(
                        visible = !keyboardOsdText.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 64.dp),
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = keyboardOsdText.orEmpty(),
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }

                    com.betterbgu.app.ui.theme.AppSnackbarHost(
                        hostState = snackbarHostState,
                        scaffoldHandlesSystemBars = false,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 72.dp),
                    )
                }
            }
        }
    }
}
