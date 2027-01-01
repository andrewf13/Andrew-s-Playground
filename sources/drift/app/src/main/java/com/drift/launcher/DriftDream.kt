package com.drift.launcher

import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/**
 * Drift as the TV's own screensaver, for when another app is left alone. The same [Stage] as the
 * home screen, so the view, clock and song look identical.
 *
 * Keys: Left and Right show another view. Home opens Drift in place ([HomeGuard] sends it here,
 * because Android would only end the screensaver). Volume and play/pause go to the system. Anything
 * else returns to the app.
 */
class DriftDream : DreamService() {

    private val main = Handler(Looper.getMainLooper())
    private var stage: Stage? = null
    private var black: View? = null
    private var hint: View? = null
    private var leaving = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true   // otherwise Android ends the screensaver on every key
        isFullscreen = true
        CrashLog.install(applicationContext)
        val store = Store(this)
        val m = FrameLayout.LayoutParams.MATCH_PARENT
        val w = FrameLayout.LayoutParams.WRAP_CONTENT
        val root = FrameLayout(this)
        stage = Stage(this, store, onHome = false).also { root.addView(it, FrameLayout.LayoutParams(m, m)) }
        if (store.saverHints > 0) {
            store.saverHints--
            hint = label(15f).apply { text = "Left or Right for another view. Home for Drift."; alpha = 0f }
            root.addView(hint, FrameLayout.LayoutParams(w, w, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(36) })
        }
        black = View(this).apply { setBackgroundColor(Color.BLACK) }.also { root.addView(it, FrameLayout.LayoutParams(m, m)) }
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        Log.i(TAG, "started")
        DriftState.dream = this
        DriftState.onDream?.invoke(true)   // Drift's home may still be running underneath: one decoder at a time
        stage?.resume(asSaver = true)
        black?.animate()?.alpha(0f)?.setDuration(Motion.FADE)?.start()
        hint?.animate()?.alpha(0.85f)?.setStartDelay(Motion.FADE)?.setDuration(Motion.SETTLE)?.withEndAction {
            hint?.animate()?.alpha(0f)?.setStartDelay(6000)?.setDuration(Motion.FADE)?.start()
        }?.start()
    }

    /**
     * Android can take seconds to remove a screensaver after this. Stop now, so its video never
     * competes with the app or home screen that's already back.
     */
    override fun onWakeUp() {
        close()
        super.onWakeUp()
    }

    override fun onDreamingStopped() {
        Log.i(TAG, "stopped")
        close()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        close()
        super.onDetachedFromWindow()
    }

    private fun close() {
        main.removeCallbacksAndMessages(null)
        stage?.pause()
        if (DriftState.dream !== this) return
        DriftState.dream = null
        HomeGuard.afterDream?.invoke()
        DriftState.onDream?.invoke(false)
    }

    /** Home: open Drift underneath on this exact frame, then lift the screensaver off it. */
    fun goHome(allApps: Boolean) {
        if (leaving) return
        leaving = true
        val s = stage ?: return wakeUp()
        s.aerial.capture {
            s.pause()
            runCatching { startActivity(homeIntent(this, allApps).putExtra(EXTRA_FROM_SAVER, true)) }
            main.postDelayed({ wakeUp() }, 800)   // normally homeReady() comes first
        }
    }

    /** Drift's home screen is up behind the screensaver. */
    fun homeReady() { main.postDelayed({ wakeUp() }, 80) }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode in PASS_THROUGH) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) stage?.skip()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) wakeUp()
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean { wakeUp(); return true }

    companion object {
        private const val TAG = "DriftDream"
        const val EXTRA_FROM_SAVER = "com.drift.launcher.FROM_SAVER"

        /** Volume, mute and playback keys: the system's, even while the screen is faded.
         *  (Own list: KeyEvent.isMediaSessionKey() is Android 12+ and crashed the Shield on Android 11.) */
        val PASS_THROUGH = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MUTE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        )

        /** A HOME intent to Drift itself: brings it to the front, or resets it if already there. */
        fun homeIntent(ctx: android.content.Context, allApps: Boolean): Intent = Intent(ctx, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .putExtra(HomeGuard.EXTRA_ALL_APPS, allApps)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
