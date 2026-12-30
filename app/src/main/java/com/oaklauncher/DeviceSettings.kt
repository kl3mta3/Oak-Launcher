package com.oaklauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

class SettingsPage(val title: String, val detail: String, val pkg: String, val className: String) {
    fun intent(): Intent = Intent(Intent.ACTION_MAIN)
        .setClassName(pkg, className)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

enum class DeviceLink(val title: String, val keywords: List<String>, val actions: List<String>) {
    ALL("Device settings", emptyList(), listOf(Settings.ACTION_SETTINGS)),
    BLUETOOTH(
        "Bluetooth and controllers",
        listOf("bluetooth", "controller"),
        listOf(Settings.ACTION_BLUETOOTH_SETTINGS),
    ),
    NETWORK(
        "Network",
        listOf("network", "wifi"),
        listOf(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS),
    ),
    APPS(
        "Applications",
        listOf("applications"),
        listOf(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, Settings.ACTION_APPLICATION_SETTINGS),
    ),
    DISPLAY(
        "Display and sound",
        listOf("display"),
        listOf(Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SOUND_SETTINGS),
    ),
    ACCESSIBILITY("Accessibility", listOf("accessibility"), listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
    DEVELOPER(
        "Developer options",
        listOf("developer", "development"),
        listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    ),
    ABOUT("My Fire TV", listOf("deviceactivity", "about"), listOf(Settings.ACTION_DEVICE_INFO_SETTINGS)),
}

object DeviceSettings {
    private val settingsPackages = listOf(
        "com.amazon.tv.settings.v2",
        "com.amazon.tv.settings",
        "com.android.tv.settings",
        "com.android.settings",
    )

    @Volatile
    private var cache: List<SettingsPage>? = null

    fun pages(context: Context): List<SettingsPage> {
        cache?.let { return it }
        val pm = context.packageManager
        val names = LinkedHashSet<String>(settingsPackages)
        try {
            pm.getInstalledPackages(0).forEach {
                if (it.packageName.contains("settings", ignoreCase = true)) names.add(it.packageName)
            }
        } catch (e: Exception) {
        }
        val result = ArrayList<SettingsPage>()
        for (name in names) {
            val info = try {
                pm.getPackageInfo(name, PackageManager.GET_ACTIVITIES)
            } catch (e: Exception) {
                continue
            }
            for (activity in info.activities ?: continue) {
                if (!activity.exported || !activity.enabled || activity.permission != null) continue
                val short = activity.name.substringAfterLast('.')
                val label = try {
                    activity.loadLabel(pm).toString()
                } catch (e: Exception) {
                    short
                }
                result.add(SettingsPage(label, "$short  ($name)", name, activity.name))
            }
        }
        cache = result
        return result
    }

    fun open(context: Context, link: DeviceLink) {
        val pm = context.packageManager
        val candidates = ArrayList<Intent>()
        if (link == DeviceLink.ALL) {
            candidates.add(amazonMainSettings())
            for (pkg in settingsPackages) {
                val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
                if (launch != null) candidates.add(launch)
            }
        } else {
            pages(context)
                .filter { page ->
                    page.pkg.startsWith("com.amazon") &&
                        link.keywords.any { page.className.substringAfterLast('.').contains(it, ignoreCase = true) }
                }
                .forEach { candidates.add(it.intent()) }
        }
        link.actions.forEach { candidates.add(Intent(it)) }
        if (!startFirst(context, candidates)) {
            Toast.makeText(
                context,
                "Could not open ${link.title}. Try \"All settings pages\".",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun amazonMainSettings(): Intent = Intent("amazon.intent.action.MAINSETTINGS")
        .addCategory("android.intent.category.MAINSETTINGS")
        .setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.MainSettingsActivity")

    fun startFirst(context: Context, candidates: List<Intent>): Boolean {
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) continue
            try {
                context.startActivity(intent)
                return true
            } catch (e: Exception) {
            }
        }
        return false
    }

    fun appInfo(context: Context, pkg: String) {
        val uri = Uri.fromParts("package", pkg, null)
        val ok = startFirst(context, listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)))
        if (!ok) Toast.makeText(context, "Could not open app info", Toast.LENGTH_SHORT).show()
    }

    fun uninstall(context: Context, pkg: String) {
        val uri = Uri.fromParts("package", pkg, null)
        val ok = startFirst(context, listOf(Intent(Intent.ACTION_DELETE, uri)))
        if (!ok) Toast.makeText(context, "Could not start uninstall", Toast.LENGTH_SHORT).show()
    }
}
