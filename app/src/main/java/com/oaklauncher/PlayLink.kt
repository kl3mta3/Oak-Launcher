package com.oaklauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager

object PlayLink {
    class Result(val ok: Boolean, val message: String)

    private val youtubeApps = listOf(
        "org.smarttube.stable",
        "org.smarttube.beta",
        "com.teamsmart.videomanager.tv",
        "com.liskovsoft.smarttubetv.beta",
        "com.amazon.firetv.youtube",
        "com.google.android.youtube.tv",
    )
    private val videoId = Regex("[A-Za-z0-9_-]{11}")

    fun youtubeId(link: Uri): String? {
        val host = link.host?.lowercase()?.removePrefix("www.") ?: return null
        val parts = link.pathSegments
        val id = when {
            host == "youtu.be" -> parts.firstOrNull()
            host == "youtube.com" || host.endsWith(".youtube.com") -> when (parts.firstOrNull()) {
                "watch" -> link.getQueryParameter("v")
                "shorts", "live", "embed" -> parts.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return id?.takeIf { videoId.matches(it) }
    }

    private fun handlers(context: Context, link: Uri): List<String> = try {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, link), 0)
            .map { it.activityInfo.packageName }
            .filter { it != context.packageName }
            .distinct()
    } catch (e: Exception) {
        emptyList()
    }

    private fun label(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun wake(context: Context) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) return
        try {
            @Suppress("DEPRECATION")
            power.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "oak:play",
            ).acquire(4000)
            Thread.sleep(1200)
        } catch (e: Exception) {
        }
    }

    fun open(context: Context, text: String, seconds: Long?): Result {
        val link = Uri.parse(text.trim())
        if (link.scheme != "https" && link.scheme != "http") return Result(false, "That is not a web link")
        val id = youtubeId(link)
        val target: Uri
        val apps: List<String>
        if (id != null) {
            val start = seconds?.takeIf { it > 0 }?.let { "${it}s" } ?: link.getQueryParameter("t") ?: link.getQueryParameter("start")
            target = Uri.parse("https://www.youtube.com/watch").buildUpon()
                .appendQueryParameter("v", id)
                .apply { if (start != null) appendQueryParameter("t", start) }
                .build()
            val able = handlers(context, target)
            apps = youtubeApps.filter { it in able }
            if (apps.isEmpty()) return Result(false, "No YouTube app on the TV can open links")
        } else {
            target = link
            val browsers = handlers(context, Uri.parse("https://example.com/")).toSet()
            apps = handlers(context, target).filter { it !in browsers }
            if (apps.isEmpty()) return Result(false, "No app on the TV opens links from ${link.host}")
        }
        HomeGate.holdBack(8000)
        wake(context)
        for (pkg in apps) {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, target).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return Result(true, "Playing in ${label(context, pkg)}")
            } catch (e: Exception) {
            }
        }
        HomeGate.holdBack(0)
        return Result(false, "The TV could not open that link")
    }
}
