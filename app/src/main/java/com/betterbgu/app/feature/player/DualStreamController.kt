package com.betterbgu.app.feature.player

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.util.Rational
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.betterbgu.app.core.error.AppError
import com.betterbgu.app.core.error.AppErrorKind
import com.betterbgu.app.core.error.AppErrorMapper
import com.betterbgu.app.core.error.ErrorSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.abs
import kotlin.math.max

enum class DualStreamLayoutMode {
    OVERLAY,
    SIDE_BY_SIDE,
}

data class PlaybackSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isTempSpeedActive: Boolean = false,
    val tempSpeedValue: Float = 2.0f,
    val audioBoostPercent: Int = 100,
    val hasDualStream: Boolean = false,
    val isDualActiveInMain: Boolean = false,
    val isMiniOverlayVisible: Boolean = false,
    val dualLayoutMode: DualStreamLayoutMode = DualStreamLayoutMode.OVERLAY,
    val splitRatio: Float = DEFAULT_SPLIT_RATIO,
    val selectedSubtitleLanguage: String? = null,
    val videoAspectRatio: Rational = Rational(16, 9),
    val playbackError: AppError? = null,
) {
    companion object {
        const val DEFAULT_SPLIT_RATIO = 0.68f
        const val MIN_SPLIT_RATIO = 0.35f
        const val MAX_SPLIT_RATIO = 0.80f
    }
}

/**
 * Manages the primary ExoPlayer (`#player-base`, owns audio, clock, speed, captions, progress)
 * and a lazily-instantiated muted secondary ExoPlayer (`#player-dual`) with ±150ms drift sync,
 * plus optional `LoudnessEnhancer` Audio Boost (100%-300%).
 */
@OptIn(UnstableApi::class)
class DualStreamController(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val onProgressTickForPersistence: (positionMs: Long, durationMs: Long) -> Unit,
    private val onPlaybackError: ((PlaybackException) -> Unit)? = null,
) {
    private val mediaSourceFactory: DefaultMediaSourceFactory by lazy {
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
        val dataSourceFactory = DefaultDataSource.Factory(context, okHttpFactory)
        DefaultMediaSourceFactory(dataSourceFactory)
    }

    val primaryPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private var _secondaryPlayer: ExoPlayer? = null
    val secondaryPlayer: ExoPlayer? get() = _secondaryPlayer

    private val _state = MutableStateFlow(PlaybackSnapshot())
    val state: StateFlow<PlaybackSnapshot> = _state.asStateFlow()

    private var dualUri: Uri? = null
    private var dualIsHls: Boolean = false
    private var baseSpeed: Float = 1.0f
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentAudioBoostPercent: Int = 100

    private var tickerJob: Job? = null
    private var lastPersistedMs: Long = 0L

    private val primaryListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            syncSecondaryState(forceSeek = false)
            if (!isPlaying) {
                persistProgressNow()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = primaryPlayer.duration.coerceAtLeast(0L),
                )
            }
            if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                syncSecondaryState(forceSeek = false)
            }
            if (playbackState == Player.STATE_ENDED) {
                persistProgressNow()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            syncSecondaryState(forceSeek = true)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _secondaryPlayer?.playbackParameters = playbackParameters
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            attachLoudnessEnhancer(audioSessionId)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _state.update {
                    it.copy(videoAspectRatio = clampPipAspectRatio(videoSize.width, videoSize.height))
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            persistProgressNow()
            _secondaryPlayer?.pause()
            onPlaybackError?.invoke(error)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = mapPlaybackError(error),
                )
            }
        }
    }

    fun clearPlaybackError() {
        _state.update { it.copy(playbackError = null) }
    }

    private fun mapPlaybackError(error: PlaybackException): AppError {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> AppError(
                kind = AppErrorKind.OFFLINE,
                message = "Lost connection while streaming the lecture. Check your network and try again.",
            )
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> AppError(
                kind = AppErrorKind.TIMEOUT,
                message = "Video stream timed out. Tap Retry to reload.",
            )
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                when {
                    code == 401 || code == 403 -> AppError(
                        kind = AppErrorKind.AUTH_EXPIRED,
                        message = "The video stream link expired or access was denied. Tap Retry to reload.",
                    )
                    code == 404 || code == 410 -> AppError(
                        kind = AppErrorKind.SERVER_ERROR,
                        message = "This lecture video could not be found on the server.",
                    )
                    code != null && code in 500..599 -> AppError(
                        kind = AppErrorKind.SERVER_ERROR,
                        message = "The video server is having trouble right now (HTTP $code). Try again shortly.",
                    )
                    else -> AppError(
                        kind = AppErrorKind.SERVER_ERROR,
                        message = "Video stream failed to load. Tap Retry to reload.",
                    )
                }
            }
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> AppError(
                kind = AppErrorKind.STORAGE_ERROR,
                message = "The offline video file could not be found on this device.",
                isRetryable = false,
            )
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            -> AppError(
                kind = AppErrorKind.MEDIA_UNSUPPORTED,
                message = "Could not play this lecture video format. Tap Retry to reload.",
            )
            else -> AppErrorMapper.from(
                throwable = error.cause ?: error,
                fallback = "Playback was interrupted. Tap Retry to reload.",
                source = ErrorSource.PLAYER,
            )
        }
    }

    init {
        primaryPlayer.addListener(primaryListener)
        startTickerLoop()
    }

    fun prepare(
        mediaSource: PlayerMediaSource,
        initialSeekMs: Long,
        defaultSpeed: Float,
        captionsDefault: Boolean,
        hideSpeakerNames: Boolean,
        audioBoostPercent: Int,
        defaultSideBySide: Boolean = false,
    ) {
        dualUri = mediaSource.dualUri
        dualIsHls = mediaSource.isHls && !mediaSource.isOfflineDual

        val subtitleConfigs = mediaSource.subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(sub.uri)
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(sub.srclang)
                .setLabel(sub.label)
                .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(mediaSource.primaryUri)
            .setSubtitleConfigurations(subtitleConfigs)
        if (mediaSource.isHls) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        baseSpeed = defaultSpeed.coerceIn(0.5f, 3.0f)
        mediaSourceFactory.setSubtitleParserFactory(SpeakerSubtitleFactory(hideSpeakerNames))
        primaryPlayer.setMediaItem(mediaItemBuilder.build())
        primaryPlayer.playbackParameters = PlaybackParameters(baseSpeed)

        val defaultSubLang = if (captionsDefault && mediaSource.subtitles.isNotEmpty()) {
            mediaSource.subtitles.firstOrNull { it.isDefault }?.srclang
                ?: mediaSource.subtitles.first().srclang
        } else {
            null
        }
        applySubtitlePreference(defaultSubLang)

        primaryPlayer.prepare()
        if (initialSeekMs > 0L) {
            primaryPlayer.seekTo(initialSeekMs)
        }
        primaryPlayer.playWhenReady = true

        setAudioBoost(audioBoostPercent)
        attachLoudnessEnhancer(primaryPlayer.audioSessionId)

        val hasDual = mediaSource.dualUri != null
        val initialLayoutMode = if (hasDual && defaultSideBySide) {
            ensureSecondaryPlayerCreated()
            DualStreamLayoutMode.SIDE_BY_SIDE
        } else {
            DualStreamLayoutMode.OVERLAY
        }

        _state.update {
            it.copy(
                playbackSpeed = baseSpeed,
                hasDualStream = hasDual,
                dualLayoutMode = initialLayoutMode,
                isMiniOverlayVisible = false,
                selectedSubtitleLanguage = defaultSubLang,
                audioBoostPercent = audioBoostPercent,
                playbackError = null,
            )
        }
        if (initialLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE) {
            syncSecondaryState(forceSeek = true)
        }
    }

    fun playPlayback() {
        if (primaryPlayer.playbackState == Player.STATE_ENDED) {
            primaryPlayer.seekTo(0L)
        }
        primaryPlayer.play()
    }

    fun togglePlayPause() {
        if (primaryPlayer.isPlaying) {
            primaryPlayer.pause()
        } else {
            playPlayback()
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = primaryPlayer.duration.coerceAtLeast(0L)
        val clamped = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        primaryPlayer.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
        syncSecondaryState(forceSeek = true)
    }

    fun seekBy(deltaMs: Long) {
        seekTo(primaryPlayer.currentPosition + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        baseSpeed = speed.coerceIn(0.5f, 3.0f)
        if (!_state.value.isTempSpeedActive) {
            primaryPlayer.playbackParameters = PlaybackParameters(baseSpeed)
            _secondaryPlayer?.playbackParameters = PlaybackParameters(baseSpeed)
        }
        _state.update { it.copy(playbackSpeed = baseSpeed) }
    }

    fun startTemporaryBoostSpeed() {
        val tempSpeed = max(baseSpeed, 2.0f)
        primaryPlayer.playbackParameters = PlaybackParameters(tempSpeed)
        _secondaryPlayer?.playbackParameters = PlaybackParameters(tempSpeed)
        _state.update { it.copy(isTempSpeedActive = true, tempSpeedValue = tempSpeed) }
    }

    fun endTemporaryBoostSpeed() {
        if (!_state.value.isTempSpeedActive) return
        primaryPlayer.playbackParameters = PlaybackParameters(baseSpeed)
        _secondaryPlayer?.playbackParameters = PlaybackParameters(baseSpeed)
        _state.update { it.copy(isTempSpeedActive = false) }
    }

    fun setAudioBoost(percent: Int) {
        currentAudioBoostPercent = percent.coerceIn(100, 300)
        applyLoudnessGain()
        _state.update { it.copy(audioBoostPercent = currentAudioBoostPercent) }
    }

    /**
     * Switches which stream fills the full screen (or main split pane) while keeping primary audio continuous.
     */
    fun toggleCameraSwap() {
        if (dualUri == null) return
        ensureSecondaryPlayerCreated()
        _state.update { it.copy(isDualActiveInMain = !it.isDualActiveInMain) }
        syncSecondaryState(forceSeek = true)
    }

    /**
     * Toggles between Tablet Side-by-Side split layout and Floating Overlay layout for dual streams.
     */
    fun toggleDualLayoutMode() {
        if (dualUri == null) return
        val nextMode = if (_state.value.dualLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE) {
            DualStreamLayoutMode.OVERLAY
        } else {
            DualStreamLayoutMode.SIDE_BY_SIDE
        }
        setDualLayoutMode(nextMode)
    }

    fun setDualLayoutMode(mode: DualStreamLayoutMode) {
        if (dualUri == null) return
        if (mode == DualStreamLayoutMode.SIDE_BY_SIDE) {
            ensureSecondaryPlayerCreated()
            _state.update {
                it.copy(
                    dualLayoutMode = DualStreamLayoutMode.SIDE_BY_SIDE,
                    isMiniOverlayVisible = false,
                )
            }
            syncSecondaryState(forceSeek = true)
        } else {
            ensureSecondaryPlayerCreated()
            _state.update {
                it.copy(
                    dualLayoutMode = DualStreamLayoutMode.OVERLAY,
                    isMiniOverlayVisible = true,
                )
            }
            syncSecondaryState(forceSeek = true)
        }
    }

    fun setSplitRatio(ratio: Float) {
        val clamped = ratio.coerceIn(
            PlaybackSnapshot.MIN_SPLIT_RATIO,
            PlaybackSnapshot.MAX_SPLIT_RATIO,
        )
        _state.update { it.copy(splitRatio = clamped) }
    }

    fun resetSplitRatio() {
        _state.update { it.copy(splitRatio = PlaybackSnapshot.DEFAULT_SPLIT_RATIO) }
    }

    /**
     * Shows or hides the draggable dual-stream corner mini-overlay.
     */
    fun toggleMiniOverlay() {
        if (dualUri == null) return
        val nextVisible = !_state.value.isMiniOverlayVisible
        if (nextVisible) {
            ensureSecondaryPlayerCreated()
        }
        _state.update {
            it.copy(
                dualLayoutMode = DualStreamLayoutMode.OVERLAY,
                isMiniOverlayVisible = nextVisible,
            )
        }
        syncSecondaryState(forceSeek = nextVisible)
    }

    fun hideMiniOverlay() {
        _state.update { it.copy(isMiniOverlayVisible = false) }
        pauseSecondaryIfUnused()
    }

    fun selectSubtitleLanguage(srclang: String?) {
        applySubtitlePreference(srclang)
        _state.update { it.copy(selectedSubtitleLanguage = srclang) }
    }

    fun toggleCaptions(availableLanguages: List<String>): Boolean {
        val current = _state.value.selectedSubtitleLanguage
        return if (current != null) {
            selectSubtitleLanguage(null)
            false
        } else {
            val first = availableLanguages.firstOrNull() ?: return false
            selectSubtitleLanguage(first)
            true
        }
    }

    private fun applySubtitlePreference(srclang: String?) {
        val builder = primaryPlayer.trackSelectionParameters.buildUpon()
        if (srclang == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setPreferredTextLanguage(srclang)
            // Also apply explicit track override if tracks are already loaded
            val matchingGroup = primaryPlayer.currentTracks.groups.firstOrNull { group ->
                group.type == C.TRACK_TYPE_TEXT &&
                    (0 until group.length).any { idx ->
                        group.getTrackFormat(idx).language.equals(srclang, ignoreCase = true)
                    }
            }
            if (matchingGroup != null) {
                val trackIndex = (0 until matchingGroup.length).first { idx ->
                    matchingGroup.getTrackFormat(idx).language.equals(srclang, ignoreCase = true)
                }
                builder.setOverrideForType(TrackSelectionOverride(matchingGroup.mediaTrackGroup, trackIndex))
            }
        }
        primaryPlayer.trackSelectionParameters = builder.build()
    }

    private fun ensureSecondaryPlayerCreated() {
        if (_secondaryPlayer != null) return
        val uri = dualUri ?: return

        val secondary = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                volume = 0f
                val itemBuilder = MediaItem.Builder().setUri(uri)
                if (dualIsHls) {
                    itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                }
                setMediaItem(itemBuilder.build())
                playbackParameters = primaryPlayer.playbackParameters
                prepare()
                seekTo(primaryPlayer.currentPosition.coerceAtLeast(0L))
                playWhenReady = primaryPlayer.isPlaying
            }
        _secondaryPlayer = secondary
    }

    private fun pauseSecondaryIfUnused() {
        val st = _state.value
        val splitActive = st.hasDualStream && st.dualLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE
        if (!st.isDualActiveInMain && !st.isMiniOverlayVisible && !splitActive) {
            _secondaryPlayer?.playWhenReady = false
        }
    }

    /**
     * Keeps secondary ExoPlayer synchronized within ±150ms of primary whenever secondary is visible.
     */
    private fun syncSecondaryState(forceSeek: Boolean) {
        val secondary = _secondaryPlayer ?: return
        val st = _state.value
        val splitActive = st.hasDualStream && st.dualLayoutMode == DualStreamLayoutMode.SIDE_BY_SIDE
        val secondaryVisible = st.isDualActiveInMain || st.isMiniOverlayVisible || splitActive
        if (!secondaryVisible) {
            secondary.playWhenReady = false
            return
        }

        val primaryPos = primaryPlayer.currentPosition.coerceAtLeast(0L)
        val drift = abs(secondary.currentPosition - primaryPos)
        if (forceSeek || drift > DRIFT_TOLERANCE_MS) {
            secondary.seekTo(primaryPos)
        }
        if (secondary.playbackParameters != primaryPlayer.playbackParameters) {
            secondary.playbackParameters = primaryPlayer.playbackParameters
        }
        secondary.volume = 0f
        secondary.playWhenReady = primaryPlayer.isPlaying
    }

    private fun startTickerLoop() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var tickCount = 0
            while (isActive) {
                val pos = primaryPlayer.currentPosition.coerceAtLeast(0L)
                val buffered = primaryPlayer.bufferedPosition.coerceAtLeast(0L)
                val dur = primaryPlayer.duration.coerceAtLeast(0L)
                _state.update {
                    it.copy(
                        positionMs = pos,
                        bufferedPositionMs = buffered,
                        durationMs = dur,
                    )
                }

                // Every 1s (4 * 250ms): check dual-stream drift correction
                if (tickCount % 4 == 0) {
                    syncSecondaryState(forceSeek = false)
                }

                // Every 5s while playing: persist watch progress to Room
                val now = System.currentTimeMillis()
                if (primaryPlayer.isPlaying && dur > 0L && (now - lastPersistedMs >= 5_000L)) {
                    lastPersistedMs = now
                    onProgressTickForPersistence(pos, dur)
                }

                tickCount++
                delay(250L)
            }
        }
    }

    fun persistProgressNow() {
        val pos = primaryPlayer.currentPosition.coerceAtLeast(0L)
        val dur = primaryPlayer.duration.coerceAtLeast(0L)
        if (dur > 0L) {
            lastPersistedMs = System.currentTimeMillis()
            onProgressTickForPersistence(pos, dur)
        }
    }

    private fun attachLoudnessEnhancer(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        releaseLoudnessEnhancer()
        runCatching {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
            applyLoudnessGain()
        }
    }

    private fun applyLoudnessGain() {
        val enhancer = loudnessEnhancer ?: return
        runCatching {
            if (currentAudioBoostPercent <= 100) {
                enhancer.setTargetGain(0)
                enhancer.enabled = false
            } else {
                // Linearly map 101%..300% -> up to 1500 mB
                val gainMb = ((currentAudioBoostPercent - 100) * MAX_LOUDNESS_GAIN_MB) / 200
                enhancer.setTargetGain(gainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB))
                enhancer.enabled = true
            }
        }
    }

    private fun releaseLoudnessEnhancer() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
    }

    fun pausePlayback() {
        persistProgressNow()
        primaryPlayer.playWhenReady = false
        _secondaryPlayer?.playWhenReady = false
    }

    fun release() {
        tickerJob?.cancel()
        persistProgressNow()
        releaseLoudnessEnhancer()
        primaryPlayer.removeListener(primaryListener)
        primaryPlayer.release()
        _secondaryPlayer?.release()
        _secondaryPlayer = null
    }

    companion object {
        private const val DRIFT_TOLERANCE_MS = 150L
        private const val MAX_LOUDNESS_GAIN_MB = 1500

        /**
         * Clamps video aspect ratio to Android PiP allowed bounds `[0.418, 2.39]`.
         */
        fun clampPipAspectRatio(width: Int, height: Int): Rational {
            if (width <= 0 || height <= 0) return Rational(16, 9)
            val ratio = width.toFloat() / height.toFloat()
            return when {
                ratio < 0.42f -> Rational(42, 100)
                ratio > 2.38f -> Rational(238, 100)
                else -> Rational(width, height)
            }
        }
    }
}
