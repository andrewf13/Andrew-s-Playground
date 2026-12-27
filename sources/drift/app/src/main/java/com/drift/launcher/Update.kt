package com.drift.launcher

/** A newer Drift build that's available (sideload variant only; see SelfUpdate). */
class Update(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String?,
    val notes: String,
)
