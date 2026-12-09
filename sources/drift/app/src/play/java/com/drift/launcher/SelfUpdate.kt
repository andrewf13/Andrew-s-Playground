package com.drift.launcher

import android.app.Activity
import android.content.Context

/**
 * Play Store variant: no self-updating. Google Play policy forbids an app updating itself outside
 * Play, and this variant doesn't declare REQUEST_INSTALL_PACKAGES. Play delivers updates.
 */
object SelfUpdate {
    const val supported = false
    val available: Update? = null
    fun check(ctx: Context, force: Boolean, done: (Update?) -> Unit) = done(null)
    fun install(activity: Activity, u: Update, status: (String) -> Unit) {}
}
