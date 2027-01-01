package com.drift.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.media.MediaBrowserService
import android.service.notification.NotificationListenerService
import android.util.Log
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Exists only so Android will hand us the list of active media sessions. Grant once with:
 *   adb shell cmd notification allow_listener com.drift.launcher/com.drift.launcher.MediaListener
 */
class MediaListener : NotificationListenerService()

class Track(val title: String, val artist: String, val album: String, val art: Bitmap?, val pkg: String, val playing: Boolean) {
    /** "Artist, Album". */
    val subtitle get() = listOf(artist, album).filter { it.isNotBlank() }.joinToString(", ")
}

/** Watches media sessions (Qobuz and friends) and reports what is playing right now. */
class NowPlaying(private val ctx: Context, private val onChange: (Track?) -> Unit) {

    companion object {
        const val QOBUZ_PREFIX = "com.qobuz"
        const val GRANT = "adb shell cmd notification allow_listener com.drift.launcher/com.drift.launcher.MediaListener"
        private const val TAG = "DriftNow"

        /** How long a stream that failed stays on screen while its player tries again. */
        private const val ERROR_GRACE_MS = 30_000L
        /** Waits before trying a cover again after a failed download. */
        private val ART_RETRY_MS = longArrayOf(5_000, 20_000, 60_000)
        /** When to look for a player that was already going before Drift was (see [findPlayers]). */
        private val FIND_MS = longArrayOf(0, 5_000, 30_000)
        private const val FIND_TIMEOUT_MS = 10_000L
        private val HOLD_STATES = setOf(
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
        )

        /** Now playing can work: notification access, or the Home button helper (media tokens). */
        fun canShow(ctx: Context): Boolean = hasAccess(ctx) || HomeGuard.isOn(ctx)

        fun hasAccess(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
                ?.split(':')?.any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName } == true
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private val cn = ComponentName(ctx, MediaListener::class.java)
    private var controllers: List<MediaController> = emptyList()
    private var qobuzOnly = false
    private var running = false
    private var lastKey: String? = null
    private val artCache = LruCache<String, Bitmap>(16)
    private var artWanted: String? = null
    private var artTries = 0
    private val artRetry = Runnable { fetchArt() }
    private var errorSince = 0L
    private val errorOver = Runnable { publish() }
    private val prefs = ctx.getSharedPreferences("drift_players", Context.MODE_PRIVATE)
    private val asked = HashSet<String>()
    private val find = Runnable { findPlayers() }

    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }
    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = publish()
    }

    /** @return false when Drift hasn't been granted access yet. */
    fun start(qobuzOnly: Boolean): Boolean {
        this.qobuzOnly = qobuzOnly
        if (running) { publish(); return true }
        return try {
            msm.addOnActiveSessionsChangedListener(sessions, cn, main)
            attach(msm.getActiveSessions(cn))
            running = true
            tokenMode = false
            true
        } catch (e: SecurityException) {
            // No notification access (e.g. the Shield has no screen to grant it): use the player
            // tokens the Home button helper picks up from media notifications instead.
            if (!HomeGuard.isOn(ctx)) return false
            MediaTokens.listener = onTokens
            attach(fromTokens())
            running = true
            tokenMode = true
            FIND_MS.forEach { main.postDelayed(find, it) }
            true
        }
    }

    private var tokenMode = false
    private val onTokens: () -> Unit = { attach(fromTokens()) }

    private fun fromTokens(): List<MediaController> =
        MediaTokens.tokens.values.mapNotNull { runCatching { MediaController(ctx, it) }.getOrNull() }

    /**
     * Android announces a media notification only when it first appears. If Drift restarts or updates
     * while the radio is playing, it never hears about that player. So when music is on, ask the
     * players shown before for their session, through the media browser service they offer cars and
     * watches. Each is asked at most once per run of Drift, because asking starts an app that isn't running.
     */
    private fun findPlayers() {
        if (!running || !tokenMode || controllers.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }) return
        if (ctx.getSystemService(AudioManager::class.java)?.isMusicActive != true) return
        players().filter { it !in MediaTokens.tokens && (!qobuzOnly || it.startsWith(QOBUZ_PREFIX)) && asked.add(it) }.forEach(::ask)
    }

    private fun ask(pkg: String) {
        val app = ctx.applicationContext
        val service = runCatching {
            app.packageManager.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(pkg), 0)
        }.getOrNull()?.firstOrNull()?.serviceInfo ?: return
        var browser: MediaBrowser? = null
        val hangUp = Runnable { runCatching { browser?.disconnect() } }
        val answer = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                runCatching { browser?.sessionToken }.getOrNull()?.let { MediaTokens.putIfMissing(pkg, it) }
                Log.i(TAG, "found $pkg")
                main.removeCallbacks(hangUp)
                hangUp.run()
            }
            override fun onConnectionFailed() { Log.i(TAG, "$pkg didn't answer") }
        }
        runCatching {
            browser = MediaBrowser(app, ComponentName(service.packageName, service.name), answer, null).also { it.connect() }
            main.postDelayed(hangUp, FIND_TIMEOUT_MS)
        }.onFailure { Log.i(TAG, "couldn't ask $pkg: ${it.message}") }
    }

    /** The last few players shown, newest first: package names only. */
    private fun players(): List<String> = prefs.getString("recent", "").orEmpty().split(',').filter(String::isNotBlank)

    private fun remember(pkg: String) {
        val known = players()
        if (known.firstOrNull() != pkg) prefs.edit().putString("recent", (listOf(pkg) + (known - pkg)).take(3).joinToString(",")).apply()
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(find)
        main.removeCallbacks(artRetry)
        main.removeCallbacks(errorOver)
        artWanted = null // a cover that failed gets a fresh start next time
        if (MediaTokens.listener === onTokens) MediaTokens.listener = null   // home and the screensaver take turns
        if (!tokenMode) runCatching { msm.removeOnActiveSessionsChangedListener(sessions) }
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = emptyList()
    }

    private fun attach(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list
        controllers.forEach { it.registerCallback(callback, main) }
        publish()
    }

    /** The session on screen. */
    var active: MediaController? = null
        private set

    /** Paused, or the stream is being fetched or mended: the player is still the one to show. */
    private fun holds(c: MediaController): Boolean {
        val state = c.playbackState?.state
        if (state != PlaybackState.STATE_ERROR) {
            errorSince = 0
            main.removeCallbacks(errorOver)
            return state in HOLD_STATES
        }
        // Radio players report an error between attempts to reconnect. Don't blink for that.
        val now = SystemClock.elapsedRealtime()
        if (errorSince == 0L) errorSince = now
        val left = errorSince + ERROR_GRACE_MS - now
        main.removeCallbacks(errorOver)
        if (left > 0) main.postDelayed(errorOver, left)
        return left > 0
    }

    private fun publish(newArt: Boolean = false) {
        val eligible = controllers.filter { !qobuzOnly || it.packageName.startsWith(QOBUZ_PREFIX) }
        val playing = eligible.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        // Prefer what's playing (Qobuz first). Otherwise keep the last shown session while it's only
        // paused, so it stays on screen (dimmed) through a pause.
        val c = playing.firstOrNull { it.packageName.startsWith(QOBUZ_PREFIX) } ?: playing.firstOrNull()
            ?: active?.let { a -> eligible.firstOrNull { it.sessionToken == a.sessionToken } }
                ?.takeIf(::holds)
        if (playing.isNotEmpty()) { errorSince = 0; main.removeCallbacks(errorOver) }
        active = c
        val isPlaying = c?.playbackState?.state != PlaybackState.STATE_PAUSED
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || md == null || title.isNullOrBlank()) {
            active = null
            if (lastKey != null) { lastKey = null; onChange(null) }
            return
        }
        val artist = listOf(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            .firstNotNullOfOrNull { md.getString(it)?.takeIf(String::isNotBlank) }.orEmpty()
        val album = md.getString(MediaMetadata.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() && it != title }.orEmpty()
        val bitmap = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val artUri = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull { md.getString(it)?.takeIf(String::isNotBlank) }

        if (playing.isNotEmpty()) remember(c.packageName)

        val wanted = artUri.takeIf { bitmap == null }
        if (wanted != artWanted) {
            artWanted = wanted
            artTries = 0
            main.removeCallbacks(artRetry)
            if (wanted != null && artCache.get(wanted) == null) fetchArt()
        }

        val key = "$isPlaying|$title|$artist|$album|${bitmap?.generationId}|$artUri"
        if (key == lastKey && !newArt) return
        lastKey = key
        onChange(Track(title, artist, album, bitmap ?: artUri?.let(artCache::get), c.packageName, isPlaying))
    }

    /** Downloads the cover in [artWanted]. No connection just now isn't "no cover": it tries again. */
    private fun fetchArt() {
        val uri = artWanted ?: return
        io.execute {
            val result = runCatching { loadArt(uri) }
            main.post {
                result.getOrNull()?.let { artCache.put(uri, it) }
                if (!running || artWanted != uri) return@post
                if (result.isFailure && artTries < ART_RETRY_MS.size) {
                    main.removeCallbacks(artRetry)
                    main.postDelayed(artRetry, ART_RETRY_MS[artTries++])
                } else if (result.getOrNull() != null) publish(newArt = true)
            }
        }
    }

    private fun loadArt(uri: String): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        return if (uri.startsWith("http")) {
            val conn = URL(uri).openConnection() as HttpURLConnection
            conn.connectTimeout = 5000; conn.readTimeout = 8000
            try { conn.inputStream.use { BitmapFactory.decodeStream(it, null, opts) } } finally { conn.disconnect() }
        } else ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}
