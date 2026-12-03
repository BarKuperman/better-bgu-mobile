package com.betterbgu.app.feature.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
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
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.betterbgu.app.ui.theme.BetterBguTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity() {

    private lateinit var dualStreamController: DualStreamController
    private lateinit var audioManager: AudioManager
    private var isInPipModeState by mutableStateOf(false)
    private var preparedMediaKey: String? = null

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
                        audioBoostPercent = uiState.audioBoostPercent,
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
                    dualStreamController = dualStreamController,
                    onRetry = viewModel::retry,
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
                    getBrightness = { currentWindowBrightness() },
                    setBrightness = { value -> setWindowBrightness(value) },
                    getVolumeFraction = { currentVolumeFraction() },
                    setVolumeFraction = { fraction -> setMusicVolumeFraction(fraction) },
                )
            }
        }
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
    dualStreamController: DualStreamController,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onRestartFromZero: () -> Unit,
    onDismissResumedBanner: () -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSaveDefaultSpeed: (Float) -> Unit,
    onEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    getBrightness: () -> Float,
    setBrightness: (Float) -> Unit,
    getVolumeFraction: () -> Float,
    setVolumeFraction: (Float) -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var isOverlayModalOpen by remember { mutableStateOf(false) }
    var interactionToken by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Auto-hide controls after 3.5s while playing (paused while a modal/panel is open)
    LaunchedEffect(controlsVisible, isOverlayModalOpen, interactionToken, snapshot.isPlaying) {
        if (controlsVisible && !isOverlayModalOpen && snapshot.isPlaying) {
            delay(3_500L)
            controlsVisible = false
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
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

            !uiState.errorMessage.isNullOrBlank() -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = uiState.errorMessage,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }

            uiState.mediaSource != null -> {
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

                // Fullscreen video surface
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            keepScreenOn = true
                            player = mainPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== mainPlayer) {
                            view.player = mainPlayer
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                if (!isInPipMode) {
                    PlayerGestureLayer(
                        isTempSpeedActive = snapshot.isTempSpeedActive,
                        tempSpeedValue = snapshot.tempSpeedValue,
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

                    PlayerControlsOverlay(
                        visible = controlsVisible,
                        title = uiState.mediaSource.title,
                        courseName = uiState.mediaSource.courseName,
                        snapshot = snapshot,
                        defaultSpeed = uiState.defaultSpeed,
                        subtitles = uiState.mediaSource.subtitles,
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
                    )

                    if (snapshot.isMiniOverlayVisible && overlayPlayer != null) {
                        DraggableDualOverlay(
                            player = overlayPlayer,
                            onSwapClick = { dualStreamController.toggleCameraSwap() },
                            onCloseClick = { dualStreamController.hideMiniOverlay() },
                        )
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 72.dp),
                    )
                }
            }
        }
    }
}
