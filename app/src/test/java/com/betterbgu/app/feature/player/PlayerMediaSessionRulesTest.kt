package com.betterbgu.app.feature.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMediaSessionRulesTest {

    @Test
    fun mapMediaKeyCode_mapsEarbudsAndHeadsetCommands() {
        assertEquals(MediaButtonCommand.PLAY, PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertEquals(MediaButtonCommand.PAUSE, PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertEquals(
            MediaButtonCommand.TOGGLE_PLAY_PAUSE,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
        )
        assertEquals(
            MediaButtonCommand.TOGGLE_PLAY_PAUSE,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_HEADSETHOOK),
        )
        assertEquals(
            MediaButtonCommand.SKIP_FORWARD,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT),
        )
        assertEquals(
            MediaButtonCommand.SKIP_FORWARD,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
        )
        assertEquals(
            MediaButtonCommand.SKIP_BACKWARD,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
        )
        assertEquals(
            MediaButtonCommand.SKIP_BACKWARD,
            PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_REWIND),
        )
        assertEquals(MediaButtonCommand.STOP, PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_MEDIA_STOP))
        assertNull(PlayerMediaSessionRules.mapMediaKeyCode(KeyEvent.KEYCODE_SPACE))
    }

    @Test
    fun resolvePlaybackStatus_prioritizesMediaErrorBufferingAndPlaying() {
        assertEquals(
            MediaSessionPlaybackStatus.NONE,
            PlayerMediaSessionRules.resolvePlaybackStatus(
                hasMedia = false,
                isPlaying = true,
                isBuffering = false,
                hasError = false,
            ),
        )
        assertEquals(
            MediaSessionPlaybackStatus.ERROR,
            PlayerMediaSessionRules.resolvePlaybackStatus(
                hasMedia = true,
                isPlaying = false,
                isBuffering = true,
                hasError = true,
            ),
        )
        assertEquals(
            MediaSessionPlaybackStatus.BUFFERING,
            PlayerMediaSessionRules.resolvePlaybackStatus(
                hasMedia = true,
                isPlaying = false,
                isBuffering = true,
                hasError = false,
            ),
        )
        assertEquals(
            MediaSessionPlaybackStatus.PLAYING,
            PlayerMediaSessionRules.resolvePlaybackStatus(
                hasMedia = true,
                isPlaying = true,
                isBuffering = false,
                hasError = false,
            ),
        )
        assertEquals(
            MediaSessionPlaybackStatus.PAUSED,
            PlayerMediaSessionRules.resolvePlaybackStatus(
                hasMedia = true,
                isPlaying = false,
                isBuffering = false,
                hasError = false,
            ),
        )
    }

    @Test
    fun shouldPublishPlaybackState_throttlesSteadyTicksButPublishesSeeksAndStateChanges() {
        // Initial publish always runs
        assertTrue(
            PlayerMediaSessionRules.shouldPublishPlaybackState(
                previousStatus = null,
                nextStatus = MediaSessionPlaybackStatus.PLAYING,
                previousSpeed = 1.0f,
                nextSpeed = 1.0f,
                previousPositionMs = 0L,
                nextPositionMs = 0L,
                elapsedSinceLastPublishMs = 0L,
            ),
        )

        // Normal 250ms playback tick at 1.5x stays within drift threshold -> skip redundant IPC
        assertFalse(
            PlayerMediaSessionRules.shouldPublishPlaybackState(
                previousStatus = MediaSessionPlaybackStatus.PLAYING,
                nextStatus = MediaSessionPlaybackStatus.PLAYING,
                previousSpeed = 1.5f,
                nextSpeed = 1.5f,
                previousPositionMs = 10_000L,
                nextPositionMs = 10_375L,
                elapsedSinceLastPublishMs = 250L,
            ),
        )

        // Earbuds +10s skip creates a large position jump -> publish immediately
        assertTrue(
            PlayerMediaSessionRules.shouldPublishPlaybackState(
                previousStatus = MediaSessionPlaybackStatus.PLAYING,
                nextStatus = MediaSessionPlaybackStatus.PLAYING,
                previousSpeed = 1.0f,
                nextSpeed = 1.0f,
                previousPositionMs = 10_000L,
                nextPositionMs = 20_250L,
                elapsedSinceLastPublishMs = 250L,
            ),
        )

        // Pause state transition -> publish immediately
        assertTrue(
            PlayerMediaSessionRules.shouldPublishPlaybackState(
                previousStatus = MediaSessionPlaybackStatus.PLAYING,
                nextStatus = MediaSessionPlaybackStatus.PAUSED,
                previousSpeed = 1.0f,
                nextSpeed = 0f,
                previousPositionMs = 10_000L,
                nextPositionMs = 10_250L,
                elapsedSinceLastPublishMs = 250L,
            ),
        )
    }
}
