package com.oaklauncher

import android.app.AppOpsManager
import android.content.Context

object AirPlay {
    private const val PACKAGE = "io.github.jqssun.airplay"

    fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun opensByItself(context: Context): Boolean = try {
        val uid = context.packageManager.getApplicationInfo(PACKAGE, 0).uid
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, uid, PACKAGE) == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) {
        false
    }
}
