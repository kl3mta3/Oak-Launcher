package com.oaklauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WallpaperPlugin(val pkg: String, val service: String, val label: String, val settingsActivity: String?) {
    val id: String get() = "$pkg/$service"
}

class PluginWallpaper(val uri: String, val type: Int, val title: String?)

object WallpaperPlugins {
    private const val ACTION = "tv.projectivy.plugin.WALLPAPER_PROVIDER"
    private const val DESCRIPTOR = "tv.projectivy.plugin.wallpaperprovider.api.IWallpaperProviderService"

    const val TYPE_IMAGE = 0
    const val TYPE_DRAWABLE = 1
    const val TYPE_ANIMATED_DRAWABLE = 2
    const val TYPE_LOTTIE = 3
    const val TYPE_VIDEO = 4
    const val TYPE_COLOR = 5

    fun installed(context: Context): List<WallpaperPlugin> {
        val pm = context.packageManager
        val found = try {
            pm.queryIntentServices(Intent(ACTION), PackageManager.GET_META_DATA)
        } catch (e: Exception) {
            emptyList()
        }
        return found.mapNotNull { info ->
            val service = info.serviceInfo ?: return@mapNotNull null
            val label = try {
                service.loadLabel(pm).toString()
            } catch (e: Exception) {
                service.packageName
            }
            val settings = service.metaData?.getString("settingsActivity")?.let {
                if (it.startsWith(".")) service.packageName + it else it
            }
            WallpaperPlugin(service.packageName, service.name, label, settings)
        }.sortedBy { it.label.lowercase() }
    }

    fun find(context: Context, id: String?): WallpaperPlugin? =
        if (id == null) null else installed(context).firstOrNull { it.id == id }

    fun settingsIntent(plugin: WallpaperPlugin): Intent? {
        val activity = plugin.settingsActivity ?: return null
        return Intent(Intent.ACTION_MAIN).setClassName(plugin.pkg, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun parse(reply: Parcel, fields: Int): List<PluginWallpaper>? {
        val count = reply.readInt()
        if (count < 0) return emptyList()
        if (count > 2000) return null
        val result = ArrayList<PluginWallpaper>(count)
        for (i in 0 until count) {
            if (reply.dataAvail() < 4) return null
            if (reply.readInt() == 0) continue
            val uri = reply.readString() ?: return null
            val type = reply.readInt()
            reply.readInt()
            val title = reply.readString()
            reply.readString()
            reply.readString()
            if (fields >= 7) reply.readString()
            if (type !in TYPE_IMAGE..TYPE_COLOR) return null
            result.add(PluginWallpaper(uri, type, title))
        }
        return if (reply.dataAvail() == 0) result else null
    }

    fun fetch(context: Context, plugin: WallpaperPlugin): List<PluginWallpaper>? {
        val latch = CountDownLatch(1)
        var binder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder = service
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) {
            }
        }
        val intent = Intent(ACTION).setClassName(plugin.pkg, plugin.service)
        val bound = try {
            context.applicationContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            false
        }
        if (!bound) return null
        try {
            if (!latch.await(8, TimeUnit.SECONDS)) return null
            val remote = binder ?: return null
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeInt(1)
                data.writeInt(1)
                if (!remote.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)) return null
                reply.readException()
                val start = reply.dataPosition()
                parse(reply, 7)?.let { return it }
                reply.setDataPosition(start)
                return parse(reply, 6)
            } finally {
                data.recycle()
                reply.recycle()
            }
        } catch (e: Exception) {
            return null
        } finally {
            try {
                context.applicationContext.unbindService(connection)
            } catch (e: Exception) {
            }
        }
    }
}
