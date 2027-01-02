package com.oaklauncher

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

object HomeGate {
    val amazonLaunchers = setOf("com.amazon.tv.launcher", "com.amazon.firelauncher")

    @Volatile
    var passThrough = false

    @Volatile
    private var heldUntil = 0L

    val held: Boolean get() = SystemClock.uptimeMillis() < heldUntil

    fun holdBack(millis: Long) {
        heldUntil = SystemClock.uptimeMillis() + millis
    }

    fun serviceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val mine = ComponentName(context, HomeService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    fun canRepair(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun ensureService(context: Context): Boolean {
        if (serviceEnabled(context)) return true
        val config = ConfigStore.config.value
        if (!(config.takeHome || config.openOnBoot || config.openOnWake) || !canRepair(context)) return false
        return try {
            val resolver = context.contentResolver
            val mine = ComponentName(context, HomeService::class.java).flattenToString()
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val next = if (current.isNullOrEmpty()) mine else "$current:$mine"
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun openAmazonHome(context: Context): Boolean {
        val candidates = amazonLaunchers.map {
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(it)
        }
        passThrough = true
        val ok = DeviceSettings.startFirst(context, candidates)
        if (!ok) passThrough = false
        return ok
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ConfigStore.init(context)
        HomeGate.ensureService(context)
    }
}

class HomeService : AccessibilityService() {
    override fun onServiceConnected() {
        ConfigStore.init(this)
        if (ConfigStore.config.value.openOnBoot && SystemClock.elapsedRealtime() < 180_000) {
            lastBounce = SystemClock.uptimeMillis()
            openLauncher()
        }
        if (!watchingScreen) {
            registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
            watchingScreen = true
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (watchingScreen) unregisterReceiver(screenOn)
        watchingScreen = false
        super.onDestroy()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var watchingScreen = false
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!ConfigStore.config.value.openOnWake || HomeGate.held) return
            handler.postDelayed({
                HomeGate.passThrough = false
                lastBounce = SystemClock.uptimeMillis()
                openLauncher()
            }, 600)
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        if (!ConfigStore.config.value.takeHome) return false
        if (event.action == KeyEvent.ACTION_UP) {
            HomeGate.passThrough = false
            HomeGate.holdBack(0)
            openLauncher()
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in HomeGate.amazonLaunchers) {
            if (pkg != packageName) {
                HomeGate.passThrough = false
                if (isApp(pkg)) AirPlay.lastApp = pkg
            }
            return
        }
        if (!ConfigStore.config.value.takeHome) return
        val className = event.className?.toString() ?: return
        val now = SystemClock.uptimeMillis()
        if (className.contains("MainSettings", ignoreCase = true)) {
            if (now - lastBounce < 2000) {
                lastBounce = 0
                DeviceSettings.startFirst(this, listOf(DeviceSettings.amazonMainSettings()))
            }
            return
        }
        if (!className.contains("Home", ignoreCase = true) || HomeGate.passThrough || HomeGate.held) return
        lastBounce = now
        openLauncher()
    }

    private var lastBounce = 0L
    private val apps = HashMap<String, Boolean>()

    private fun isApp(pkg: String): Boolean = apps.getOrPut(pkg) {
        (packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: packageManager.getLaunchIntentForPackage(pkg)) != null
    }

    override fun onInterrupt() {
    }

    private fun openLauncher() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_GO_HOME, true)
        try {
            startActivity(intent)
        } catch (e: Exception) {
        }
    }
}
