package com.oaklauncher

import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

object AirPlay {
    const val PACKAGE = "io.github.jqssun.airplay"

    @Volatile
    var lastApp: String? = null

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

    fun show(activity: Activity) {
        val intent = (activity.packageManager.getLeanbackLaunchIntentForPackage(PACKAGE)?.component
            ?: ComponentName(PACKAGE, "$PACKAGE.MainActivity"))
            .let { Intent().setComponent(it) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
        }
    }
}

class AirPlayWatch(private val activity: Activity) {
    private val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var watching = false
    private var live = false
    private var playing = false
    private var quietSince = 0L

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = update(configs)
    }

    fun start() {
        if (watching || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !AirPlay.installed(activity)) return
        val now = audio.activePlaybackConfigurations
        live = now.any { isLive(it) }
        playing = now.any { isSound(it) }
        quietSince = 0L
        audio.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper()))
        watching = true
    }

    fun stop() {
        if (!watching) return
        audio.unregisterAudioPlaybackCallback(callback)
        watching = false
    }

    private fun isLive(config: AudioPlaybackConfiguration): Boolean =
        config.audioAttributes.usage == AudioAttributes.USAGE_GAME

    private fun isSound(config: AudioPlaybackConfiguration): Boolean =
        config.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
            config.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_MUSIC

    private fun update(configs: List<AudioPlaybackConfiguration>) {
        if (!watching) return
        val now = SystemClock.uptimeMillis()
        val liveNow = configs.any { isLive(it) }
        val playingNow = configs.any { isSound(it) }
        val linked = liveNow || AirPlay.lastApp == AirPlay.PACKAGE
        val resumed = playingNow && !playing && now - quietSince > SHORT_GAP && linked
        val joined = liveNow && !live
        if (playing && !playingNow) quietSince = now
        live = liveNow
        playing = playingNow
        if (resumed || joined) AirPlay.show(activity)
    }

    private companion object {
        const val SHORT_GAP = 400L
    }
}
