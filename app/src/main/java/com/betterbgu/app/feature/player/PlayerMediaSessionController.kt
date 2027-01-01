package com.betterbgu.app.feature.player

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import kotlin.math.abs

enum class MediaSessionPlaybackStatus {
    NONE,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR,
}

enum class MediaButtonCommand {
    PLAY,
    PAUSE,
    TOGGLE_PLAY_PAUSE,
    SKIP_FORWARD,
    SKIP_BACKWARD,
    STOP,
}

/**
 * Pure-JVM media-button and playback-state rules for [PlayerMediaSessionController].
 */
object PlayerMediaSessionRules {
    const val SKIP_STEP_SECONDS = 10
    const val SKIP_STEP_MS = SKIP_STEP_SECONDS * 1000L
    const val POSITION_SYNC_DRIFT_MS = 1_500L

    fun mapMediaKeyCode(keyCode: Int): MediaButtonCommand? = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> MediaButtonCommand.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> MediaButtonCommand.PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_HEADSETHOOK -> MediaButtonCommand.TOGGLE_PLAY_PAUSE

        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> MediaButtonCommand.SKIP_FORWARD

        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> MediaButtonCommand.SKIP_BACKWARD

        KeyEvent.KEYCODE_MEDIA_STOP -> MediaButtonCommand.STOP
        else -> null
    }

    fun resolvePlaybackStatus(
        hasMedia: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean,
        hasError: Boolean,
    ): MediaSessionPlaybackStatus = when {
        !hasMedia -> MediaSessionPlaybackStatus.NONE
        hasError -> MediaSessionPlaybackStatus.ERROR
        isBuffering -> MediaSessionPlaybackStatus.BUFFERING
        isPlaying -> MediaSessionPlaybackStatus.PLAYING
        else -> MediaSessionPlaybackStatus.PAUSED
    }

    fun shouldPublishPlaybackState(
        previousStatus: MediaSessionPlaybackStatus?,
        nextStatus: MediaSessionPlaybackStatus,
        previousSpeed: Float,
        nextSpeed: Float,
        previousPositionMs: Long,
        nextPositionMs: Long,
        elapsedSinceLastPublishMs: Long,
    ): Boolean {
        if (previousStatus == null || previousStatus != nextStatus) return true
        if (abs(previousSpeed - nextSpeed) > 0.01f) return true
        val expectedPositionMs = if (nextStatus == MediaSessionPlaybackStatus.PLAYING) {
            previousPositionMs + (elapsedSinceLastPublishMs * nextSpeed).toLong()
        } else {
            previousPositionMs
        }
        return abs(nextPositionMs - expectedPositionMs) > POSITION_SYNC_DRIFT_MS
    }
}

/**
 * Owns the platform [MediaSession] for [PlayerActivity] so Bluetooth earbuds (AVRCP single-tap
 * play/pause, double-tap next -> +10s, triple-tap previous -> -10s), wired headsets, and system
 * media controllers reliably drive lecture playback (including while in PiP).
 */
internal class PlayerMediaSessionController(
    context: Context,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onSeekByMs: (Long) -> Unit,
    private val onSeekToMs: (Long) -> Unit,
) {
    val session: MediaSession = MediaSession(context, SESSION_TAG)

    private var lastStatus: MediaSessionPlaybackStatus? = null
    private var lastSpeed: Float = 1.0f
    private var lastPositionMs: Long = 0L
    private var lastPublishElapsedRealtimeMs: Long = 0L
    private var lastMetadataKey: String? = null
    private var isReleased: Boolean = false

    private val callback = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event = IntentCompat.getParcelableExtra(
                mediaButtonIntent,
                Intent.EXTRA_KEY_EVENT,
                KeyEvent::class.java,
            )
            if (event != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                    KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> {
                        onSeekByMs(PlayerMediaSessionRules.SKIP_STEP_MS)
                        return true
                    }

                    KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                    KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> {
                        onSeekByMs(-PlayerMediaSessionRules.SKIP_STEP_MS)
                        return true
                    }
                }
            }
            // Let platform MediaSession.Callback handle PLAY/PAUSE/NEXT/PREVIOUS/FF/REWIND
            // and its built-in double-tap detector for HEADSETHOOK / MEDIA_PLAY_PAUSE.
            return super.onMediaButtonEvent(mediaButtonIntent)
        }

        override fun onPlay() {
            onPlay.invoke()
        }

        override fun onPause() {
            onPause.invoke()
        }

        override fun onStop() {
            onPause.invoke()
        }

        override fun onSkipToNext() {
            onSeekByMs(PlayerMediaSessionRules.SKIP_STEP_MS)
        }

        override fun onSkipToPrevious() {
            onSeekByMs(-PlayerMediaSessionRules.SKIP_STEP_MS)
        }

        override fun onFastForward() {
            onSeekByMs(PlayerMediaSessionRules.SKIP_STEP_MS)
        }

        override fun onRewind() {
            onSeekByMs(-PlayerMediaSessionRules.SKIP_STEP_MS)
        }

        override fun onSeekTo(pos: Long) {
            onSeekToMs(pos)
        }
    }

    init {
        session.setCallback(callback)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(SUPPORTED_ACTIONS)
                .setState(PlaybackState.STATE_NONE, 0L, 1.0f)
                .build(),
        )
    }

    fun setActive(active: Boolean) {
        if (isReleased) return
        if (session.isActive != active) {
            session.isActive = active
        }
    }

    fun updateMetadata(
        title: String,
        courseName: String,
        durationMs: Long,
    ) {
        if (isReleased) return
        val safeDuration = durationMs.coerceAtLeast(0L)
        val key = "$title|$courseName|$safeDuration"
        if (key == lastMetadataKey) return
        lastMetadataKey = key

        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
        if (courseName.isNotBlank()) {
            builder.putString(MediaMetadata.METADATA_KEY_ARTIST, courseName)
            builder.putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, courseName)
        }
        if (safeDuration > 0L) {
            builder.putLong(MediaMetadata.METADATA_KEY_DURATION, safeDuration)
        }
        session.setMetadata(builder.build())
    }

    fun updatePlaybackState(
        hasMedia: Boolean,
        snapshot: PlaybackSnapshot,
    ) {
        if (isReleased) return
        val status = PlayerMediaSessionRules.resolvePlaybackStatus(
            hasMedia = hasMedia,
            isPlaying = snapshot.isPlaying,
            isBuffering = snapshot.isBuffering,
            hasError = snapshot.playbackError != null,
        )
        val effectiveSpeed = if (snapshot.isTempSpeedActive) {
            snapshot.tempSpeedValue
        } else {
            snapshot.playbackSpeed
        }
        val stateSpeed = if (status == MediaSessionPlaybackStatus.PLAYING) effectiveSpeed else 0f
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val elapsed = (nowElapsedMs - lastPublishElapsedRealtimeMs).coerceAtLeast(0L)

        if (!PlayerMediaSessionRules.shouldPublishPlaybackState(
                previousStatus = lastStatus,
                nextStatus = status,
                previousSpeed = lastSpeed,
                nextSpeed = stateSpeed,
                previousPositionMs = lastPositionMs,
                nextPositionMs = snapshot.positionMs,
                elapsedSinceLastPublishMs = elapsed,
            )
        ) {
            return
        }

        lastStatus = status
        lastSpeed = stateSpeed
        lastPositionMs = snapshot.positionMs
        lastPublishElapsedRealtimeMs = nowElapsedMs

        val platformState = when (status) {
            MediaSessionPlaybackStatus.NONE -> PlaybackState.STATE_NONE
            MediaSessionPlaybackStatus.BUFFERING -> PlaybackState.STATE_BUFFERING
            MediaSessionPlaybackStatus.PLAYING -> PlaybackState.STATE_PLAYING
            MediaSessionPlaybackStatus.PAUSED -> PlaybackState.STATE_PAUSED
            MediaSessionPlaybackStatus.ERROR -> PlaybackState.STATE_ERROR
        }

        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(SUPPORTED_ACTIONS)
                .setState(platformState, snapshot.positionMs, stateSpeed, nowElapsedMs)
                .setBufferedPosition(snapshot.bufferedPositionMs)
                .build(),
        )
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        session.isActive = false
        session.setCallback(null)
        session.release()
    }

    companion object {
        private const val SESSION_TAG = "BetterBguPlayerSession"

        private const val SUPPORTED_ACTIONS: Long =
            PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SEEK_TO or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_FAST_FORWARD or
                PlaybackState.ACTION_REWIND
    }
}
