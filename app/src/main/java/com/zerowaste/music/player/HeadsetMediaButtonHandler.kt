package com.zerowaste.music.player

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

object HeadsetMediaButtonHandler {
    private val clickCounter = HeadsetClickCounter()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingActions: ClickActions? = null
    private var longPressConsumed = false

    private val resolveClicks = Runnable {
        val actions = pendingActions ?: return@Runnable
        pendingActions = null
        when (clickCounter.resolvePendingClicks()) {
            HeadsetClickAction.PLAY_PAUSE -> actions.onSingleClick()
            HeadsetClickAction.NEXT_TRACK -> actions.onDoubleClick()
            HeadsetClickAction.PENDING, HeadsetClickAction.TRIPLE_CLICK -> Unit
        }
    }

    fun handleKeyEvent(
        event: KeyEvent,
        onSingleClick: () -> Unit,
        onDoubleClick: () -> Unit,
        onVoiceTrigger: () -> Unit
    ): Boolean {
        if (!HeadsetClickCounter.isSupportedMediaKey(event.keyCode)) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.isLongPress) {
                    if (!longPressConsumed) {
                        longPressConsumed = true
                        cancelPendingClicks()
                        onVoiceTrigger()
                    }
                } else if (event.repeatCount == 0) {
                    val action = clickCounter.registerClick(event.eventTime)
                    pendingActions = ClickActions(onSingleClick, onDoubleClick)
                    mainHandler.removeCallbacks(resolveClicks)
                    if (action == HeadsetClickAction.TRIPLE_CLICK) {
                        cancelPendingClicks()
                        onVoiceTrigger()
                    } else {
                        mainHandler.postDelayed(resolveClicks, CLICK_WINDOW_MS)
                    }
                }
            }

            KeyEvent.ACTION_UP -> longPressConsumed = false
        }
        return true
    }

    private fun cancelPendingClicks() {
        mainHandler.removeCallbacks(resolveClicks)
        clickCounter.reset()
        pendingActions = null
    }

    private data class ClickActions(
        val onSingleClick: () -> Unit,
        val onDoubleClick: () -> Unit
    )

    private const val CLICK_WINDOW_MS = 500L
}
