package com.betterbgu.app.feature.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerKeyboardShortcutsTest {

    @Test
    fun playPauseKeys_mapToTogglePlayPauseAndExplicitMediaCommands() {
        assertEquals(
            PlayerShortcutAction.TogglePlayPause,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_SPACE),
        )
        assertEquals(
            PlayerShortcutAction.TogglePlayPause,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_K),
        )
        assertEquals(
            PlayerShortcutAction.TogglePlayPause,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
        )
        assertEquals(
            PlayerShortcutAction.Play,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY),
        )
        assertEquals(
            PlayerShortcutAction.Pause,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE),
        )
        assertEquals(
            PlayerShortcutAction.Pause,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_STOP),
        )
        assertTrue(PlayerKeyboardShortcuts.isMediaButtonKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue(PlayerKeyboardShortcuts.isMediaButtonKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertFalse(PlayerKeyboardShortcuts.isMediaButtonKeyCode(KeyEvent.KEYCODE_SPACE))
    }

    @Test
    fun seekKeys_mapToTenSecondSteps() {
        assertEquals(
            PlayerShortcutAction.SeekSeconds(-10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(-10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_J),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(-10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(-10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_REWIND),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_L),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT),
        )
        assertEquals(
            PlayerShortcutAction.SeekSeconds(10),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
        )
    }

    @Test
    fun speedCaptionsDualAndNavigationKeys_mapCorrectly() {
        assertEquals(
            PlayerShortcutAction.StepSpeed(-0.25f),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_LEFT_BRACKET),
        )
        assertEquals(
            PlayerShortcutAction.StepSpeed(0.25f),
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_RIGHT_BRACKET),
        )
        assertEquals(
            PlayerShortcutAction.ToggleCaptions,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_C),
        )
        assertEquals(
            PlayerShortcutAction.ToggleTranscript,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_T),
        )
        assertEquals(
            PlayerShortcutAction.FocusTranscriptSearch,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_F, isCtrlPressed = true),
        )
        assertEquals(
            PlayerShortcutAction.SwapDualCamera,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_S),
        )
        assertEquals(
            PlayerShortcutAction.ToggleDualLayout,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_V),
        )
        assertEquals(
            PlayerShortcutAction.ToggleOrientation,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_F),
        )
        assertEquals(
            PlayerShortcutAction.ExitPlayer,
            PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_ESCAPE),
        )
    }

    @Test
    fun modifierKeysAndUnknownKeys_areIgnored() {
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_SPACE, isCtrlPressed = true))
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_C, isAltPressed = true))
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_F, isAltPressed = true))
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_F, isCtrlPressed = true, isAltPressed = true))
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_K, isMetaPressed = true))
        assertNull(PlayerKeyboardShortcuts.mapKeyCode(KeyEvent.KEYCODE_Z))
    }
}
