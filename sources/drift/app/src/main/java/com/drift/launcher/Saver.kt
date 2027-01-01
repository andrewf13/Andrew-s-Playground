package com.drift.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Which screensaver the TV uses. Android keeps it in a secure setting that apps can read but not
 * write. Given WRITE_SECURE_SETTINGS once (adb only, [GRANT]), Drift can switch itself on and off.
 * That permission is used for the two settings below and nothing else.
 */
object Saver {
    const val GRANT = "adb shell pm grant com.drift.launcher android.permission.WRITE_SECURE_SETTINGS"
    private const val COMPONENTS = "screensaver_components"
    private const val ENABLED = "screensaver_enabled"

    private fun me(ctx: Context) = ComponentName(ctx, DriftDream::class.java)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("drift_saver", Context.MODE_PRIVATE)
    private fun read(ctx: Context, key: String): String? = runCatching { Settings.Secure.getString(ctx.contentResolver, key) }.getOrNull()

    fun canSwitch(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun isDrift(ctx: Context): Boolean = read(ctx, ENABLED) != "0" &&
        read(ctx, COMPONENTS)?.split(',')?.firstOrNull()?.let(ComponentName::unflattenFromString) == me(ctx)

    /** On: remembers the screensaver the TV had. Off: puts that one back. */
    fun use(ctx: Context, on: Boolean): Boolean = runCatching {
        if (on == isDrift(ctx)) return true
        val r = ctx.contentResolver
        val p = prefs(ctx)
        if (on) {
            p.edit().putString(COMPONENTS, read(ctx, COMPONENTS)?.takeIf { ctx.packageName !in it }).putString(ENABLED, read(ctx, ENABLED)).apply()
            Settings.Secure.putString(r, COMPONENTS, me(ctx).flattenToString())
            Settings.Secure.putString(r, ENABLED, "1")
        } else {
            Settings.Secure.putString(r, COMPONENTS, p.getString(COMPONENTS, null))
            p.getString(ENABLED, null)?.let { Settings.Secure.putString(r, ENABLED, it) }
        }
        true
    }.getOrDefault(false)

    /** Android's own screensaver menu, where this TV has one that apps may open. */
    fun menu(ctx: Context): Intent? = listOf(
        Intent(Intent.ACTION_MAIN).setClassName(MainActivity.TV_SETTINGS, "com.android.tv.settings.device.display.daydream.DaydreamActivity"),
        Intent(Settings.ACTION_DREAM_SETTINGS),
    ).firstOrNull { it.resolveActivityInfo(ctx.packageManager, 0)?.exported == true }
}
