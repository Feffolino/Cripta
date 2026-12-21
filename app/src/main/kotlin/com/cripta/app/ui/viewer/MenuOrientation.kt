package com.cripta.app.ui.viewer

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.view.OrientationEventListener

/**
 * Gives the menus back the orientation they had before the player turned the screen.
 *
 * UNSPECIFIED alone is not enough: with auto-rotate on, Android keeps the last rotation until the
 * phone is tilted again, so after a video the menus stayed in landscape on a phone lying flat.
 * A flat phone has no orientation of its own: the one of before is asked for, until the phone is
 * held, either way up or sideways, and the system takes over again. A held phone is followed at once.
 *
 * One per visit of the viewer: [enable] on entry, [close] on exit.
 */
internal class MenuOrientation(private val activity: Activity, landscape: Boolean) :
    OrientationEventListener(activity) {
    // Values the player never asks for: a later visit's request is not mistaken for this one.
    private val before = if (landscape) ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    private val handler = Handler(Looper.getMainLooper())
    private var flat = true
    private var closed = false

    private val handBack = Runnable {
        if (activity.requestedOrientation == before) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (closed) disable()
    }

    override fun onOrientationChanged(orientation: Int) {
        val nowFlat = orientation == ORIENTATION_UNKNOWN
        if (nowFlat == flat) return
        flat = nowFlat
        handler.removeCallbacks(handBack)
        // Not at once: the system takes a moment to notice the phone was picked up, and would
        // turn to the rotation it last saw first.
        if (!flat) handler.postDelayed(handBack, SETTLE_MS)
    }

    /** Back to the menus' orientation, the player is no longer on screen. */
    fun restore() {
        handler.removeCallbacks(handBack)
        activity.requestedOrientation = if (flat && canDetectOrientation()) before
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** [restore], then stop listening as soon as nothing is left to hand back. */
    fun close() {
        closed = true
        restore()
        if (activity.requestedOrientation != before) disable()
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
