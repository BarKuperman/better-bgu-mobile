package com.betterbgu.app.feature.player

import android.view.KeyEvent

sealed interface PlayerShortcutAction {
    data object TogglePlayPause : PlayerShortcutAction
    data class SeekSeconds(val deltaSeconds: Int) : PlayerShortcutAction
    data class StepSpeed(val deltaSpeed: Float) : PlayerShortcutAction
    data object ToggleCaptions : PlayerShortcutAction
    data object ToggleTranscript : PlayerShortcutAction
    data object FocusTranscriptSearch : PlayerShortcutAction
    data object SwapDualCamera : PlayerShortcutAction
    data object ToggleDualLayout : PlayerShortcutAction
    data object ToggleOrientation : PlayerShortcutAction
    data object ExitPlayer : PlayerShortcutAction
}

/**
 * Pure key-event mapper for hardware keyboards on tablets and Chromebooks.
 */
object PlayerKeyboardShortcuts {
    const val SEEK_STEP_SECONDS = 10
    const val SPEED_STEP = 0.25f

    fun mapKeyCode(
        keyCode: Int,
        isCtrlPressed: Boolean = false,
        isAltPressed: Boolean = false,
        isMetaPressed: Boolean = false,
    ): PlayerShortcutAction? {
        if (isCtrlPressed && !isAltPressed && !isMetaPressed && keyCode == KeyEvent.KEYCODE_F) {
            return PlayerShortcutAction.FocusTranscriptSearch
        }
        if (isCtrlPressed || isAltPressed || isMetaPressed) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> PlayerShortcutAction.TogglePlayPause

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_J -> PlayerShortcutAction.SeekSeconds(-SEEK_STEP_SECONDS)

            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_L -> PlayerShortcutAction.SeekSeconds(SEEK_STEP_SECONDS)

            KeyEvent.KEYCODE_LEFT_BRACKET -> PlayerShortcutAction.StepSpeed(-SPEED_STEP)
            KeyEvent.KEYCODE_RIGHT_BRACKET -> PlayerShortcutAction.StepSpeed(SPEED_STEP)

            KeyEvent.KEYCODE_C -> PlayerShortcutAction.ToggleCaptions
            KeyEvent.KEYCODE_T -> PlayerShortcutAction.ToggleTranscript
            KeyEvent.KEYCODE_S -> PlayerShortcutAction.SwapDualCamera
            KeyEvent.KEYCODE_V -> PlayerShortcutAction.ToggleDualLayout
            KeyEvent.KEYCODE_F -> PlayerShortcutAction.ToggleOrientation
            KeyEvent.KEYCODE_ESCAPE -> PlayerShortcutAction.ExitPlayer
            else -> null
        }
    }
}
