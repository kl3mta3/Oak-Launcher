package com.oaklauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream

class IconPack(val id: String, val label: String)

class PackIcon(val pack: String, val name: String)

object IconPacks {
    private const val FILE = "file:"

    private val actions = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
    )

    private class Loaded(
        val res: Resources,
        val resPkg: String,
        val byComponent: Map<String, String>,
        val byPackage: Map<String, String>,
        val names: List<String>,
    )

    private val cache = HashMap<String, Loaded>()

    fun installed(context: Context): List<IconPack> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, IconPack>()
        for (action in actions) {
            val matches = try {
                pm.queryIntentActivities(Intent(action), 0)
            } catch (e: Exception) {
                emptyList()
            }
            for (info in matches) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (found.containsKey(pkg)) continue
                val label = try {
                    info.activityInfo.applicationInfo.loadLabel(pm).toString()
                } catch (e: Exception) {
                    pkg
                }
                found[pkg] = IconPack(pkg, "$label (installed app)")
            }
        }
        return found.values.sortedBy { it.label.lowercase() } + Addons.downloadedIconLibraries(context)
    }

    @Synchronized
    fun forget(id: String) {
        cache.remove(id)
    }

    @Synchronized
    private fun load(context: Context, id: String): Loaded? {
        cache[id]?.let { return it }
        return try {
            val pm = context.packageManager
            val res: Resources
            val resPkg: String
            if (id.startsWith(FILE)) {
                val path = Addons.fileFor(context, id.removePrefix(FILE)).absolutePath
                val info = pm.getPackageArchiveInfo(path, 0) ?: return null
                val appInfo = info.applicationInfo ?: return null
                appInfo.sourceDir = path
                appInfo.publicSourceDir = path
                res = pm.getResourcesForApplication(appInfo)
                resPkg = info.packageName
            } else {
                res = pm.getResourcesForApplication(id)
                resPkg = id
            }
            val components = HashMap<String, String>()
            val packages = HashMap<String, String>()
            val xmlId = res.getIdentifier("appfilter", "xml", resPkg)
            val parser: XmlPullParser = if (xmlId != 0) {
                res.getXml(xmlId)
            } else {
                XmlPullParserFactory.newInstance().newPullParser().apply {
                    setInput(res.assets.open("appfilter.xml"), "UTF-8")
                }
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val component = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    if (!component.isNullOrEmpty() && !drawable.isNullOrEmpty()) {
                        components.putIfAbsent(component, drawable)
                        val appPkg = component.substringAfter('{', "").substringBefore('/', "")
                        if (appPkg.isNotEmpty()) packages.putIfAbsent(appPkg, drawable)
                    }
                }
                event = parser.next()
            }
            val loaded = Loaded(res, resPkg, components, packages, components.values.distinct().sorted())
            cache[id] = loaded
            loaded
        } catch (e: Exception) {
            null
        }
    }

    fun iconNames(context: Context, id: String): List<String> = load(context, id)?.names ?: emptyList()

    fun allIcons(context: Context): List<PackIcon> =
        installed(context).flatMap { pack -> iconNames(context, pack.id).map { PackIcon(pack.id, it) } }

    fun drawableByName(context: Context, id: String, name: String): Drawable? {
        val loaded = load(context, id) ?: return null
        return try {
            val resId = loaded.res.getIdentifier(name, "drawable", loaded.resPkg)
            if (resId == 0) null else loaded.res.getDrawable(resId, null)
        } catch (e: Exception) {
            null
        }
    }

    fun drawableFor(context: Context, id: String, component: ComponentName?): Drawable? {
        if (component == null) return null
        val loaded = load(context, id) ?: return null
        val name = loaded.byComponent["ComponentInfo{${component.packageName}/${component.className}}"]
            ?: loaded.byPackage[component.packageName]
            ?: return null
        return drawableByName(context, id, name)
    }

    fun png(drawable: Drawable, maxWidth: Int): ByteArray {
        val sourceWidth = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else maxWidth
        val sourceHeight = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else maxWidth
        val width = if (sourceWidth < 200) minOf(maxWidth, 512) else minOf(sourceWidth, maxWidth)
        val height = maxOf(1, (sourceHeight.toLong() * width / sourceWidth).toInt())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }
}
