package com.drift.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max

class Clip(
    val label: String,
    val h264: String?,
    val sdr1080: String?,
    val sdr4k: String?,
    /** Scene tag from the source's own list: nature, sea, beach, city, space, patterns, fire… */
    val scene: String = "",
    /** day, night, sunrise or sunset ("" = unknown). */
    val time: String = "",
    /** Which source it came from (for the status line). */
    val source: String = "",
) {
    fun url(quality: String): String? =
        (if (quality == "4k") sdr4k ?: sdr1080 ?: h264 else h264 ?: sdr1080 ?: sdr4k)?.let(Aerials::secure)
}

/**
 * What people choose in Settings → Scenes. Each theme is a set of the scene tags the sources
 * themselves use, so videos from every source mix freely: losing one source (as Apple's feed
 * went dark in Dec 2026) just means fewer clips, never a blank screen.
 */
object Themes {
    class Theme(val id: String, val name: String, val scenes: Set<String>)

    val all = listOf(
        Theme("nature", "Nature", setOf("nature", "landscape", "countryside", "waterfall", "forest", "mountain")),
        Theme("sea", "Sea & beaches", setOf("sea", "beach", "underwater", "ocean")),
        Theme("city", "Cities", setOf("city", "cityscape")),
        Theme("space", "Space", setOf("space")),
        Theme("patterns", "Abstract", setOf("patterns", "abstract")),
        Theme("fire", "Fireplace", setOf("fire")),
    )
    val defaults = setOf("nature", "sea", "city", "space")

    /**
     * One-press choices on the Scenes screen (mock-up C). Anything else shows as Custom.
     * Everything is the four main themes (as in the mock-up and the defaults), so a new user sees
     * Everything ticked. Abstract and Fireplace are under Calm.
     */
    class Preset(val id: String, val name: String, val about: String, val themes: Set<String>)
    val presets = listOf(
        Preset("everything", "Everything", "Nature, sea, cities and space", defaults),
        Preset("earth", "Earth & sea", "Nature and beaches", setOf("nature", "sea")),
        Preset("city", "Cities", "Skylines, day and night", setOf("city")),
        Preset("space", "Space", "Earth from orbit, night skies", setOf("space")),
        Preset("calm", "Calm", "Abstract patterns and fireplace", setOf("patterns", "fire")),
    )
    fun presetOf(themes: Set<String>): Preset? = presets.firstOrNull { it.themes == themes }

    fun themeOf(scene: String): String = all.firstOrNull { scene.lowercase() in it.scenes }?.id ?: "nature"
}

/**
 * Aerial videos from several free sources, mixed and filtered by theme.
 *
 * Sources use the open "Aerial source" format (an entries.json of videos, each with url-1080-H264 /
 * url-1080-SDR / url-4K-SDR, a scene and a timeOfDay). The list of sources is built in, and can be
 * replaced without an app update by downloads/drift-sources.json on Andrew's Playground (same
 * shape as [builtInSources]). Each source is fetched and cached on its own (weekly), so one going
 * down doesn't affect the others.
 *
 * Videos you copy into Android/data/com.drift.launcher/files/Aerials are played instead of all
 * sources, with no network at all.
 */
object Aerials {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val WEEK = 7L * 24 * 3600 * 1000
    private const val SOURCES_FEED = "https://andrewf13.github.io/Andrew-s-Playground/downloads/drift-sources.json"
    const val AERIAL_DREAM = "com.codingbuffalo.aerialdream"

    class Source(val id: String, val name: String, val entries: String?, val license: String?)

    /**
     * Built-in sources. "apple" is special: Apple's clips come over HTTPS (Apple Root CA, trusted
     * for apple.com in network_security.xml), with scene tags from Aerial Views' copy of Apple's
     * tvOS 26 list, else Apple's own manifests, else the list bundled in an installed Aerial Dream.
     * Robin Fourcade's collection is left out on purpose.
     */
    private val builtInSources = listOf(
        Source("amazon", "Amazon", "https://raw.githubusercontent.com/theothernt/AerialViews/master/app/src/main/res/raw/fireos8.json", null),
        Source("jetson", "Jetson Creative", "https://raw.githubusercontent.com/glouel/AerialCommunity/master/entries.json", "https://jetsoncreative.com/aeriallicense"),
        Source("apple", "Apple", null, null),
    )

    /** Aerial Views' scene-tagged copy of Apple's tvOS 26 list (Apple's own manifests have no scene tags). */
    private const val APPLE_TAGGED = "https://raw.githubusercontent.com/theothernt/AerialViews/master/app/src/main/res/raw/tvos26.json"

    private val appleManifests = listOf(
        "https://sylvan.apple.com/Aerials/resources-13.tar",
        "https://sylvan.apple.com/Aerials/resources-15.tar",
        "https://sylvan.apple.com/Aerials/resources-16.tar",
        "https://sylvan.apple.com/Aerials/2x/entries.json",
    )

    /** Last resort if every source and cache fails: a few community clips (GitHub-hosted). */
    private val fallback = listOf(
        Clip("Oregon", "https://github.com/glouel/AerialCommunity/releases/download/mw2-1080p-h264/video_inspire_oregon_lone-ranch-beach_00001.1080-h264.mov", null, null, "beach", "day", "built-in"),
    )

    @Volatile private var allClips: List<Clip> = emptyList()
    @Volatile private var clips: List<Clip> = emptyList()
    private var order = ArrayDeque<Clip>()
    @Volatile private var loading = false
    @Volatile private var degradedAt = 0L

    /** One line for the settings sheet, so a failure is visible on the TV. */
    @Volatile var status: String = "Loading…"
        private set
    @Volatile var lastError: String? = null
    /** Per-source result for the status line, e.g. "Amazon 112", "Apple ✗". */
    private val sourceStatus = LinkedHashMap<String, String>()

    /** Apple's CDN is HTTPS-only now: upgrade any old http:// Apple URL (AppleRelay then carries it to MediaPlayer). */
    fun secure(url: String): String =
        if (url.startsWith("http://") && (url.contains(".apple.com/") || url.contains(".apple.com:"))) "https://" + url.removePrefix("http://") else url

    // Source health this session: a source with failures and no successful clip is dropped.
    private val failsBySource = HashMap<String, Int>()
    private val goodSources = HashSet<String>()

    fun reportSuccess(c: Clip?) { c?.let { goodSources += it.source } }

    /** Two failed clips from a source that hasn't played anything this session: stop picking it. */
    fun reportFailure(c: Clip?, store: Store) {
        val src = c?.source ?: return
        if (src in goodSources || src == "your files") return
        val n = (failsBySource[src] ?: 0) + 1
        failsBySource[src] = n
        if (n >= 2 && allClips.any { it.source == src } && allClips.any { it.source != src }) {
            allClips = allClips.filter { it.source != src }
            synchronized(sourceStatus) { sourceStatus[src] = "✗ (not playing)" }
            applyThemes(store)
        }
    }

    /** Clip counts per theme from the sources that are switched on (for the Scenes sheet). */
    fun themeCounts(store: Store): Map<String, Int> {
        val off = store.sourcesOff
        return allClips.filter { it.source !in off }.groupingBy { Themes.themeOf(it.scene) }.eachCount()
    }

    /** Theme → source → clip count, across everything loaded (the checklist's "Apple 29 · Amazon 6" lines). */
    fun themeSourceCounts(): Map<String, Map<String, Int>> =
        allClips.groupBy { Themes.themeOf(it.scene) }.mapValues { (_, l) -> l.groupingBy { it.source }.eachCount() }

    /** Clip counts per loaded source, in load order (for the source ticks). */
    fun sourceCounts(): Map<String, Int> = allClips.groupingBy { it.source }.eachCount()

    /** Still one of the videos the current choices allow (see [LastFrame]). */
    fun allows(c: Clip) = clips.any { it === c }

    fun next(store: Store): Clip? {
        if (clips.isEmpty()) return null
        if (order.isEmpty()) order = ArrayDeque(clips.shuffled())
        if (store.matchTime) {
            val now = period()
            val i = order.indexOfFirst { it.time == "" || it.time == now }
            if (i >= 0) return order.removeAt(i)
            order = ArrayDeque(clips.shuffled())   // none left for this time: reshuffle and try once more
            order.indexOfFirst { it.time == now }.takeIf { it >= 0 }?.let { return order.removeAt(it) }
        }
        return order.removeFirst()
    }

    /** day / night / sunrise / sunset from the clock, matching the sources' timeOfDay tags. */
    private fun period(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return when (h) { in 5..7 -> "sunrise"; in 8..16 -> "day"; in 17..19 -> "sunset"; else -> "night" }
    }

    /** Re-filter after the theme choice changes (no refetch). */
    fun applyThemes(store: Store) {
        clips = filter(allClips, store); order.clear()
        updateStatus(store)
    }

    private fun filter(list: List<Clip>, store: Store): List<Clip> {
        val chosen = store.themes
        val off = store.sourcesOff
        val f = list.filter { it.source == "your files" || (Themes.themeOf(it.scene) in chosen && it.source !in off) }
        // Never go blank because of a too-narrow choice: relax the themes first, and the sources only as a last resort.
        return f.ifEmpty { list.filter { it.source !in off }.ifEmpty { list } }
    }

    private fun updateStatus(store: Store) {
        val names = Themes.all.filter { it.id in store.themes }.joinToString(", ") { it.name }
        status = "${clips.size} clips ($names) · " + sourceStatus.entries.joinToString(" · ") { "${it.key} ${it.value}" }
    }

    fun ensure(ctx: Context, store: Store, done: () -> Unit) {
        val retry = degradedAt != 0L && System.currentTimeMillis() - degradedAt > 60_000
        if (clips.isNotEmpty() && !retry) { done(); return }
        if (loading) { if (clips.isNotEmpty()) done(); return }
        if (clips.isNotEmpty()) done()   // keep playing what we have while we try again
        val hadClips = clips.isNotEmpty()
        loading = true
        val app = ctx.applicationContext
        io.execute {
            val local = localClips(app)
            val loaded = if (local.isNotEmpty()) {
                synchronized(sourceStatus) { sourceStatus.clear(); sourceStatus["Your files"] = "${local.size}" }
                local
            } else loadSources(app)
            val list = loaded.ifEmpty { fallback }
            main.post {
                degradedAt = if (list === fallback) System.currentTimeMillis() else 0L
                allClips = list
                clips = filter(list, store); order.clear(); loading = false
                updateStatus(store)
                if (!hadClips) done()
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Sources

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("drift_sources", Context.MODE_PRIVATE)

    private fun sources(ctx: Context): List<Source> {
        val p = prefs(ctx)
        val cached = p.getString("feed", null)
        val fresh = System.currentTimeMillis() - p.getLong("feed_ts", 0) < WEEK
        val text = if (cached != null && fresh) cached else
            runCatching { get(SOURCES_FEED) }.getOrNull()?.also { p.edit().putString("feed", it).putLong("feed_ts", System.currentTimeMillis()).apply() }
                ?: cached
        val parsed = text?.let { t -> runCatching {
            val a = JSONObject(t).getJSONArray("sources")
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                Source(o.getString("id"), o.optString("name", o.getString("id")),
                    o.optString("entries").takeIf { it.startsWith("http") }, o.optString("license").takeIf { it.startsWith("http") })
            } }
        }.getOrNull() }
        return parsed?.takeIf { it.isNotEmpty() } ?: builtInSources
    }

    private fun loadSources(ctx: Context): List<Clip> {
        val out = ArrayList<Clip>()
        val st = LinkedHashMap<String, String>()
        for (src in sources(ctx)) {
            val got = runCatching { loadSource(ctx, src) }.getOrElse { lastError = "${src.name}: ${it.message}"; emptyList() }
            st[src.name] = if (got.isEmpty()) "✗" else "${got.size}"
            out += got
        }
        synchronized(sourceStatus) { sourceStatus.clear(); sourceStatus.putAll(st) }
        return out.distinctBy { it.h264 ?: it.sdr1080 ?: it.sdr4k }
    }

    /**
     * One source: fresh cache, else fetch, else stale cache.
     * The keys are versioned (src_v2_) because 2.6 cached Aerial Dream's untagged Apple list and 2.7
     * kept using it, so every Apple clip showed as Nature. A cached list with no scene tags at all
     * is treated as stale for the same reason.
     */
    private fun loadSource(ctx: Context, src: Source): List<Clip> {
        val p = prefs(ctx)
        val key = "src_v2_${src.id}"
        val oldKey = "src_${src.id}"   // pre-2.8 cache: only a fallback, removed once a fresh list is saved
        fun read(k: String) = p.getString(k, null)?.let { runCatching { decode(it) }.getOrNull() }.orEmpty()
        val cached = read(key).ifEmpty { read(oldKey) }
        val tagged = cached.any { it.scene.isNotEmpty() }
        if (cached.isNotEmpty() && tagged && System.currentTimeMillis() - p.getLong("${key}_ts", 0) < WEEK) return cached
        val fetched = runCatching {
            if (src.id == "apple" && src.entries == null) fetchApple(ctx) else parse(get(src.entries!!) ?: "", src.name)
        }.onFailure { lastError = "${src.name}: ${it.javaClass.simpleName}: ${it.message}" }.getOrNull().orEmpty()
        if (fetched.isNotEmpty()) {
            p.edit().putString(key, encode(fetched)).putLong("${key}_ts", System.currentTimeMillis())
                .remove(oldKey).remove("${oldKey}_ts").apply()
            return fetched
        }
        return cached
    }

    /** Apple: Aerial Views' scene-tagged list, else Apple's live manifest (tar), else the list bundled in an installed Aerial Dream. */
    private fun fetchApple(ctx: Context): List<Clip> {
        val tagged = runCatching { get(APPLE_TAGGED)?.let { parse(it, "Apple") } }.getOrNull()
        if (!tagged.isNullOrEmpty()) return tagged
        for (url in appleManifests) {
            val json = runCatching { get(url) }.getOrNull() ?: continue
            val list = runCatching { parse(json, "Apple") }.getOrNull()
            if (!list.isNullOrEmpty()) return list
        }
        return fromAerialDream(ctx)
    }

    private fun localClips(ctx: Context): List<Clip> {
        val dir = ctx.getExternalFilesDir("Aerials") ?: return emptyList()
        return dir.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("mov", "mp4", "mkv", "webm", "m4v") }
            ?.map { f -> val uri = Uri.fromFile(f).toString(); Clip(prettyName(f), uri, uri, uri, "", "", "your files") }
            .orEmpty()
    }

    private fun prettyName(f: File) = f.nameWithoutExtension.replace('_', ' ').replace('-', ' ')

    /** Aerial Dream ships Apple's manifests as raw resources; read them straight out of the installed app. */
    private fun fromAerialDream(ctx: Context): List<Clip> = runCatching {
        val res = ctx.packageManager.getResourcesForApplication(AERIAL_DREAM)
        for (name in listOf("tvos13", "tvos12", "tvos11", "tvos10")) {
            val id = res.getIdentifier(name, "raw", AERIAL_DREAM)
            if (id == 0) continue
            val json = res.openRawResource(id).bufferedReader().use { it.readText() }
            val list = parse(json, "Apple")
            if (list.isNotEmpty()) return@runCatching list
        }
        emptyList<Clip>()
    }.getOrElse { emptyList() }

    /** GET a JSON (or an Apple tar, from which entries.json is extracted). */
    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 10000
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) { lastError = "HTTP ${c.responseCode} for $url"; return null }
            return c.inputStream.buffered().use { if (url.endsWith(".tar")) findInTar(it, "entries.json") else it.reader().readText() }
        } finally { c.disconnect() }
    }

    /** Minimal streaming tar reader: stops as soon as the wanted file has been read. */
    private fun findInTar(input: InputStream, wanted: String): String? {
        val hdr = ByteArray(512)
        var longName: String? = null
        while (true) {
            if (!readFully(input, hdr)) return null
            if (hdr.all { it.toInt() == 0 }) return null
            val name = longName ?: (cstr(hdr, 345, 155).let { if (it.isEmpty()) "" else "$it/" } + cstr(hdr, 0, 100))
            longName = null
            val size = cstr(hdr, 124, 12).trim().ifEmpty { "0" }.toLong(8)
            val padded = (size + 511) / 512 * 512
            when (hdr[156].toInt().toChar()) {
                'L' -> { val b = ByteArray(size.toInt()); readFully(input, b); skip(input, padded - size); longName = String(b).trimEnd('\u0000') }
                else -> if (name.endsWith(wanted) && !name.substringAfterLast('/').startsWith("._")) {
                    val b = ByteArray(size.toInt()); readFully(input, b); return String(b, Charsets.UTF_8)
                } else skip(input, padded)
            }
        }
    }

    private fun cstr(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.US_ASCII)
    }

    private fun readFully(i: InputStream, b: ByteArray): Boolean {
        var n = 0
        while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) return false; n += r }
        return true
    }

    private fun skip(i: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val s = i.skip(left)
            if (s <= 0) { if (i.read() < 0) return; left-- } else left -= s
        }
    }

    /** Any "Aerial source" entries.json (and every Apple manifest shape): keep anything with a video URL. */
    private fun parse(json: String, source: String): List<Clip> {
        val out = ArrayList<Clip>()
        fun visit(v: Any?) {
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) visit(v.opt(i))
                is JSONObject -> {
                    fun s(k: String) = v.optString(k).takeIf { it.startsWith("http") }
                    val h264 = s("url-1080-H264") ?: s("url")
                    val sdr = s("url-1080-SDR")
                    val k4 = s("url-4K-SDR") ?: s("url-4K-SDR-120FPS")
                    if (h264 != null || sdr != null || k4 != null) {
                        val label = v.optString("accessibilityLabel").ifEmpty { v.optString("title") }.ifEmpty { v.optString("name") }
                        out += Clip(label, h264, sdr, k4, v.optString("scene"), v.optString("timeOfDay"), source)
                    } else v.keys().forEach { visit(v.opt(it)) }
                }
            }
        }
        visit(if (json.trimStart().startsWith("[")) JSONArray(json) else JSONObject(json))
        return out.distinctBy { it.h264 ?: it.sdr1080 ?: it.sdr4k }
    }

    private fun encode(list: List<Clip>) = JSONArray().apply {
        list.forEach {
            put(JSONObject().put("l", it.label).put("a", it.h264).put("b", it.sdr1080).put("c", it.sdr4k)
                .put("s", it.scene).put("t", it.time).put("o", it.source))
        }
    }.toString()

    private fun decode(s: String): List<Clip> {
        val a = JSONArray(s)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            fun g(k: String) = o.optString(k).takeIf { v -> v.isNotEmpty() && v != "null" }
            Clip(o.optString("l"), g("a"), g("b"), g("c"), o.optString("s"), o.optString("t"), o.optString("o"))
        }
    }
}

/**
 * Full-bleed muted aerial video. Uses a SurfaceView (hardware overlay, cheapest path on both the
 * Shield and the Chromecast) and is fully released whenever the launcher is not on screen, so it
 * never competes with SmartTube or Kodi for the decoder.
 */
@SuppressLint("ViewConstructor")
class AerialView(ctx: Context, private val store: Store, private val onCaption: (String) -> Unit) :
    FrameLayout(ctx), SurfaceHolder.Callback {

    private val surface = SurfaceView(ctx)
    /** Over the video while it loads or changes: the last frame, or the dusk gradient when there isn't one. */
    private val veil = ImageView(ctx).apply { setBackgroundResource(R.drawable.window_bg); scaleType = ImageView.ScaleType.CENTER_CROP }
    private val copies = Handler(Looper.getMainLooper())
    private var rendered = false       // the current player has put a picture on the surface
    private var changing = false
    private var resumeAt = 0
    private val snapshot = object : Runnable { override fun run() { capture {}; main.postDelayed(this, 30_000) } }
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null      // on screen
    private var playingClip: Clip? = null
    private var next: MediaPlayer? = null        // pre-buffering the following clip, no surface yet
    private var nextClip: Clip? = null
    private var nextReady = false
    private var hasSurface = false
    private var wanted = false
    private var failures = 0
    private var videoW = 0
    private var videoH = 0

    /** Start buffering the next clip this long before the current one ends. */
    private val prefetchLeadMs = 45_000
    private val prefetch = Runnable { prepareNext() }

    init {
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        addView(veil, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        surface.holder.addCallback(this)
        if (store.background != "plain") LastFrame.load(ctx) { if (!rendered) veil.setImageBitmap(it) }
    }

    fun start() {
        wanted = true
        if (store.background == "plain") { stopPlayer(); veil.setImageDrawable(null); onCaption(""); return }
        if (!rendered) LastFrame.picture?.let { veil.setImageBitmap(it) }
        Aerials.ensure(context, store) { if (wanted && player == null) play() }
    }

    fun stop() {
        if (rendered) { LastFrame.clip = playingClip; LastFrame.positionMs = runCatching { player?.currentPosition }.getOrNull() ?: 0 }
        wanted = false
        stopPlayer()
        LastFrame.picture?.let { if (store.background != "plain") veil.setImageBitmap(it) }
        LastFrame.save(context)
    }

    /** Keep the frame on screen in [LastFrame]. Always calls [done], within a quarter of a second, saying whether it's fresh. */
    fun capture(done: (Boolean) -> Unit) {
        if (!rendered || !surface.holder.surface.isValid) { done(false); return }
        var finished = false
        fun finish(b: Bitmap?) {
            if (finished) return
            finished = true
            if (b != null) LastFrame.picture = b
            done(b != null)
        }
        runCatching {
            val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            PixelCopy.request(surface, b, { result -> finish(b.takeIf { result == PixelCopy.SUCCESS }) }, copies)
            copies.postDelayed({ finish(null) }, 250)
        }.onFailure { finish(null) }
    }

    fun skip() {
        if (!wanted || store.background == "plain") return
        advance()
    }

    /** Cold start: nothing buffered yet, so stream the first clip straight onto the surface. */
    private fun play() {
        if (!wanted || !hasSurface || player != null || store.background == "plain") return
        // Carry on where the home screen or screensaver left off; otherwise a new one.
        val again = LastFrame.clip?.takeIf { Aerials.allows(it) }
        resumeAt = if (again != null) LastFrame.positionMs else 0
        LastFrame.clip = null
        val clip = again ?: Aerials.next(store) ?: return
        val url = clip.url(store.quality) ?: return
        val mp = MediaPlayer()
        player = mp
        playingClip = clip
        try {
            mp.setDisplay(surface.holder)
            load(mp, url)
        } catch (e: Exception) {
            failed(mp, e.javaClass.simpleName + ": " + e.message)
        }
    }

    /** Shared wiring. Every callback checks which player it came from: the visible one or the one buffering. */
    private fun load(mp: MediaPlayer, url: String) {
        mp.setVolume(0f, 0f)
        mp.setScreenOnWhilePlaying(false)
        mp.setOnVideoSizeChangedListener { p, w, h -> if (p === player) { videoW = w; videoH = h; fit() } }
        mp.setOnPreparedListener { p -> if (p === player) begin(p) else if (p === next) nextReady = true }
        mp.setOnInfoListener { p, what, _ ->
            if (p === player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendering(p)
            false
        }
        mp.setOnCompletionListener { p -> if (p === player) advance() }
        mp.setOnErrorListener { p, what, extra -> failed(p, "Playback error $what/$extra on ${Uri.parse(url).host}"); true }
        // Apple's https videos go through the loopback relay; the error text above still names the real host.
        mp.setDataSource(context, Uri.parse(AppleRelay.wrap(url)))
        mp.prepareAsync()
    }

    private fun begin(p: MediaPlayer) {
        val at = resumeAt
        resumeAt = 0
        if (at < 3_000 || at > p.duration - 10_000) { p.start(); return }
        var started = false
        val go = { if (!started && p === player) { started = true; p.start() } }
        p.setOnSeekCompleteListener { go() }
        p.seekTo(at.toLong(), MediaPlayer.SEEK_CLOSEST_SYNC)
        main.postDelayed({ go() }, 5_000)
    }

    private fun rendering(p: MediaPlayer) {
        failures = 0
        rendered = true
        main.removeCallbacks(snapshot)
        main.postDelayed(snapshot, 2_000)
        Aerials.reportSuccess(playingClip)
        veil.animate().cancel()
        veil.animate().alpha(0f).setDuration(Motion.FADE).start()
        onCaption(playingClip?.label.orEmpty())
        main.removeCallbacks(prefetch)
        if (store.background == "still") {
            // "Still": hold one real aerial frame - no decoding, no bandwidth after this.
            main.postDelayed({ runCatching { if (player === p) p.pause() } }, 1500)
        } else {
            val d = runCatching { p.duration }.getOrDefault(-1)
            main.postDelayed(prefetch, if (d > 0) (d - prefetchLeadMs).coerceAtLeast(0).toLong() else 20_000L)
        }
    }

    /** Open the next clip without a surface; MediaPlayer reads the header and keeps filling its cache. */
    private fun prepareNext() {
        if (!wanted || next != null || store.background != "aerial") return
        val clip = Aerials.next(store) ?: return
        val url = clip.url(store.quality) ?: return
        val mp = MediaPlayer()
        next = mp; nextClip = clip; nextReady = false
        try { load(mp, url) } catch (e: Exception) { failed(mp, e.javaClass.simpleName + ": " + e.message) }
    }

    /** Hold the outgoing view's last frame over the video, change players under it, then fade it into the new view. */
    private fun advance() {
        if (changing) return
        changing = true
        if (!rendered) { swap(); return }   // the last frame is still covering the video
        capture { fresh ->
            if (!changing) return@capture    // stopped meanwhile
            veil.animate().cancel()
            if (fresh) { veil.setImageBitmap(LastFrame.picture); veil.alpha = 1f; swap() }
            else { veil.setImageDrawable(null); veil.animate().alpha(1f).setDuration(Motion.SETTLE).withEndAction { swap() }.start() }
        }
    }

    private fun swap() {
        changing = false
        rendered = false
        resumeAt = 0
        LastFrame.clip = null
        main.removeCallbacks(snapshot)
        main.removeCallbacks(prefetch)
        player?.let { runCatching { it.reset() }; runCatching { it.release() } }
        player = null
        val n = next ?: run { play(); return }
        next = null
        player = n
        playingClip = nextClip
        nextClip = null
        try {
            n.setDisplay(surface.holder)
            if (n.videoWidth > 0) { videoW = n.videoWidth; videoH = n.videoHeight; fit() }
            if (nextReady) n.start()   // otherwise onPrepared starts it, now that it's the visible player
        } catch (e: Exception) {
            failed(n, e.javaClass.simpleName + ": " + e.message)
        }
    }

    private fun failed(p: MediaPlayer, why: String) {
        Aerials.lastError = why
        // A failed pre-buffer isn't the source's fault (on 4K TVs a second 4K player can fail for
        // lack of decoders), so only a clip that fails while actually playing counts against it.
        if (p !== next) Aerials.reportFailure(playingClip, store)
        if (p === next) {            // a failed pre-buffer just means the next clip streams cold
            runCatching { p.release() }
            next = null; nextClip = null; nextReady = false
            return
        }
        stopPlayer()
        // Dead sources are dropped from rotation (Aerials.reportFailure), so keep trying a while.
        if (++failures < 10) main.postDelayed({ play() }, 800L * failures.coerceAtMost(4))
    }

    private fun stopPlayer() {
        main.removeCallbacksAndMessages(null)
        rendered = false; changing = false; resumeAt = 0
        val had = player != null || next != null
        listOf(player, next).forEach { p -> p?.let { runCatching { it.reset() }; runCatching { it.release() } } }
        player = null; next = null; nextClip = null; nextReady = false
        if (had) AppleRelay.stop()   // shared by home and the screensaver, so only the one that was playing closes it; nothing keeps downloading; the next play() restarts it through wrap()
        veil.animate().cancel()
        veil.alpha = 1f
    }

    /** Centre-crop: scale the surface so the video fills the screen with no letterbox. */
    private fun fit() {
        if (videoW == 0 || videoH == 0 || width == 0 || height == 0) return
        val s = max(width.toFloat() / videoW, height.toFloat() / videoH)
        val lp = surface.layoutParams as LayoutParams
        val w = (videoW * s).toInt() + 2
        val h = (videoH * s).toInt() + 2
        if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; surface.layoutParams = lp }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); fit() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Let the cropped surface be larger than us without the parent shrinking it.
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            val cw = if (lp.width > 0) MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
            val ch = if (lp.height > 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            c.measure(cw, ch)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val x = (w - c.measuredWidth) / 2; val y = (h - c.measuredHeight) / 2
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) { hasSurface = true; if (wanted) start() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { hasSurface = false; stopPlayer() }
}
