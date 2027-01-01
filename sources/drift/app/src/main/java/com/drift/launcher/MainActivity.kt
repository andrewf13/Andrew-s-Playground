package com.drift.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * The home screen: the [Stage] (view, clock, song) with a shelf of apps over it, and a side panel
 * for settings. Built to docs/mockups/3.0-one-view and docs/DESIGN.md.
 */
class MainActivity : Activity() {

    companion object { const val TV_SETTINGS = "com.android.tv.settings" }

    private val main = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private lateinit var store: Store

    private lateinit var root: FrameLayout
    private lateinit var stage: Stage
    private lateinit var shelf: FrameLayout
    private lateinit var favRow: LinearLayout
    private lateinit var appRow: LinearLayout
    private lateinit var favScroll: HorizontalScrollView
    private lateinit var appScroll: HorizontalScrollView
    private lateinit var notice: TextView
    private lateinit var side: FrameLayout
    private var allApps: Sheet? = null
    private var allAppsShowHidden = false

    private val sheets = ArrayList<Sheet>()
    private var moving: String? = null
    private var swallowUp = false
    private var resumed = false

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (store.background != "plain") LastFrame.load(this) {}   // first, so it's ready by the time there's something to draw on
        CrashLog.install(applicationContext)
        buildUi()
        if (AppRepo.apps.isNotEmpty()) render()
        reloadApps()
        DriftState.onDream = { on -> if (on) stage.pause() else if (resumed) stage.resume() }
        runCatching { getSystemService(android.media.tv.TvInputManager::class.java)?.registerCallback(inputWatch, main) }
        if (intent?.getBooleanExtra(HomeGuard.EXTRA_ALL_APPS, false) == true) main.postDelayed({ if (sheets.isEmpty()) openAllApps() }, 300)
        // First run, and Drift isn't the home screen yet: offer the wizard once the UI has settled.
        if (!store.setupSeen && !isHome()) main.postDelayed({ if (sheets.isEmpty()) openHomeSetup() }, 1200)
        registerReceiver(packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })
    }

    /**
     * System screens (Settings, App info, Accessibility...) open in their own task. Inside Drift's
     * task they'd be wiped whenever Drift is brought back as the home screen (singleTask +
     * clearTaskOnLaunch).
     */
    private fun openSystem(i: Intent): Boolean =
        runCatching { startActivity(preferTvSettings(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /**
     * TV boxes ship two Settings apps: the TV one (com.android.tv.settings) and a hidden phone-style
     * one that isn't made for a remote. A generic settings intent can land in the phone one, which
     * is why Accessibility "crashed" or couldn't be reached from Drift. Always pick the TV one when
     * it handles the intent.
     */
    private fun preferTvSettings(i: Intent): Intent {
        if (i.component != null || i.`package` != null) return i
        val tv = packageManager.queryIntentActivities(i, 0)
            .firstOrNull { it.activityInfo.packageName.let { p -> p.contains("tv.settings") || p.contains("tvsettings") } }
            ?: return i
        return Intent(i).setClassName(tv.activityInfo.packageName, tv.activityInfo.name)
    }

    private fun hasTvSettings() = runCatching { packageManager.getPackageInfo(TV_SETTINGS, 0); true }.getOrDefault(false)

    /** Accessibility in the TV Settings app; failing that, the TV Settings home (path shown in the wizard). */
    private fun openAccessibility(): Boolean {
        val a = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val tvHandles = packageManager.queryIntentActivities(a, 0).any { it.activityInfo.packageName == TV_SETTINGS }
        return when {
            tvHandles -> openSystem(a)
            hasTvSettings() -> openSystem(Intent(Settings.ACTION_SETTINGS).setPackage(TV_SETTINGS)) || openSystem(a)
            else -> openSystem(a) || openSystem(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // The view runs only while Drift is the resumed activity. Google TV's Settings is a side panel
    // over Drift (Drift is paused, not stopped); keeping 1-2 video decoders running behind it
    // starved the 2 GB Chromecast and got Settings killed.
    override fun onResume() {
        super.onResume()
        resumed = true
        DriftState.resumed = true
        val fromSaver = intent?.getBooleanExtra(DriftDream.EXTRA_FROM_SAVER, false) == true
        if (fromSaver) {
            intent.removeExtra(DriftDream.EXTRA_FROM_SAVER)
            shelf.alpha = 0f; shelf.translationY = dp(26).toFloat()   // rises once the screensaver has lifted
        }
        stage.resume()
        if (awaitingGrant && NowPlaying.canShow(this)) { awaitingGrant = false; closeAll(); say("Now playing is on") }
        wake()
        if (fromSaver) stage.pixelShift()
        // Opened under Drift's own screensaver: lift it now that this screen is ready.
        DriftState.dream?.homeReady()
        checkForUpdate(force = false)
        checkHomeSetup()
        (sheets.lastOrNull())?.takeIf { it.side }?.rebuild()   // back from an Android screen: show what changed
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        DriftState.resumed = false
        stage.pause()
        main.removeCallbacks(idle)
        main.removeCallbacks(releaseScreen); releaseScreen.run()
    }

    /** Sources come and go (a device switched on, a cable plugged in): refresh the tiles. */
    private val inputWatch = object : android.media.tv.TvInputManager.TvInputCallback() {
        override fun onInputStateChanged(inputId: String, state: Int) { main.postDelayed({ reloadApps() }, 400) }
        override fun onInputAdded(inputId: String) { main.postDelayed({ reloadApps() }, 400) }
        override fun onInputRemoved(inputId: String) { main.postDelayed({ reloadApps() }, 400) }
        override fun onInputUpdated(inputId: String) { main.postDelayed({ reloadApps() }, 400) }
    }

    override fun onDestroy() {
        DriftState.onDream = null
        runCatching { getSystemService(android.media.tv.TvInputManager::class.java)?.unregisterCallback(inputWatch) }
        runCatching { unregisterReceiver(packages) }
        super.onDestroy()
    }

    /** Home pressed while already home: tidy up and go back to the first favourite. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        while (sheets.isNotEmpty()) closeSheet(refocus = false)
        endMove()
        wake()
        resetShelf(smooth = false)
        // Long-press Home (via the Home button helper) opens All apps.
        if (intent.getBooleanExtra(HomeGuard.EXTRA_ALL_APPS, false)) openAllApps()
        intent.removeExtra(HomeGuard.EXTRA_ALL_APPS)
    }

    @Deprecated("Back on home does nothing but close what is open.")
    override fun onBackPressed() {
        when {
            moving != null -> endMove()
            sheets.isNotEmpty() -> closeSheet()
            else -> resetShelf(smooth = true)
        }
    }

    private fun resetShelf(smooth: Boolean) {
        lastApp = 0
        if (smooth) favScroll.smoothScrollTo(0, 0) else { favScroll.scrollTo(0, 0); appScroll.scrollTo(0, 0) }
        (favRow.getChildAt(0) ?: appRow.getChildAt(0))?.requestFocus()
    }

    // ---------------------------------------------------------------- input

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        armIdle()
        // Volume, mute and play/pause go straight to the system (and Qobuz), even while faded.
        if (e.keyCode in DriftDream.PASS_THROUGH) return super.dispatchKeyEvent(e)
        val down = e.action == KeyEvent.ACTION_DOWN
        val left = e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val sideways = left || e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if (stage.faded) {
            if (down) {
                // Started as the screensaver: same keys as the real one.
                if (stage.mode == Stage.Mode.SAVER && sideways) { if (e.repeatCount == 0) stage.skip() }
                else { swallowUp = true; wake() }
            }
            return true
        }
        if (swallowUp) { if (e.action == KeyEvent.ACTION_UP) swallowUp = false; return true }

        moving?.let { pkg ->
            if (down && sideways) shift(pkg, if (left) -1 else 1)
            if (e.action == KeyEvent.ACTION_UP && e.keyCode in setOf(
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE)) endMove()
            return true
        }

        if (down && sheets.isEmpty()) {
            val f = currentFocus as? Tile
            val row = f?.parent
            if (f != null && (row === favRow || row === appRow)) {
                row as LinearLayout
                when (e.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { if (row === favRow) appRow.focusAt(lastApp); return true }
                    KeyEvent.KEYCODE_DPAD_UP -> { if (row === appRow) favRow.focusAt(lastFav); return true }
                }
                // Rows don't wrap: the first and last tiles give a nudge instead of jumping to the other row.
                if (sideways && row.indexOfChild(f) == (if (left) 0 else row.childCount - 1)) {
                    if (e.repeatCount == 0) f.nudge(toRight = !left)
                    return true
                }
            }
        }

        if (e.keyCode == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) {
            val t = currentFocus as? Tile
            if (t != null && AppRepo.find(t.key) != null) appOptions(t.key) else if (sheets.isEmpty()) openSettings()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    // ---------------------------------------------------------------- fading

    private val idle = Runnable { if (sheets.isEmpty() && moving == null && !stage.faded) fade(saver = false) }

    private fun armIdle() {
        main.removeCallbacks(idle)
        val s = store.ambientSeconds
        if (s > 0 && resumed) main.postDelayed(idle, s * 1000L)
        holdScreen()
    }

    /**
     * Drift's home screen *is* the screensaver: while it's in front, keep the display awake so the
     * system one doesn't cover it. After [Store.stayOnHours] with no input the hold is released and
     * the TV's own screensaver and sleep timers take over as usual. Other apps aren't affected.
     */
    private val releaseScreen = Runnable { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun holdScreen() {
        main.removeCallbacks(releaseScreen)
        val h = store.stayOnHours
        if (h <= 0 || !resumed) { releaseScreen.run(); return }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.postDelayed(releaseScreen, h * 3_600_000L)
    }

    /** [saver]: started by hand, so it looks and behaves like the TV's screensaver. Apps can't start the real one. */
    private fun fade(saver: Boolean) {
        if (stage.fade(saver)) showShelf(false, Motion.FADE)
    }

    private fun wake() {
        val panel = sheets.any { it.hidesHome }
        stage.wake(panel)
        showShelf(!panel, Motion.SETTLE)
        armIdle()
    }

    private fun showShelf(on: Boolean, ms: Long) {
        shelf.animate().alpha(if (on) 1f else 0f).translationY(if (on) 0f else dp(26).toFloat())
            .setDuration(ms).setInterpolator(Motion.out).start()
    }

    // ---------------------------------------------------------------- layout

    private fun buildUi() {
        val m = FrameLayout.LayoutParams.MATCH_PARENT
        val w = FrameLayout.LayoutParams.WRAP_CONTENT
        root = FrameLayout(this).apply { clipChildren = false }
        stage = Stage(this, store, onHome = true)
        root.addView(stage, FrameLayout.LayoutParams(m, m))

        // The shelf: favourites, with the other apps below the edge of the screen until Down brings them up.
        shelf = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(dp(56), 0, dp(56), 0) }
        favRow = row(); favScroll = scroller(favRow)
        appRow = row(); appScroll = scroller(appRow)
        // Each row's own padding leaves room for the ring above and the name below.
        shelf.addView(favScroll, FrameLayout.LayoutParams(m, w, Gravity.BOTTOM).apply { bottomMargin = dp(ROW_BOTTOM + LIFT - NAME_ROOM) })
        shelf.addView(appScroll, FrameLayout.LayoutParams(m, w, Gravity.BOTTOM).apply { bottomMargin = dp(ROW_BOTTOM - NAME_ROOM) })
        favScroll.translationY = dp(LIFT).toFloat()
        appScroll.translationY = dp(60).toFloat(); appScroll.alpha = 0f
        notice = label(15f).apply { alpha = 0f }
        shelf.addView(notice, FrameLayout.LayoutParams(w, w, Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(28) })
        root.addView(shelf, FrameLayout.LayoutParams(m, m))

        side = FrameLayout(this).apply { setBackgroundColor(0xF2101A20.toInt()); visibility = View.GONE; isClickable = true; isFocusable = false }
        root.addView(side, FrameLayout.LayoutParams(dp(SIDE), m, Gravity.END))
        setContentView(root)
    }

    private val ROW_BOTTOM = 62
    private val LIFT = 108
    private val NAME_ROOM = 40
    private val SIDE = 384

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        clipChildren = false; clipToPadding = false
    }

    private fun scroller(child: LinearLayout) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipChildren = false; clipToPadding = false
        isSmoothScrollingEnabled = true
        setPadding(0, dp(18), 0, dp(NAME_ROOM))
        addView(child)
    }

    /** A short message at the bottom right, gone again after a few seconds. */
    private fun say(text: String) {
        notice.text = text
        notice.animate().cancel()
        notice.animate().alpha(0.9f).setStartDelay(0).setDuration(Motion.SETTLE).withEndAction {
            notice.animate().alpha(0f).setStartDelay(8000).setDuration(Motion.FADE).start()
        }.start()
    }

    // ---------------------------------------------------------------- rows

    private val favW get() = dp(194)
    private val favH get() = dp(109)
    private val appW get() = dp(112)
    private val appH get() = dp(63)
    private var lastFav = 0
    private var lastApp = 0
    private var onApps = false

    private fun LinearLayout.focusAt(i: Int) { getChildAt(i.coerceIn(0, maxOf(0, childCount - 1)))?.requestFocus() }

    /** Bring up the row that has the focus: the other apps rise under the favourites, which step up and darken. */
    private fun useRow(apps: Boolean) {
        if (onApps == apps) return
        onApps = apps
        favScroll.animate().translationY(if (apps) 0f else dp(LIFT).toFloat()).setDuration(Motion.SETTLE).setInterpolator(Motion.out).start()
        appScroll.animate().translationY(if (apps) 0f else dp(60).toFloat()).alpha(if (apps) 1f else 0f)
            .setDuration(Motion.SETTLE).setInterpolator(Motion.out).start()
        for (i in 0 until favRow.childCount) (favRow.getChildAt(i) as Tile).receded = apps
    }

    private fun Tile.track() = apply {
        onFocusChangeListener = View.OnFocusChangeListener { v, f ->
            val p = v.parent as? LinearLayout
            if (f && p != null) {
                if (p === appRow) lastApp = p.indexOfChild(v) else lastFav = p.indexOfChild(v)
                useRow(p === appRow)
            }
        }
    }

    private fun render() {
        val focused = currentFocus as? Tile
        val focusedInFavs = focused?.parent === favRow
        val apps = AppRepo.apps
        val favs = store.favourites(apps)
        val hidden = store.hidden

        favRow.removeAllViews()
        favs.mapNotNull { AppRepo.find(it) }.forEachIndexed { i, a -> favRow.addView(appTile(a, favW, favH), gap(i, dp(22), favW, favH)) }

        appRow.removeAllViews()
        var i = 0
        apps.filter { it.pkg !in favs && it.pkg !in hidden }.forEach { a -> appRow.addView(appTile(a, appW, appH), gap(i++, dp(16), appW, appH)) }
        val b = dp(52)
        appRow.addView(button("All apps", R.drawable.ic_grid) { openAllApps() }, gap(i++, dp(16), b, b))
        appRow.addView(button("Screensaver", R.drawable.ic_moon) { fade(saver = true) }, gap(i++, dp(16), b, b))
        appRow.addView(button("Settings", R.drawable.ic_sliders) { openSettings() }, gap(i, dp(16), b, b))
        for (k in 0 until favRow.childCount) (favRow.getChildAt(k) as Tile).receded = onApps

        // First run with nothing matched yet: the apps row carries the focus.
        if (favRow.childCount == 0 && AppRepo.apps.isNotEmpty()) say("Hold OK on any app to add it to favourites")

        if (sheets.isNotEmpty()) return
        val target = focused?.key?.let { k -> (if (focusedInFavs) favRow else appRow).findTile(k) ?: favRow.findTile(k) ?: appRow.findTile(k) }
        (target ?: favRow.getChildAt(0) ?: appRow.getChildAt(0))?.requestFocus()
    }

    private fun LinearLayout.findTile(key: String): Tile? =
        (0 until childCount).map { getChildAt(it) }.firstOrNull { (it as? Tile)?.key == key } as Tile?

    private fun gap(index: Int, px: Int, w: Int, h: Int) =
        LinearLayout.LayoutParams(w, h).apply { if (index > 0) leftMargin = px }

    private fun appTile(a: AppEntry, w: Int, h: Int) =
        Tile(this, a.pkg, a.label, a.banner, a.icon, w, h, tint = a.tint, rest = if (a.dim) 0.6f else 0.28f).apply {
            setOnClickListener { launch(a.pkg, this) }
            setOnLongClickListener { appOptions(a.pkg); true }
        }.track()

    private fun button(name: String, icon: Int, action: () -> Unit) =
        Tile(this, "glyph:$name", name, null, getDrawable(icon), dp(52), dp(52), round = true).apply {
            setOnClickListener { action() }
        }.track()

    // ---------------------------------------------------------------- apps

    private var reloadPending = false

    private fun reloadApps() {
        if (reloadPending) return
        reloadPending = true
        bg.execute {
            AppRepo.load(applicationContext)
            main.post { reloadPending = false; render() }
        }
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { main.postDelayed({ reloadApps() }, 400) }
    }

    private fun launch(pkg: String, from: View?) {
        val intent = AppRepo.launchIntent(this, pkg) ?: return
        val opts = from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
        runCatching { startActivity(intent, opts) }.onFailure { runCatching { startActivity(intent) } }
    }

    // ---------------------------------------------------------------- favourites editing

    private fun favs() = store.favourites(AppRepo.apps).toMutableList()

    private fun beginMove(pkg: String) {
        val t = favRow.findTile(pkg) ?: return
        moving = pkg
        t.requestFocus()
        t.lifted = true
        t.name = "Left or Right, then OK"
    }

    private fun shift(pkg: String, by: Int) {
        val list = favs()
        val from = list.indexOf(pkg)
        val to = from + by
        if (from < 0) return
        val v = favRow.getChildAt(from) ?: return
        if (to !in list.indices) return
        list.removeAt(from); list.add(to, pkg)
        store.setFavourites(list)
        favRow.removeViewAt(from)
        favRow.addView(v, to)
        for (k in 0 until favRow.childCount) {
            (favRow.getChildAt(k).layoutParams as LinearLayout.LayoutParams).leftMargin = if (k == 0) 0 else dp(22)
        }
        favRow.requestLayout()
        v.requestFocus()
        v.post { favScroll.requestChildFocus(v, v) }
    }

    private fun endMove() {
        val pkg = moving ?: return
        moving = null
        favRow.findTile(pkg)?.let { it.lifted = false; it.requestFocus(); it.name = AppRepo.find(pkg)?.label.orEmpty() }
    }

    // ---------------------------------------------------------------- sheets

    /**
     * Something open over home: a page of the side panel ([side]) or the full-screen All apps. Pages
     * replace each other in the one panel, and Back goes to the one before. Coming back to a page
     * rebuilds it, so its values are never stale.
     */
    private inner class Sheet(val view: ViewGroup, val back: View?, val side: Boolean, val hidesHome: Boolean) {
        var body: LinearLayout? = null
        var fill: ((LinearLayout) -> Unit)? = null
        var onClose: (() -> Unit)? = null
        private var focusAt = 0

        fun rowsIn(v: View = body ?: view): List<View> = when {
            v.isFocusable && v.isClickable -> listOf(v)
            v is ViewGroup -> (0 until v.childCount).flatMap { rowsIn(v.getChildAt(it)) }
            else -> emptyList()
        }
        fun remember() { focusAt = rowsIn().indexOfFirst { it.hasFocus() }.coerceAtLeast(0) }
        fun focus() { rowsIn().let { r -> r.getOrNull(focusAt.coerceAtMost(r.size - 1)) }?.let { v -> if (!v.requestFocus()) v.post { v.requestFocus() } } }
        fun rebuild() {
            val b = body ?: return
            val had = view.hasFocus()
            if (had) remember()
            b.removeAllViews()
            fill?.invoke(b)
            b.post { if (sheets.lastOrNull() === this) focus() }
        }
    }

    /** Nothing underneath can take the focus while something is open over it. */
    private fun block(v: ViewGroup, on: Boolean) {
        v.descendantFocusability = if (on) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun push(s: Sheet) {
        block(shelf, true)
        sheets.lastOrNull()?.let { it.remember(); block(it.view, true) }
        sheets.add(s)
        main.removeCallbacks(idle)
    }

    /** Opens a page in the side panel. [hidesHome] false keeps the shelf, for options about one of its apps. */
    private fun openPage(title: String, hidesHome: Boolean = true, onClose: (() -> Unit)? = null, fill: (LinearLayout) -> Unit) {
        val m = FrameLayout.LayoutParams.MATCH_PARENT
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(40), dp(22), 0) }
        page.addView(label(24f, shadow = false).apply { text = title; setPadding(dp(16), 0, dp(16), dp(16)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(30)) }
        page.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(24))
            isFocusable = false
            addView(body)
        }, LinearLayout.LayoutParams(m, m))

        val opened = sheets.any { it.side }
        val s = Sheet(page, currentFocus, side = true, hidesHome = hidesHome)
        s.body = body; s.fill = fill; s.onClose = onClose
        push(s)
        side.animate().cancel()
        if (!opened) {
            if (side.visibility != View.VISIBLE) side.translationX = dp(SIDE).toFloat()
            side.removeAllViews()   // a page still sliding out
            side.visibility = View.VISIBLE
        } else {
            for (i in 0 until side.childCount) side.getChildAt(i).visibility = View.INVISIBLE
            page.alpha = 0f; page.translationX = dp(24).toFloat()
            page.animate().alpha(1f).translationX(0f).setDuration(Motion.SETTLE).setInterpolator(Motion.out).start()
        }
        side.animate().translationX(0f).setDuration(Motion.SETTLE).setInterpolator(Motion.out).start()
        side.addView(page, FrameLayout.LayoutParams(m, m))
        fill(body)
        body.post { if (sheets.lastOrNull() === s) s.focus() }
        if (hidesHome) { stage.wake(panel = true); showShelf(false, Motion.SETTLE) }
    }

    private fun closeSheet(refocus: Boolean = true) {
        val s = sheets.removeLastOrNull() ?: return
        val top = sheets.lastOrNull()
        block(s.view, true)
        s.onClose?.invoke()
        if (top != null) {
            top.view.visibility = View.VISIBLE
            block(top.view, false)
            if (top.side) { top.view.alpha = 1f; top.view.translationX = 0f; top.rebuild() }
            else if (refocus) s.back?.takeIf { it.isAttachedToWindow }?.requestFocus()
        } else {
            block(shelf, false)
            if (refocus) (s.back?.takeIf { it.isAttachedToWindow } ?: favRow.getChildAt(0) ?: appRow.getChildAt(0))?.requestFocus()
        }
        when {
            !s.side -> { root.removeView(s.view); if (s === allApps) allApps = null }
            top?.side == true -> side.removeView(s.view)
            else -> side.animate().translationX(dp(SIDE).toFloat()).setDuration(Motion.SETTLE).setInterpolator(Motion.out)
                .withEndAction { side.visibility = View.GONE; side.removeAllViews() }.start()
        }
        if (s.hidesHome && sheets.none { it.hidesHome }) { stage.wake(); showShelf(true, Motion.SETTLE) }
        armIdle()
    }

    private fun closeAll() { while (sheets.isNotEmpty()) closeSheet(refocus = sheets.size == 1) }

    private fun LinearLayout.put(v: View) =
        addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

    private fun LinearLayout.action(title: String, value: String? = null, sub: String? = null, onClick: (LinearLayout) -> Unit) =
        richRow(title, sub, value).also { r -> r.setOnClickListener { onClick(r) }; put(r) }

    /** A setting with choices: value to name, in order. */
    private fun <T> LinearLayout.choice(title: String, options: List<Pair<T, String>>, now: T, onPick: (T) -> Unit) =
        put(choiceRow(title, options.map { it.second }, options.indexOfFirst { it.first == now }) { onPick(options[it].first) })

    private fun LinearLayout.onOff(title: String, now: Boolean, onPick: (Boolean) -> Unit) =
        choice(title, listOf(false to "Off", true to "On"), now, onPick)

    private fun LinearLayout.note(text: String, strong: Boolean = false): TextView {
        val t = label(if (strong) 15f else 14f, alpha = if (strong) 0.9f else 0.66f, shadow = false)
        t.text = text; t.setLineSpacing(dp(4).toFloat(), 1f); t.setPadding(dp(16), dp(8), dp(16), dp(8))
        addView(t)
        return t
    }

    private fun appOptions(pkg: String) {
        val app = AppRepo.find(pkg) ?: return
        openPage(app.label, hidesHome = false) { p ->
            val favs = favs()
            val isFav = pkg in favs
            p.action("Open") { closeAll(); launch(pkg, null) }
            if (isFav) {
                p.action("Move") { while (sheets.isNotEmpty()) closeSheet(false); beginMove(pkg) }
                p.action("Remove from favourites") { store.setFavourites(favs - pkg); closeAll(); render() }
            } else {
                p.action("Add to favourites") {
                    store.setFavourites(favs + pkg); store.hidden = store.hidden - pkg
                    closeAll(); render(); favRow.findTile(pkg)?.requestFocus()
                }
            }
            // Hide = gone from the home row AND All apps (it's listed under "Hidden apps" to bring back).
            if (pkg in store.hidden) p.action("Show again") { store.hidden = store.hidden - pkg; afterHideChange() }
            else if (!isFav) p.action("Hide") { store.hidden = store.hidden + pkg; afterHideChange() }
            if (!Inputs.isInput(pkg)) {
                p.action("App info") { closeAll(); openSystem(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
                p.action("Uninstall") { closeAll(); openSystem(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))) }
            }
        }
    }

    /** After hiding/unhiding: refresh home, and if All apps was open, rebuild it in place so you can keep going. */
    private fun afterHideChange() {
        val fromAllApps = allApps != null
        val index = currentAllAppsIndex
        closeAll()
        render()
        if (fromAllApps) openAllApps(allAppsShowHidden && store.hidden.isNotEmpty(), index)
    }

    // ---------------------------------------------------------------- settings

    private fun npValue() = when {
        store.nowPlaying == "off" -> "Off"
        !NowPlaying.canShow(this) -> "Needs access"
        else -> "On"
    }
    private fun scenesName() = Themes.presetOf(store.themes)?.name ?: "Custom"

    /** Topics, then each topic's settings in the same panel. The view stays live beside it. */
    private fun openSettings() = openPage("Settings") { p ->
        SelfUpdate.available?.let { u ->
            p.put(richRow("Update to ${u.versionName}", titleColor = ACCENT).apply { setOnClickListener { openUpdate(u) } })
        }
        p.action("Background", sub = "Scenes, quality") { openPage("Background", fill = ::fillBackground) }
        p.action("Clock and screen", sub = "Clock, fade, burn-in") { openPage("Clock and screen", fill = ::fillScreen) }
        p.action("Screensaver", sub = if (Saver.isDrift(this)) "Drift, when an app is left alone" else "Use Drift when an app is left alone") {
            openPage("Screensaver", fill = ::fillSaver)
        }
        p.action("Music", sub = "Now playing") { openPage("Music", fill = ::fillMusic) }
        p.action("Home and apps", sub = "Home button, hidden apps") { openPage("Home and apps", fill = ::fillHomeApps) }
        p.action("System", sub = "Updates, Android settings") { openPage("System", fill = ::fillSystem) }
    }

    private fun fillBackground(p: LinearLayout) {
        p.action("Scenes", scenesName()) { openScenes() }
        p.choice("Background", listOf("aerial" to "Video", "still" to "Still", "plain" to "Plain"), store.background) {
            store.background = it
            stage.aerial.stop(); stage.aerial.start()
        }
        p.choice("Video quality", listOf("1080" to "1080p", "4k" to "4K"), store.quality) { store.quality = it; stage.skip() }
        p.onOff("Match time of day", store.matchTime) { store.matchTime = it }
        p.action("Next view") { stage.skip() }
        p.note("1080p is lightest. On a Chromecast, 4K can stutter.")
    }

    private fun fillScreen(p: LinearLayout) {
        p.choice("Clock", listOf("system" to "TV's setting", "24" to "24-hour", "12" to "12-hour"), store.clock) { store.clock = it; stage.updateClock() }
        p.choice("Clock font", Fonts.styles.map { it to Fonts.names[it]!! }, store.font) { store.font = it; stage.applyFont() }
        p.choice("Fade after", listOf(20 to "20 s", 45 to "45 s", 120 to "2 min", 300 to "5 min", 0 to "Never"), store.ambientSeconds) { store.ambientSeconds = it }
        p.choice("Fade to", listOf("aerial" to "The view", "dim_music" to "Dark with music", "dim" to "Dark"), store.fadeTo) { store.fadeTo = it }
        p.onOff("Burn-in protection", store.burnIn) { store.burnIn = it; stage.pixelShift() }
        p.choice("Stay on at home", listOf(0 to "Off", 1 to "1 h", 4 to "4 h", 8 to "8 h"), store.stayOnHours) { store.stayOnHours = it; holdScreen() }
        p.note("Dark leaves only the song and a faint clock. After Stay on at home, the TV's own screensaver and sleep timer take over.")
    }

    private fun fillSaver(p: LinearLayout) {
        val on = Saver.isDrift(this)
        if (Saver.canSwitch(this)) p.onOff("Use Drift", on) { want ->
            if (!Saver.use(this, want)) say("Android didn't allow that")
        }
        else if (on) p.action("Use Drift", "On") { openSaverSetup() }
        else p.action("Use Drift", "Set up") { openSaverSetup() }
        p.choice("Show", listOf("all" to "Everything", "clock" to "Clock only", "view" to "Only the view"), store.saverShow) { store.saverShow = it }
        p.action("Preview") { closeAll(); fade(saver = true) }
        p.note("Starts when another app is left alone. Left or Right shows another view, Home opens Drift, and any other button goes back to your app.")
        p.note("How long the TV waits is set in Android.")
    }

    /**
     * Two ways to choose Drift: Android's own menu, where the TV has one, or one command that lets
     * Drift switch itself. While this is open Drift watches for either, and finishes the job.
     */
    private fun openSaverSetup() {
        val watch = object : Runnable {
            var could = Saver.canSwitch(this@MainActivity)
            override fun run() {
                if (!could && Saver.canSwitch(this@MainActivity)) {
                    Saver.use(this@MainActivity, true)
                    closeSheet()
                    return
                }
                main.postDelayed(this, 1000)
            }
        }
        openPage("Use Drift", onClose = { main.removeCallbacks(watch) }) { p ->
            val menu = Saver.menu(this)
            if (Saver.isDrift(this)) p.note("Drift is this TV's screensaver.", strong = true)
            if (menu != null) {
                p.note("Open Android's screensaver menu and choose Drift.", strong = true)
                p.action("Open the menu") { openSystem(menu) }
                p.note("Google TV hides other apps from that menu. If Drift isn't listed, run this once from a computer with adb, then switch it here from then on:")
            } else {
                p.note("This TV has no menu for choosing a screensaver. Run this once from a computer with adb. After that, it's a switch here in Drift:", strong = true)
            }
            p.note(Saver.GRANT, strong = true).typeface = android.graphics.Typeface.MONOSPACE
            p.note("Leave this open. Drift notices and turns itself on. It uses the permission only to change the screensaver.")
            p.action("Done") { closeSheet() }
        }
        main.postDelayed(watch, 1000)
    }

    private fun fillMusic(p: LinearLayout) {
        p.choice("Now playing", listOf("off" to "Off", "any" to "Any player", "qobuz" to "Qobuz only"), store.nowPlaying) {
            store.nowPlaying = it
            stage.startNowPlaying()
        }
        if (!NowPlaying.canShow(this)) p.action("Allow now playing", npValue()) { openAccessGuide() }
        p.note("Shows the song, artist and cover under the clock.")
    }

    private fun fillHomeApps(p: LinearLayout) {
        p.action("Home button", if (isHome()) "Opens Drift" else "Set up") { openHomeSetup() }
        if (store.hidden.isNotEmpty()) p.action("Show hidden apps", "${store.hidden.size}") { store.hidden = emptySet(); closeAll(); render() }
        p.note("Hold OK on any app to move it, hide it or make it a favourite.")
    }

    private fun fillSystem(p: LinearLayout) {
        if (SelfUpdate.supported) p.action("Check for updates", versionLabel()) { r ->
            r.setRowValue("Checking…")
            SelfUpdate.check(this, force = true) { u -> if (u != null) openUpdate(u) else r.setRowValue("Up to date") }
        }
        p.action("Android settings") { closeAll(); openSystem(Intent(Settings.ACTION_SETTINGS)) }
        // Diagnostics: where the video list came from, and the last thing that went wrong (if anything).
        p.note("Videos: ${Aerials.status}")
        Aerials.lastError?.let { p.note("Last video problem: $it") }
        CrashLog.last(this)?.let { p.note("Last crash: $it") }
    }

    private var currentAllAppsIndex = 0

    /**
     * All apps: every app except hidden ones, then a "Hidden apps" tile that reveals those (dimmed)
     * so they can be brought back. Hold OK on any app for its options.
     */
    private fun openAllApps(showHidden: Boolean = false, focusIndex: Int = 0) {
        allAppsShowHidden = showHidden
        val m = FrameLayout.LayoutParams.MATCH_PARENT
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(40), dp(56), 0)
            clipChildren = false; clipToPadding = false
            setBackgroundResource(R.drawable.window_bg)   // solid, so home doesn't show through
            isClickable = true; isFocusable = false
        }
        wrap.addView(label(24f).apply { text = "All apps"; setPadding(0, 0, 0, dp(10)) })
        val cols = 5
        val gapPx = dp(20)
        val tileW = (resources.displayMetrics.widthPixels - dp(112) - gapPx * (cols - 1)) / cols
        val tileH = tileW * 9 / 16
        val grid = GridLayout(this).apply { columnCount = cols; clipChildren = false; clipToPadding = false; setPadding(0, dp(12), 0, dp(50)) }
        val hidden = store.hidden
        val visible = AppRepo.apps.filter { it.pkg !in hidden }
        val shownHidden = if (showHidden) AppRepo.apps.filter { it.pkg in hidden } else emptyList()
        val tiles = ArrayList<View>()
        fun place(v: Tile) {
            val i = tiles.size
            tiles += v
            v.onFocusChangeListener = View.OnFocusChangeListener { _, f -> if (f) currentAllAppsIndex = i }
            grid.addView(v, GridLayout.LayoutParams().apply {
                width = tileW; height = tileH
                if (i % cols != 0) leftMargin = gapPx
                if (i >= cols) topMargin = dp(38)   // room for the name under the tile above
            })
        }
        for (a in visible + shownHidden) {
            val isHidden = a.pkg in hidden
            place(Tile(this, a.pkg, if (isHidden) "${a.label} (hidden)" else a.label, a.banner, a.icon, tileW, tileH,
                tint = a.tint, rest = if (isHidden) 0.72f else if (a.dim) 0.6f else 0.28f).apply {
                setOnClickListener { closeAll(); launch(a.pkg, null) }
                setOnLongClickListener { appOptions(a.pkg); true }
            })
        }
        if (hidden.isNotEmpty()) {
            val name = if (showHidden) "Hide them again" else "Hidden apps (${hidden.size})"
            val at = tiles.size
            place(Tile(this, "glyph:hidden", name, null, getDrawable(R.drawable.ic_grid), tileW, tileH).apply {
                setOnClickListener { closeAll(); openAllApps(!showHidden, at) }
            })
        }
        wrap.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(24))
            clipChildren = false; clipToPadding = false; isFocusable = false; addView(grid)
        }, LinearLayout.LayoutParams(m, m))
        val s = Sheet(wrap, currentFocus, side = false, hidesHome = false)
        push(s)
        allApps = s
        wrap.alpha = 0f
        root.addView(wrap, root.indexOfChild(side), FrameLayout.LayoutParams(m, m))
        wrap.animate().alpha(1f).setDuration(Motion.FOCUS).start()
        tiles.getOrNull(focusIndex.coerceIn(0, (tiles.size - 1).coerceAtLeast(0)))?.let { t -> t.post { if (sheets.lastOrNull() === s) t.requestFocus() } }
    }

    // ---------------------------------------------------------------- home screen setup (no ADB)

    private val roleRequest = 41
    private var awaitingHome = false

    /** Home button opens Drift: it's the resolved HOME app, or the Home-button helper is on. */
    private fun isHome(): Boolean = isDefaultHome() || HomeGuard.isOn(this)

    private fun isDefaultHome(): Boolean =
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName == packageName

    private fun roleIntent(): Intent? {
        if (android.os.Build.VERSION.SDK_INT < 29) return null
        val rm = getSystemService(android.app.role.RoleManager::class.java) ?: return null
        if (!rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) || rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) return null
        return rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME).takeIf { it.resolveActivity(packageManager) != null }
    }

    /**
     * The wizard. Two routes, both done with the remote:
     *  1. Ask Android to make Drift the default home app (some TV builds honour this; Google TV ignores it).
     *  2. Turn on "Drift Home button" in Accessibility. Works on Google TV and the Shield: whenever
     *     the built-in home screen appears, Drift comes straight back.
     */
    private fun openHomeSetup() {
        store.setupSeen = true
        openPage("Home button") { p ->
            val default = isDefaultHome()
            val guard = HomeGuard.isOn(this)
            p.note(when {
                default -> "Drift is your home screen. The Home button opens it."
                guard -> "The Home button opens Drift. You may see the old home screen for a split second before Drift comes back."
                else -> "Make the Home button on your remote open Drift instead of the built-in home screen. No computer needed."
            }, strong = true)
            if (!default) {
                roleIntent()?.let { intent ->
                    p.action("Set Drift as the home app") {
                        awaitingHome = true
                        runCatching { startActivityForResult(intent, roleRequest) }
                    }
                }
                if (!guard) {
                    p.note("Then turn on the Home button helper. On the screen that opens, choose “Drift Home button”, switch it on and press Back.")
                    p.action("Turn on the Home button helper") { awaitingHome = true; openAccessibility() }
                    p.note("Not listed there? On the Shield: Settings, Device Preferences, Accessibility. On Google TV: Settings, System, Accessibility.")
                    p.note("Switch greyed out? In Android settings, open Apps, Drift, the ⋮ menu, then Allow restricted settings.")
                }
            }
            p.action(if (isHome()) "Done" else "Not now") { closeSheet() }
        }
    }

    @Deprecated("Activity result for the home-role request.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == roleRequest) checkHomeSetup()
    }

    /** Back from Android settings: if it worked, say so and close the wizard. Otherwise it shows the step still left. */
    private fun checkHomeSetup() {
        if (!awaitingHome || !isHome()) return
        awaitingHome = false
        closeAll()
        say("The Home button now opens Drift")
    }

    // ---------------------------------------------------------------- scenes (themes)

    /** Colour swatches standing in for thumbnails, as in mock-up C-scenes-presets.png. */
    private fun presetSwatch(id: String): View = when (id) {
        "everything" -> swatch(intArrayOf(0xFF3F6B3A.toInt(), 0xFF2B8FB3.toInt(), 0xFF3B3F63.toInt(), 0xFF0A1430.toInt()), GradientDrawable.Orientation.LEFT_RIGHT)
        "earth" -> swatch(intArrayOf(0xFF3F6B3A.toInt(), 0xFF2B8FB3.toInt()))
        "city" -> swatch(intArrayOf(0xFF12182A.toInt(), 0xFFF2A65A.toInt()))
        "space" -> swatch(intArrayOf(0xFF2B6FD6.toInt(), 0xFF0A1430.toInt(), 0xFF02040A.toInt()), GradientDrawable.Orientation.BOTTOM_TOP)
        "calm" -> swatch(intArrayOf(0xFF6A2CA8.toInt(), 0xFFD1491F.toInt()))
        else -> swatch(intArrayOf(0x14FFFFFF, 0x14FFFFFF), glyph = "⋯")
    }

    /** "244 videos from Apple, Amazon and Jetson Creative." */
    private fun sourcesLine(): String {
        val loaded = Aerials.sourceCounts().keys.filter { it != "your files" && it != "built-in" }
        val on = loaded.filter { it !in store.sourcesOff }
        if (loaded.isEmpty()) return "Loading the video lists…"
        val c = Aerials.themeCounts(store)
        val from = if (on.size <= 1) on.joinToString() else on.dropLast(1).joinToString(", ") + " and " + on.last()
        return "${store.themes.sumOf { c[it] ?: 0 }} videos from $from."
    }

    /** One press picks a mood, and the view beside the panel changes to it. Custom has the themes and sources. */
    private fun openScenes() = openPage("Scenes") { p ->
        val marks = ArrayList<Pair<Mark, () -> Boolean>>()
        val line = label(14f, alpha = 0.66f, shadow = false).apply { setPadding(dp(16), dp(12), dp(16), 0); text = sourcesLine() }
        for (pre in Themes.presets) {
            val isOn = { store.themes == pre.themes }
            val mark = Mark(this, round = true).apply { on = isOn() }
            marks += mark to isOn
            p.put(richRow(pre.name, pre.about, lead = presetSwatch(pre.id), mark = mark).apply {
                setOnClickListener {
                    store.themes = pre.themes
                    Aerials.applyThemes(store); stage.skip()
                    marks.forEach { (m, on) -> m.on = on() }
                    line.text = sourcesLine()
                }
            })
        }
        val customOn = { Themes.presetOf(store.themes) == null }
        val customMark = Mark(this, round = true).apply { on = customOn() }
        marks += customMark to customOn
        p.put(richRow("Custom", "Pick themes and sources", lead = presetSwatch("custom"), mark = customMark).apply {
            setOnClickListener { openCustomScenes() }
        })
        p.addView(line)
    }

    /** A tick box per theme, with where its videos come from, then one per source. */
    private fun openCustomScenes() {
        fun short(name: String) = name.substringBefore(' ')   // "Jetson Creative" -> "Jetson"
        val before = store.themes to store.sourcesOff
        openPage("Custom scenes", onClose = { if (before != store.themes to store.sourcesOff) stage.skip() }) { p ->
            val bySource = Aerials.themeSourceCounts()
            val counts = ArrayList<Pair<LinearLayout, () -> String>>()
            for (t in Themes.all) {
                val from = bySource[t.id].orEmpty()
                val count = { "${from.filterKeys { it !in store.sourcesOff }.values.sum()}" }
                val sub = from.entries.sortedByDescending { it.value }.joinToString(", ") { "${short(it.key)} ${it.value}" }.ifEmpty { "No videos" }
                val box = Mark(this, round = false).apply { on = t.id in store.themes }
                val row = richRow(t.name, sub, value = count(), lead = box)
                row.setOnClickListener {
                    val now = store.themes.toMutableSet()
                    if (t.id in now) { if (now.size > 1) now -= t.id } else now += t.id   // keep at least one
                    store.themes = now
                    box.on = t.id in now
                    Aerials.applyThemes(store)
                }
                p.put(row)
                counts += row to count
            }
            val sources = Aerials.sourceCounts().filterKeys { it != "your files" && it != "built-in" }
            if (sources.size > 1) {
                p.addView(label(17f, shadow = false).apply { text = "Sources"; setPadding(dp(16), dp(20), dp(16), dp(6)) })
                for ((name, n) in sources) {
                    val box = Mark(this, round = false).apply { on = name !in store.sourcesOff }
                    p.put(richRow(name, value = "$n", lead = box).apply {
                        setOnClickListener {
                            val off = store.sourcesOff.toMutableSet()
                            if (name in off) off -= name
                            else if (sources.keys.count { it !in off } > 1) off += name   // keep at least one
                            store.sourcesOff = off
                            box.on = name !in off
                            counts.forEach { (r, c) -> r.setRowValue(c()) }   // theme totals depend on the sources
                            Aerials.applyThemes(store)
                        }
                    })
                }
            }
        }
    }

    // ---------------------------------------------------------------- self-update (sideload variant)

    private fun versionLabel(): String = runCatching { "Drift " + packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("Drift")

    /** Quiet check (at most every 6 h). A new version is mentioned once on the home screen, then lives in Settings. */
    private fun checkForUpdate(force: Boolean) {
        if (!SelfUpdate.supported) return
        SelfUpdate.check(this, force) { u ->
            if (u == null || sheets.isNotEmpty()) return@check
            val prefs = getSharedPreferences("drift", MODE_PRIVATE)
            if (prefs.getLong("update_hinted", 0) == u.versionCode) return@check
            prefs.edit().putLong("update_hinted", u.versionCode).apply()
            say("Drift ${u.versionName} is ready in Settings")
        }
    }

    private fun openUpdate(u: Update) = openPage("Update") { p ->
        p.note("Drift ${u.versionName} is available. You have ${versionLabel().removePrefix("Drift ")}.", strong = true)
        if (u.notes.isNotBlank()) p.note(u.notes)
        val status = p.note("Android will ask you to confirm the install. Your settings are kept.")
        p.action("Update now") { SelfUpdate.install(this, u) { msg -> status.text = msg } }
        p.action("Later") { closeSheet() }
    }

    // ---------------------------------------------------------------- now playing access

    private var awaitingGrant = false

    /** The Android screens that can grant notification access, most direct first. Only ones this TV has. */
    private fun accessIntents(): List<Intent> {
        val me = ComponentName(this, MediaListener::class.java).flattenToString()
        val list = mutableListOf<Intent>()
        if (android.os.Build.VERSION.SDK_INT >= 30) list += Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me)
        list += Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        list += Intent("android.settings.MANAGE_SPECIAL_APP_ACCESS_SETTINGS")
        return list.filter { it.resolveActivity(packageManager) != null }
    }

    /**
     * A short explainer, then straight into Android's Notification access screen with Drift selected.
     * When you come back, Drift checks again and turns now playing on by itself.
     */
    private fun openAccessGuide() = openPage("Now playing") { p ->
        val lowRam = getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
        val intents = accessIntents()
        p.note("To show what's playing, Android needs you to give Drift “notification access”. " +
            "Drift reads only the track, artist and cover. It never reads your notifications.", strong = true)
        if (lowRam || intents.isEmpty()) {
            // No notification-access screen on this TV (the Shield): use the Home button helper,
            // which picks up the player link from music notifications instead.
            p.note("This TV has no screen for that, so Drift uses its Home button helper instead. " +
                "In Accessibility, choose “Drift Home button”, switch it on and press Back.")
            p.action("Turn on the Home button helper") { awaitingGrant = true; openAccessibility() }
            p.note("On the Shield: Settings, Device Preferences, Accessibility. On Google TV: Settings, System, Accessibility. " +
                "If music is already playing, pause and play it once so Drift picks it up.")
            if (!lowRam) p.note("Or, once from a computer: " + NowPlaying.GRANT)
        } else {
            p.note("Choose Drift on the next screen, switch it on and press Back.")
            p.action("Open notification access") {
                for (i in intents) if (openSystem(i)) { awaitingGrant = true; break }
            }
        }
        p.action("Not now") { closeSheet() }
    }
}
