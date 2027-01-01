package com.drift.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

/**
 * The last picture Drift showed, so the home screen and the screensaver open on a view instead of a
 * blank gradient, and carry on from the same place in the same video.
 */
object LastFrame {
    private val io = Executors.newSingleThreadExecutor()
    private var saved: Bitmap? = null
    private var asked = false
    private val waiting = ArrayList<(Bitmap) -> Unit>()

    var picture: Bitmap? = null
    /** Where that video was up to. Only while Drift's process lives; after a restart a new video fades in. */
    var clip: Clip? = null
    var positionMs = 0

    private fun file(ctx: Context) = File(ctx.cacheDir, "last-view.jpg")

    /** Calls back with the saved picture the first time it's needed, off the main thread. */
    fun load(ctx: Context, done: (Bitmap) -> Unit) {
        picture?.let { done(it); return }
        if (asked && waiting.isEmpty()) return   // already looked, and there isn't one
        waiting += done
        if (asked) return
        asked = true
        val f = file(ctx)
        io.execute {
            val b = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()
            Handler(Looper.getMainLooper()).post {
                if (picture == null && b != null) { picture = b; saved = b }
                picture?.let { p -> waiting.forEach { it(p) } }
                waiting.clear()
            }
        }
    }

    fun save(ctx: Context) {
        val b = picture ?: return
        if (b === saved) return
        saved = b
        val f = file(ctx)
        io.execute {
            runCatching {
                val tmp = File(f.path + ".tmp")
                tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                tmp.renameTo(f)
            }
        }
    }
}
