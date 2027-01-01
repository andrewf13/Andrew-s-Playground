package com.drift.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** The only animation lengths in Drift (docs/DESIGN.md). What you press answers fast; only what you didn't ask for is slow. */
object Motion {
    const val FOCUS = 120L
    const val SETTLE = 220L
    const val FADE = 1200L
    const val BREATHE = 4000L
    /** The one exception: night mode's fade to black, slow enough not to look like the TV switching off. */
    const val NIGHT = 2500L
    val out = DecelerateInterpolator(2.2f)
}

fun Context.label(sizeSp: Float, medium: Boolean = false, alpha: Float = 1f, shadow: Boolean = true) = TextView(this).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    setTextColor(Color.WHITE)
    this.alpha = alpha
    if (shadow) setShadowLayer(dp(10).toFloat(), 0f, dp(1).toFloat(), 0x80000000.toInt())
    includeFontPadding = false
}

/**
 * The one view Drift has: the aerial with the clock, date, song and place over it. The home screen
 * and the screensaver each hold a Stage, so they can't drift apart, and the clock sits in the same
 * spot in both. Everything else (shelf, settings) arrives on top of it.
 */
@SuppressLint("ViewConstructor")
class Stage(ctx: Context, private val store: Store, private val onHome: Boolean) : FrameLayout(ctx) {

    /** PANEL: settings are open beside the view. SAVER: faded, showing what Settings > Screensaver says. */
    enum class Mode { HOME, PANEL, FADED, SAVER }

    companion object {
        /** Where the burn-in movement last put the clock, so it doesn't jump between screensaver and home. */
        private var shiftX = 0f
        private var shiftY = 0f
    }

    var mode = Mode.HOME
        private set
    val faded get() = mode == Mode.FADED || mode == Mode.SAVER
    var running = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var dimmed = false
    private var playing = true
    private var hasTrack = false
    private var minutes = 0
    private val nowPlaying = NowPlaying(ctx) { showTrack(it) }

    val aerial = AerialView(ctx, store) { showPlace(it) }
    private val scrimTop = View(ctx).apply { setBackgroundResource(R.drawable.scrim_top) }
    private val scrimLeft = View(ctx).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = ctx.dp(430).toFloat()
            setGradientCenter(0f, 99f / 540f)   // the glow must end inside this view, or its edge shows as a line
            colors = intArrayOf(0x80041017.toInt(), 0x00041017)
        }
    }
    private val scrimBottom = View(ctx).apply { setBackgroundResource(R.drawable.scrim) }
    private val dimLayer = View(ctx).apply { setBackgroundColor(Color.BLACK); alpha = 0f }
    private val header = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val clock = ctx.label(76f)
    private val date = ctx.label(16f, alpha = 0.85f).apply { setPadding(ctx.dp(3), ctx.dp(8), 0, 0) }
    private val nowBox = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE; alpha = 0f
        setPadding(ctx.dp(3), ctx.dp(28), 0, 0)
    }
    private val nowArt = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, v.context.dp(6).toFloat())
        }
    }
    private val nowTitle = marquee(ctx.label(17f, medium = true))
    private val nowArtist = marquee(ctx.label(15f, alpha = 0.8f)).apply { setPadding(0, ctx.dp(4), 0, 0) }
    private val corner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
    private val net = ctx.label(14f).apply { compoundDrawablePadding = ctx.dp(7); gravity = Gravity.END }
    private val place = ctx.label(14f, alpha = 0f).apply {
        setPadding(0, ctx.dp(8), 0, 0); gravity = Gravity.END; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
    }

    init {
        val m = LayoutParams.MATCH_PARENT
        val w = LayoutParams.WRAP_CONTENT
        clipChildren = false
        addView(aerial, LayoutParams(m, m))
        addView(scrimTop, LayoutParams(m, ctx.dp(220), Gravity.TOP))
        addView(scrimLeft, LayoutParams(ctx.dp(440), ctx.dp(540), Gravity.TOP or Gravity.START))
        addView(scrimBottom, LayoutParams(m, ctx.dp(330), Gravity.BOTTOM))
        addView(dimLayer, LayoutParams(m, m))

        header.addView(clock); header.addView(date)
        nowBox.addView(nowArt, LinearLayout.LayoutParams(ctx.dp(52), ctx.dp(52)).apply { rightMargin = ctx.dp(14) })
        // Both lines get the same fixed width (so one can't clip the other); long text scrolls.
        val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        words.addView(nowTitle, LinearLayout.LayoutParams(ctx.dp(420), w))
        words.addView(nowArtist, LinearLayout.LayoutParams(ctx.dp(420), w))
        nowBox.addView(words)
        header.addView(nowBox)
        addView(header, LayoutParams(w, w, Gravity.TOP or Gravity.START).apply { leftMargin = ctx.dp(56); topMargin = ctx.dp(40) })

        // Fixed width, pinned to the right edge: a longer time or place name can't move it.
        net.visibility = if (onHome) View.VISIBLE else View.INVISIBLE
        corner.addView(net, LinearLayout.LayoutParams(w, w).apply { gravity = Gravity.END })
        corner.addView(place, LinearLayout.LayoutParams(m, w))
        addView(corner, LayoutParams(ctx.dp(320), w, Gravity.TOP or Gravity.END).apply { rightMargin = ctx.dp(56); topMargin = ctx.dp(50) })

        applyFont()
        updateClock()
    }

    /** One line that scrolls slowly when it doesn't fit, with soft faded edges; still when it does. */
    private fun marquee(v: TextView) = v.apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.MARQUEE
        marqueeRepeatLimit = -1
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(context.dp(24))
        isSelected = true          // marquee runs without the view needing focus
    }

    // ---------------------------------------------------------------- running

    /** Start the video, clock and song. [asSaver] opens straight into the screensaver's look. */
    fun resume(asSaver: Boolean = false) {
        if (running) return
        running = true
        context.registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock()
        header.animate().cancel()
        header.translationX = shiftX; header.translationY = shiftY
        startNowPlaying()
        if (asSaver) {
            // Decided before the video starts, so night mode never flashes a bright picture first.
            mode = Mode.SAVER
            dimmed = wantsDim()
            light(0)
        }
        if (!dimmed) aerial.start()
        if (onHome) probeNet()
    }

    /** Stop everything and release the decoder. The last frame stays on screen. */
    fun pause() {
        if (!running) return
        running = false
        runCatching { context.unregisterReceiver(tick) }
        main.removeCallbacksAndMessages(null)
        shiftX = header.translationX; shiftY = header.translationY
        nowPlaying.stop()
        aerial.stop()
    }

    // ---------------------------------------------------------------- what shows

    /** Night mode instead of the aerial: always, or only while something is playing (Settings > Fade to). */
    private fun wantsDim() = when (store.fadeTo) {
        "dim" -> true
        "dim_music" -> hasTrack
        else -> false
    }

    /** @return false when there's nothing to fade to (a plain background). */
    fun fade(saver: Boolean): Boolean {
        val dim = wantsDim()
        if (store.background == "plain" && !saver && !dim) return false
        mode = if (saver) Mode.SAVER else Mode.FADED
        setDimmed(dim)
        light(if (dim) Motion.NIGHT else Motion.FADE)
        pixelShift()
        return true
    }

    fun wake(panel: Boolean = false) {
        val was = faded
        mode = if (panel) Mode.PANEL else Mode.HOME
        setDimmed(false)
        light(Motion.SETTLE)
        if (was) pixelShift()   // ease back from the wide movement
    }

    private val stopWhenDark = Runnable { if (dimmed) aerial.stop() }

    private fun setDimmed(on: Boolean) {
        if (dimmed == on) return
        dimmed = on
        main.removeCallbacks(stopWhenDark)
        if (on) main.postDelayed(stopWhenDark, Motion.NIGHT) else if (running) aerial.start()
    }

    /** Every element's brightness for the current [mode], in one place. */
    private fun light(ms: Long) {
        val show = if (mode == Mode.SAVER) store.saverShow else "all"
        val rest = if (store.burnIn) 0.72f else 0.9f   // dimmer static text ages OLED pixels more slowly
        fun to(v: View, a: Float) = v.animate().alpha(a).setDuration(ms).setInterpolator(Motion.out).start()
        to(clock, if (show == "view") 0f else if (dimmed) 0.16f else if (faded) rest else 1f)
        to(date, if (show == "view" || dimmed) 0f else if (faded) rest else 0.9f)
        to(nowBox, nowAlpha())
        to(net, if (mode == Mode.HOME) 0.9f else 0f)
        to(place, placeAlpha())
        to(scrimTop, if (show == "view") 0f else 1f)
        to(scrimLeft, if (show == "view") 0f else 1f)
        to(scrimBottom, if (mode == Mode.HOME) 1f else 0f)
        to(dimLayer, if (dimmed) 1f else 0f)
    }

    private fun placeAlpha() = if (mode == Mode.PANEL || dimmed || (mode == Mode.SAVER && store.saverShow != "all")) 0f else 0.8f

    /** Full while playing, dimmer when paused, faint at night. */
    private fun nowAlpha(): Float =
        if (!hasTrack || (mode == Mode.SAVER && store.saverShow != "all")) 0f
        else (if (playing) 1f else 0.55f) * (if (dimmed) 0.32f else 1f)

    /**
     * OLED burn-in protection: every minute the clock block and the corner text move to a new random
     * spot, a few dp in use and much further once faded. It takes four seconds, so nobody notices.
     */
    fun pixelShift() {
        fun move(v: View, x: Float, y: Float) =
            v.animate().translationX(x).translationY(y).setDuration(Motion.BREATHE).start()
        if (!store.burnIn) { move(header, 0f, 0f); move(corner, 0f, 0f); return }
        fun r(range: Int) = (Math.random().toFloat() * 2f - 1f) * context.dp(range)
        val big = if (dimmed) 60 else if (faded) 34 else 8
        val small = if (faded) 12 else 4
        move(header, r(big), r(big).coerceAtLeast(-context.dp(24).toFloat()))
        move(corner, r(small), r(small))
    }

    // ---------------------------------------------------------------- clock

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            updateClock()
            if (i.action != Intent.ACTION_TIME_TICK) return
            pixelShift()
            // A paused "still" frame is static content too: swap it for a new view every 5 minutes.
            if (++minutes % 5 == 0 && store.background == "still" && store.burnIn) aerial.skip()
        }
    }

    fun applyFont() {
        val f = Fonts.get(context, store.font)
        clock.typeface = f.clock; clock.letterSpacing = f.clockSpacing
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, f.clockSp)
    }

    fun updateClock() {
        val h24 = when (store.clock) { "24" -> true; "12" -> false; else -> DateFormat.is24HourFormat(context) }
        val now = Date()
        clock.text = DateFormat.format(if (h24) "H:mm" else "h:mm", now)
        date.text = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now)
    }

    private fun showPlace(name: String) {
        place.animate().cancel()
        place.alpha = 0f
        place.text = name
        place.animate().alpha(placeAlpha()).setDuration(Motion.FADE).start()
    }

    /** Another view, now. The place name goes at once, so the press is seen to land while the next one loads. */
    fun skip() {
        place.animate().cancel()
        place.animate().alpha(0f).setDuration(Motion.FOCUS).start()
        aerial.skip()
    }

    // ---------------------------------------------------------------- now playing

    fun startNowPlaying() {
        nowPlaying.stop()
        if (store.nowPlaying == "off" || !nowPlaying.start(qobuzOnly = store.nowPlaying == "qobuz")) showTrack(null)
    }

    private fun showTrack(t: Track?) {
        hasTrack = t != null
        if (t == null) {
            if (nowBox.visibility == View.VISIBLE)
                nowBox.animate().alpha(0f).setDuration(Motion.SETTLE).withEndAction { nowBox.visibility = View.GONE }.start()
            return
        }
        playing = t.playing
        nowBox.animate().cancel()
        // A new song fades in from nothing. Setting it at once means no later animation can lose it.
        if (nowBox.visibility != View.VISIBLE || nowTitle.text.toString() != t.title) nowBox.alpha = 0f
        nowTitle.text = t.title
        nowArtist.text = t.subtitle
        nowArt.setImageBitmap(t.art)
        nowArt.visibility = if (t.art != null) View.VISIBLE else View.GONE
        nowBox.visibility = View.VISIBLE
        nowBox.animate().alpha(nowAlpha()).setDuration(Motion.SETTLE).start()
        // Music that starts once the screen has faded dims it too. It never brightens again by itself.
        if (running && faded && !dimmed && wantsDim()) { setDimmed(true); light(Motion.NIGHT) }
    }

    // ---------------------------------------------------------------- network

    private fun probeNet() {
        if (!running) return
        io.execute {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            val kind = when {
                caps == null -> null
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi‑Fi"
                else -> "Online"
            }
            // Best of three TCP handshakes: one slow sample (Wi-Fi power save waking up) shouldn't read as lag.
            val ms = if (kind == null) null else (1..3).mapNotNull {
                runCatching {
                    val t0 = System.nanoTime()
                    Socket().use { s -> s.connect(InetSocketAddress("1.1.1.1", 443), 2000) }
                    ((System.nanoTime() - t0) / 1_000_000).toInt()
                }.getOrNull()
            }.minOrNull()
            main.post {
                val (txt, colour) = when {
                    kind == null -> "Offline" to 0xFFFF5A5F.toInt()
                    ms == null -> "$kind, no internet" to 0xFFFFB443.toInt()
                    else -> "$kind, $ms ms" to if (ms < 60) 0xFF4BE08A.toInt() else 0xFFFFB443.toInt()
                }
                net.text = txt
                val dot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colour); setSize(context.dp(7), context.dp(7)) }
                net.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
                if (running) main.postDelayed({ probeNet() }, 30_000)
            }
        }
    }
}
