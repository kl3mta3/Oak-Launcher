package com.oaklauncher

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

class AppEntry(
    val pkg: String,
    val label: String,
    val launchIntent: Intent,
    val banner: Drawable?,
    val icon: Drawable?,
    val packArt: Drawable? = null,
)

fun Drawable.isWide(): Boolean = intrinsicHeight > 0 && intrinsicWidth.toFloat() / intrinsicHeight >= 1.3f

fun loadApps(
    context: Context,
    iconPack: String? = null,
    only: Set<String>? = null,
    known: Map<String, AppEntry> = emptyMap(),
): List<AppEntry> {
    val pm = context.packageManager
    val found = LinkedHashMap<String, AppEntry>()
    for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
        val query = Intent(Intent.ACTION_MAIN).addCategory(category)
        val matches = try {
            pm.queryIntentActivities(query, 0)
        } catch (e: Exception) {
            emptyList()
        }
        for (info in matches) {
            val activity = info.activityInfo ?: continue
            val pkg = activity.packageName
            if (pkg == context.packageName || found.containsKey(pkg)) continue
            if (only != null && pkg !in only) continue
            val loaded = known[pkg]
            if (loaded != null) {
                found[pkg] = loaded
                continue
            }
            val launch = Intent(Intent.ACTION_MAIN)
                .addCategory(category)
                .setClassName(pkg, activity.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val banner = try {
                activity.loadBanner(pm) ?: activity.applicationInfo.loadBanner(pm)
            } catch (e: Exception) {
                null
            }
            val icon = try {
                info.loadIcon(pm)
            } catch (e: Exception) {
                null
            }
            val label = try {
                info.loadLabel(pm).toString()
            } catch (e: Exception) {
                pkg
            }
            val wideIcon = icon?.takeIf {
                it.intrinsicHeight > 0 && it.intrinsicWidth.toFloat() / it.intrinsicHeight >= 1.5f
            }
            val packArt = iconPack?.let { IconPacks.drawableFor(context, it, launch.component) }
            found[pkg] = AppEntry(pkg, label, launch, banner ?: wideIcon, icon, packArt)
        }
    }
    return found.values.sortedBy { it.label.lowercase() }
}

fun orderedApps(apps: List<AppEntry>, config: LauncherConfig): List<AppEntry> {
    val position = config.order.withIndex().associate { it.value to it.index }
    return apps
        .filter { it.pkg !in config.hidden }
        .sortedWith(compareBy({ position[it.pkg] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
}

fun moveApp(visible: List<AppEntry>, pkg: String, delta: Int) {
    val list = visible.map { it.pkg }.toMutableList()
    val from = list.indexOf(pkg)
    val to = from + delta
    if (from < 0 || to !in list.indices) return
    list[from] = list[to]
    list[to] = pkg
    ConfigStore.update { it.copy(order = list) }
}
