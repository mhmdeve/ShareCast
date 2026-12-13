package com.mhmdeve.fileserver

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Remote-control input for screen mirroring, through Android's official
 * Accessibility API. This only works after the host manually enables
 * "WiFi File Share control" in Settings > Accessibility, and the HTTP layer
 * additionally requires the host's "Allow remote control" switch (and the
 * server password, when set) before any gesture is dispatched.
 */
class ControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Gestures only; we do not read screen content.
    }

    override fun onInterrupt() {}

    private fun screenWidth(): Float = resources.displayMetrics.widthPixels.toFloat()
    private fun screenHeight(): Float = resources.displayMetrics.heightPixels.toFloat()

    /** [x]/[y] are normalized 0..1 coordinates on the mirrored screen. */
    fun tap(x: Float, y: Float, longPress: Boolean = false): Boolean {
        val path = Path().apply {
            moveTo(x.coerceIn(0f, 1f) * screenWidth(), y.coerceIn(0f, 1f) * screenHeight())
        }
        val stroke = GestureDescription.StrokeDescription(
            path, 0, if (longPress) 600 else 60
        )
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(), null, null
        )
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(x1.coerceIn(0f, 1f) * screenWidth(), y1.coerceIn(0f, 1f) * screenHeight())
            lineTo(x2.coerceIn(0f, 1f) * screenWidth(), y2.coerceIn(0f, 1f) * screenHeight())
        }
        val stroke = GestureDescription.StrokeDescription(
            path, 0, durationMs.coerceIn(80, 2000)
        )
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(), null, null
        )
    }

    fun global(action: String): Boolean {
        val code = when (action) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(code)
    }

    companion object {
        @Volatile
        var instance: ControlAccessibilityService? = null
            private set

        val isEnabled: Boolean get() = instance != null
    }
}
