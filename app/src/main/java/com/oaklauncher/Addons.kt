package com.oaklauncher

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

enum class AddonKind { ICONS, WALLPAPER }

class Addon(
    val id: String,
    val name: String,
    val author: String,
    val kind: AddonKind,
    val repo: String,
    val asset: String,
    val licence: String,
)

object Addons {
    val catalog = listOf(
        Addon(
            "projectivy-icons", "Projectivy Icon Pack", "SicMundus86", AddonKind.ICONS,
            "SicMundus86/ProjectivyIconPack", ".apk", "No licence declared; its author says free for everyone",
        ),
        Addon(
            "minimalist-icons", "Minimalist TV icons", "hqn-scl", AddonKind.ICONS,
            "hqn-scl/android-tv-minimalist-icon-pack", ".apk", "No licence declared",
        ),
        Addon(
            "corebuilds-icons", "Core Builds icon pack", "brevityA", AddonKind.ICONS,
            "brevityA/CoreBuildsApps", "iconpack-release.apk", "MIT",
        ),
        Addon(
            "arcticons", "Arcticons line icons", "Arcticons Team", AddonKind.ICONS,
            "Arcticons-Team/Arcticons", "dayNight", "GPL-3.0, icons CC BY-SA 4.0",
        ),
        Addon(
            "overflight", "Overflight aerial wallpapers", "spocky", AddonKind.WALLPAPER,
            "spocky/projectivy-plugin-wallpaper-overflight", "ProjectivyPlugin-Overflight.apk", "Apache-2.0",
        ),
        Addon(
            "trakt-backdrops", "Trakt list backdrops", "johnneerdael", AddonKind.WALLPAPER,
            "johnneerdael/traktlistbackdrops", ".apk", "Apache-2.0",
        ),
        Addon(
            "minimalistic-wallpaper", "Minimalistic wallpaper", "DenverCoder1", AddonKind.WALLPAPER,
            "DenverCoder1/projectivity-plugin-minimalistic-wallpaper", ".apk", "Apache-2.0",
        ),
    )

    private val progress = MutableStateFlow<Map<String, String>>(emptyMap())
    val status: StateFlow<Map<String, String>> = progress

    private fun say(id: String, text: String?) {
        val next = progress.value.toMutableMap()
        if (text == null) next.remove(id) else next[id] = text
        progress.value = next
    }

    private fun dir(context: Context): File = File(context.filesDir, "addons").apply { mkdirs() }

    fun fileFor(context: Context, id: String): File = File(dir(context), "$id.apk")

    fun isDownloaded(context: Context, addon: Addon): Boolean = fileFor(context, addon.id).exists()

    fun downloadedIconLibraries(context: Context): List<IconPack> =
        catalog.filter { it.kind == AddonKind.ICONS && isDownloaded(context, it) }
            .map { IconPack("file:" + it.id, it.name) }

    private fun prefs(context: Context) = context.getSharedPreferences("addons", Context.MODE_PRIVATE)

    fun isInstalled(context: Context, addon: Addon): Boolean {
        val pkg = prefs(context).getString(addon.id, null) ?: return false
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun state(context: Context, addon: Addon): String {
        progress.value[addon.id]?.let { if (!(it.startsWith("Downloaded.") && isInstalled(context, addon))) return it }
        return if (addon.kind == AddonKind.ICONS) {
            if (isDownloaded(context, addon)) "Added" else "Not added"
        } else {
            if (isInstalled(context, addon)) "Installed" else "Not installed"
        }
    }

    fun isReady(context: Context, addon: Addon): Boolean =
        if (addon.kind == AddonKind.ICONS) isDownloaded(context, addon) else isInstalled(context, addon)

    fun remove(context: Context, addon: Addon) {
        fileFor(context, addon.id).delete()
        IconPacks.forget("file:" + addon.id)
        say(addon.id, null)
    }

    private fun findAsset(addon: Addon): Pair<String, Long>? {
        val connection = URL("https://api.github.com/repos/${addon.repo}/releases/latest")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "OakLauncher")
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        if (connection.responseCode != 200) return null
        val text = connection.inputStream.bufferedReader().use { it.readText() }
        connection.disconnect()
        val assets = JSONObject(text).getJSONArray("assets")
        var fallback: Pair<String, Long>? = null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.getString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val entry = asset.getString("browser_download_url") to asset.optLong("size", 0L)
            if (name.equals(addon.asset, ignoreCase = true)) return entry
            if (fallback == null && name.contains(addon.asset, ignoreCase = true)) fallback = entry
        }
        return fallback
    }

    private fun download(address: String, size: Long, target: File, id: String): Boolean {
        var current = address
        repeat(6) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "OakLauncher")
            val code = connection.responseCode
            if (code in 300..399) {
                val next = connection.getHeaderField("Location")
                connection.disconnect()
                if (next == null) return false
                current = URL(URL(current), next).toString()
                return@repeat
            }
            if (code != 200) {
                connection.disconnect()
                return false
            }
            val total = if (size > 0) size else connection.contentLengthLong
            val temp = File(target.parentFile, target.name + ".part")
            var done = 0L
            var shown = -1
            val buffer = ByteArray(64 * 1024)
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else -1
                        if (percent != shown) {
                            shown = percent
                            say(id, if (percent >= 0) "Downloading $percent%" else "Downloading")
                        }
                    }
                }
            }
            connection.disconnect()
            target.delete()
            return temp.renameTo(target)
        }
        return false
    }

    fun get(context: Context, addon: Addon) {
        if (progress.value[addon.id]?.startsWith("Downloading") == true) return
        if (progress.value[addon.id] == "Looking it up") return
        val app = context.applicationContext
        say(addon.id, "Looking it up")
        thread(name = "oak-addon") {
            try {
                val asset = findAsset(addon)
                if (asset == null) {
                    say(addon.id, "Could not find the download. Try again later.")
                    return@thread
                }
                val target = if (addon.kind == AddonKind.ICONS) {
                    fileFor(app, addon.id)
                } else {
                    File(File(app.cacheDir, "install").apply { mkdirs() }, addon.id + ".apk")
                }
                if (target.parentFile!!.usableSpace < asset.second + 80_000_000L) {
                    say(addon.id, "Not enough free space on this device")
                    return@thread
                }
                if (!download(asset.first, asset.second, target, addon.id)) {
                    say(addon.id, "The download failed")
                    return@thread
                }
                if (addon.kind == AddonKind.ICONS) {
                    IconPacks.forget("file:" + addon.id)
                    say(addon.id, null)
                } else {
                    app.packageManager.getPackageArchiveInfo(target.absolutePath, 0)?.packageName?.let {
                        prefs(app).edit().putString(addon.id, it).apply()
                    }
                    val uri = FileProvider.getUriForFile(app, app.packageName + ".files", target)
                    val intent = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    app.startActivity(intent)
                    say(addon.id, "Downloaded. Confirm the install on the TV screen.")
                }
            } catch (e: Exception) {
                say(addon.id, "Something went wrong: " + (e.message ?: "unknown error"))
            }
        }
    }
}
