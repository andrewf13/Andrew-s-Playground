package com.drift.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.app.Notification
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo
import android.service.dreams.DreamService
import android.util.Log
import android.view.KeyEvent

/**
 * Makes the Home button open Drift, without ADB, on any Android TV / Google TV device.
 *
 * Why not just be the HOME app: the stock launcher's HOME filter has a higher priority than any
 * Play Store app's, and `set-home-activity` is ignored, so Home always resolves to it.
 *
 * Key path (preferred). A Home press is handled as ONE unit, decided on its DOWN:
 *   - Consume: DOWN, every repeat and the UP are all consumed, so the system never sees any part
 *     of the press. (2.3/2.4 passed DOWN and consumed UP. The system then saw a press that never
 *     ended, its key-repeat timer produced a long press ~400 ms later, and the Shield's long-press
 *     Home action, ALL_APPS in the stock launcher, came up over Drift.)
 *       short press -> start Drift (or reset it, if it's already in front)
 *       held >= 500 ms -> Drift's own long-press action: its All apps screen, once
 *   - In Drift's own screensaver: consumed too, and Drift opens in place ([DriftDream.goHome]).
 *   - Pass: while another app's screensaver (dream) is in front, DOWN, repeats and UP are all passed, so the
 *     system ends the dream as usual.
 *
 * Fallback (window path): if the stock launcher reaches the front anyway (Home never reached
 * onKeyEvent, or something else started it), Drift is brought straight back. This is never
 * suppressed by a recent key start, because the stock launcher being in front means it's needed.
 *
 * Logging tag "DriftHome" for adb testing:  adb logcat -s DriftHome
 */
class HomeGuard : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var lastBounce = 0L
    private var lastKeyStart = 0L
    @Volatile private var frontPkg: String = "?"
    private val dreamPkgs = HashMap<String, Boolean>()

    // The Home press in progress: decided once on its DOWN and applied to every event of it.
    private var pressDownTime = -1L
    private var pressConsume = false
    private var longHandled = false
    private val longPress = Runnable { onLongPress("timer") }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val info = serviceInfo
        val filterKeys = info != null &&
            (info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0 &&
            (info.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0
        Log.i(TAG, "connected filterKeys=$filterKeys")
        // Home got past us during Drift's screensaver, so the stock launcher is what it uncovers.
        afterDream = {
            if (frontPkg in STOCK_LAUNCHERS) { Log.i(TAG, "start Drift via bounce (after the screensaver)"); startDrift(allApps = false) }
        }
    }

    override fun onDestroy() { afterDream = null; super.onDestroy() }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_HOME) return false   // never touch any other key
        val down = e.action == KeyEvent.ACTION_DOWN
        val front = if (DriftState.resumed) packageName else frontPkg

        if (down && e.repeatCount == 0 || e.downTime != pressDownTime) {
            // A new press (or one we missed the start of): decide once for the whole press.
            pressDownTime = e.downTime
            longHandled = false
            // Drift's own screensaver isn't passed: Android would only end it, and Home should open Drift.
            val dreaming = DriftState.dream == null && frontPkg != packageName && isDream(frontPkg) && !DriftState.resumed
            pressConsume = !dreaming
            main.removeCallbacks(longPress)
            if (pressConsume && down) main.postDelayed(longPress, LONG_PRESS_MS)
            if (dreaming) Log.i(TAG, "screensaver in front ($frontPkg): passing this Home press")
        }

        val held = e.eventTime - e.downTime
        Log.i(TAG, "key HOME action=${if (down) "DOWN" else "UP"} repeat=${e.repeatCount} " +
            "longPress=${e.isLongPress || held >= LONG_PRESS_MS} front=$front -> ${if (pressConsume) "consumed" else "passed"}")

        if (!pressConsume) return false

        if (down) {
            // Hardware/driver repeats (if any) can arrive before our timer.
            if (e.repeatCount > 0 && (e.isLongPress || held >= LONG_PRESS_MS)) onLongPress("repeat")
            return true
        }

        // UP: the press is over.
        main.removeCallbacks(longPress)
        if (!longHandled) {
            lastKeyStart = SystemClock.uptimeMillis()
            Log.i(TAG, "start Drift via key")
            startDrift(allApps = false)
        }
        pressDownTime = -1L
        return true
    }

    /** Home held >= LONG_PRESS_MS: Drift's own long-press action (All apps), once per press. */
    private fun onLongPress(via: String) {
        if (longHandled || pressDownTime < 0 || !pressConsume) return
        longHandled = true
        lastKeyStart = SystemClock.uptimeMillis()
        Log.i(TAG, "long press handled ($via): Drift All apps")
        startDrift(allApps = true)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (e.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) { mediaToken(pkg, e); return }
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        frontPkg = pkg
        if (pkg !in STOCK_LAUNCHERS || DriftState.dream != null) return
        // The stock launcher is in front, so Drift is not: always bring Drift back.
        val now = SystemClock.uptimeMillis()
        if (now - lastBounce < 700) return
        lastBounce = now
        if (now - lastKeyStart < 1500) Log.i(TAG, "bounce after key start: $pkg took front")
        Log.i(TAG, "start Drift via bounce (window=$pkg)")
        startDrift(allApps = false)
    }

    /** A HOME intent to Drift itself: brings it to the front, or resets it if already there. */
    private fun startDrift(allApps: Boolean) {
        DriftState.dream?.let { it.goHome(allApps); return }
        runCatching { startActivity(DriftDream.homeIntent(this, allApps)) }.onFailure { Log.i(TAG, "start Drift failed: ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** True if the package provides a screensaver (DreamService), e.g. Aerial Dream. */
    private fun isDream(pkg: String): Boolean = dreamPkgs.getOrPut(pkg) {
        runCatching {
            packageManager.queryIntentServices(Intent(DreamService.SERVICE_INTERFACE).setPackage(pkg), 0).isNotEmpty()
        }.getOrDefault(false)
    }

    /**
     * Now playing without notification access (the Shield has no screen to grant it): a media
     * notification carries its player's MediaSession token, the same thing Android's own media
     * controls use. Keep only that token; every other notification is ignored and nothing from it
     * is read or kept.
     */
    @Suppress("DEPRECATION")
    private fun mediaToken(pkg: String, e: AccessibilityEvent) {
        val n = e.parcelableData as? Notification ?: return
        val token = runCatching { n.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) }.getOrNull() ?: return
        MediaTokens.put(pkg, token)
    }

    override fun onInterrupt() {}

    companion object {
        private const val TAG = "DriftHome"
        private const val LONG_PRESS_MS = 500L
        /** Called when Drift's own screensaver ends. */
        var afterDream: (() -> Unit)? = null
        const val EXTRA_ALL_APPS = "com.drift.launcher.ALL_APPS"

        val STOCK_LAUNCHERS = setOf(
            "com.google.android.apps.tv.launcherx",   // Google TV (Chromecast)
            "com.google.android.tvlauncher",          // Android TV home (Shield)
            "com.google.android.leanbacklauncher",    // older Android TV home
        )

        fun isOn(ctx: Context): Boolean {
            val me = ComponentName(ctx, HomeGuard::class.java)
            return Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
        }
    }
}

/** Whether Drift's home screen is the resumed activity (read by [HomeGuard], same process). */
object DriftState {
    @Volatile var resumed = false
    /** Drift's own screensaver, while it's showing. */
    var dream: DriftDream? = null
    /** Told when it starts (true) and ends (false). */
    var onDream: ((Boolean) -> Unit)? = null
}

/** Media session tokens handed over by [HomeGuard]; [NowPlaying] builds controllers from them. */
object MediaTokens {
    private val main = Handler(Looper.getMainLooper())
    val tokens = LinkedHashMap<String, MediaSession.Token>()
    var listener: (() -> Unit)? = null

    fun put(pkg: String, token: MediaSession.Token) = main.post {
        if (tokens[pkg] != token) { tokens[pkg] = token; listener?.invoke() }
    }

    /** For a token that was asked for: one from a notification that arrived meanwhile is at least as new. */
    fun putIfMissing(pkg: String, token: MediaSession.Token) = main.post {
        if (pkg !in tokens) { tokens[pkg] = token; listener?.invoke() }
    }
}
