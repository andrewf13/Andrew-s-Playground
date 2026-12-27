package com.drift.launcher

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Sideload variant: Drift updates itself from Andrew's Playground (the public download page), so
 * friends get new versions without any other app.
 *
 * Publishing a new version = put the APK at downloads/drift.apk and bump downloads/drift.json:
 *   {"versionCode": 18, "versionName": "2.4", "apk": "<url>", "sha256": "<hex>", "notes": "…"}
 *
 * Nothing installs silently: Drift downloads, checks the SHA-256, then hands the APK to Android's
 * own installer, which asks the user to confirm. The APK must be signed with the same key as the
 * installed copy (Android enforces this).
 */
object SelfUpdate {
    const val supported = true
    private const val FEED = "https://andrewf13.github.io/Andrew-s-Playground/downloads/drift.json"
    private const val EVERY_MS = 6L * 3600 * 1000
    private const val TAG = "DriftUpdate"

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var available: Update? = null
        private set

    private fun installed(ctx: Context): Long =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode }.getOrDefault(0L)

    /** Checks the feed at most every 6 h (or now, if [force]). Calls back on the main thread. */
    fun check(ctx: Context, force: Boolean, done: (Update?) -> Unit) {
        val prefs = ctx.getSharedPreferences("drift", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("update_checked", 0) < EVERY_MS) { done(available); return }
        val app = ctx.applicationContext
        io.execute {
            val u = runCatching { fetch() }.onFailure { Log.i(TAG, "check failed: ${it.message}") }.getOrNull()
            prefs.edit().putLong("update_checked", now).apply()
            val newer = u?.takeIf { it.versionCode > installed(app) }
            Log.i(TAG, "check: feed=${u?.versionName}(${u?.versionCode}) installed=${installed(app)} -> ${if (newer != null) "update" else "up to date"}")
            main.post { available = newer; done(newer) }
        }
    }

    private fun fetch(): Update {
        val c = URL(FEED).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            return Update(
                versionCode = o.getLong("versionCode"),
                versionName = o.optString("versionName"),
                apkUrl = o.getString("apk"),
                sha256 = o.optString("sha256").takeIf { it.length == 64 },
                notes = o.optString("notes"),
            )
        } finally { c.disconnect() }
    }

    /**
     * Download, verify, install. [status] gets short progress lines on the main thread.
     * First time: Android requires "Install unknown apps" to be allowed for Drift; we open that
     * screen and the user presses Update again.
     */
    fun install(activity: Activity, u: Update, status: (String) -> Unit) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            status("Allow “Install unknown apps” for Drift, then press Update again.")
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val app = activity.applicationContext
        status("Downloading…")
        io.execute {
            try {
                val file = File(app.cacheDir, "drift-update.apk")
                download(u.apkUrl, file) { pct -> main.post { status("Downloading… $pct%") } }
                if (u.sha256 != null && !sha256(file).equals(u.sha256, ignoreCase = true)) {
                    file.delete()
                    main.post { status("Download was corrupted. Try again.") }
                    return@execute
                }
                main.post { status("Installing…") }
                commit(app, file)
            } catch (e: Exception) {
                Log.i(TAG, "install failed: ${e.message}")
                main.post { status("Couldn't update: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    private fun download(url: String, to: File, progress: (Int) -> Unit) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 20000
        try {
            val total = c.contentLengthLong
            var done = 0L; var last = -1
            c.inputStream.use { inp -> to.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0) { val pct = (done * 100 / total).toInt(); if (pct != last) { last = pct; progress(pct) } }
                }
            } }
        } finally { c.disconnect() }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { val b = ByteArray(64 * 1024); while (true) { val n = it.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun commit(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(ctx.packageName) }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("drift.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            // The installer fills in the result extras, so the PendingIntent must be mutable (Android 12+).
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java), flags)
            s.commit(pending.intentSender)
        }
    }
}

/** Installer callbacks: shows Android's confirm screen, and logs the outcome. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i("DriftUpdate", "installer status=$st ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
