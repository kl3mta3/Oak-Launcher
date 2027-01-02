package com.oaklauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

object OakServer {
    const val PORT = 8765
    private const val SERVICE_TYPE = "_oak._tcp"

    lateinit var receivedDir: File
        private set
    private lateinit var appContext: Context
    private var started = false
    private val pool = Executors.newCachedThreadPool()

    private val registration = object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {}
        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        override fun onServiceUnregistered(info: NsdServiceInfo) {}
        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
    }

    @Synchronized
    fun start(context: Context) {
        if (started) return
        started = true
        appContext = context.applicationContext
        receivedDir = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "received").apply { mkdirs() }
        if (ConfigStore.config.value.linkCode.isEmpty()) newCode()
        thread(isDaemon = true, name = "oak-server") { serve() }
        try {
            val info = NsdServiceInfo().apply {
                serviceName = "Oak " + Build.MODEL
                serviceType = SERVICE_TYPE
                port = PORT
            }
            val manager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
        } catch (e: Exception) {
        }
    }

    fun newCode() {
        val code = (1000..9999).random().toString()
        ConfigStore.update { it.copy(linkCode = code) }
    }

    fun address(): String? {
        try {
            for (network in NetworkInterface.getNetworkInterfaces()) {
                if (!network.isUp || network.isLoopback) continue
                for (address in network.inetAddresses) {
                    if (address is Inet4Address && address.isSiteLocalAddress) return address.hostAddress
                }
            }
        } catch (e: Exception) {
        }
        return null
    }

    private fun serve() {
        while (true) {
            try {
                ServerSocket(PORT).use { server ->
                    while (true) {
                        val socket = server.accept()
                        pool.execute { handle(socket) }
                    }
                }
            } catch (e: Exception) {
                Thread.sleep(5000)
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        while (builder.length < 8192) {
            val value = input.read()
            if (value < 0) return if (builder.isEmpty()) null else builder.toString()
            if (value == '\n'.code) return builder.toString().trimEnd('\r')
            builder.append(value.toChar())
        }
        return null
    }

    private fun readBody(input: InputStream, length: Int): ByteArray? {
        val bytes = ByteArray(length)
        var done = 0
        while (done < length) {
            val read = input.read(bytes, done, length - done)
            if (read < 0) return null
            done += read
        }
        return bytes
    }

    private fun respond(out: OutputStream, status: String, type: String, body: ByteArray) {
        val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray())
        out.write(body)
        out.flush()
    }

    private fun json(out: OutputStream, status: String, value: JSONObject) {
        respond(out, status, "application/json", value.toString().toByteArray())
    }

    private fun ok(out: OutputStream, result: String) {
        json(out, "200 OK", JSONObject().put("ok", true).put("result", result))
    }

    private fun fail(out: OutputStream, status: String, message: String) {
        json(out, status, JSONObject().put("ok", false).put("error", message))
    }

    private fun safeName(raw: String?): String {
        val cleaned = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ ()-]"), "_").trim().trimStart('.')
        return cleaned.ifEmpty { "file-" + System.currentTimeMillis() }.take(120)
    }

    fun freeFile(name: String): File {
        var file = File(receivedDir, name)
        var count = 1
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        while (file.exists()) {
            file = File(receivedDir, if (ext.isEmpty()) "$base ($count)" else "$base ($count).$ext")
            count++
        }
        return file
    }

    private fun libraryFile(name: String?): File? {
        val file = File(receivedDir, safeName(name))
        return if (file.isFile) file else null
    }

    private fun applyFile(file: File, mode: String?, pkg: String?): String {
        if (mode != "wallpaper" && mode != "card") return "Saved on the TV"
        val ref = ConfigStore.importMedia(file) ?: return "Saved, but it is not a picture, video or Lottie file"
        return if (mode == "wallpaper") {
            ConfigStore.setWallpaper(ref)
            ConfigStore.update { it.copy(wallpaperPlugin = null) }
            "Set as the wallpaper"
        } else if (!pkg.isNullOrEmpty()) {
            ConfigStore.setCardMedia(pkg, ref)
            "Set as card art"
        } else {
            ConfigStore.fileFor(ref).delete()
            "Saved, but no app was chosen for the card"
        }
    }

    private fun thumbnail(file: File): ByteArray? {
        val dir = File(appContext.cacheDir, "thumbs").apply { mkdirs() }
        val cached = File(dir, file.name + "-" + file.lastModified() + ".jpg")
        if (cached.exists()) return cached.readBytes()
        val source: Bitmap = when (MediaTypes.kindOf(file.name)) {
            MediaKind.VIDEO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.frameAtTime
                } catch (e: Exception) {
                    null
                } finally {
                    try {
                        retriever.release()
                    } catch (e: Exception) {
                    }
                }
            }
            MediaKind.IMAGE -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 800) sample *= 2
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            else -> null
        } ?: return null
        val width = minOf(400, source.width)
        val height = maxOf(1, source.height * width / source.width)
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        val bytes = out.toByteArray()
        try {
            cached.writeBytes(bytes)
        } catch (e: Exception) {
        }
        return bytes
    }

    private fun page(): ByteArray = try {
        appContext.assets.open("panel.html").use { it.readBytes() }
    } catch (e: Exception) {
        "Oak".toByteArray()
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 6000
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val out = socket.getOutputStream()
            val request = readLine(input)?.split(" ") ?: return
            if (request.size < 2) return
            socket.soTimeout = 60000
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val split = line.indexOf(':')
                if (split > 0) headers[line.substring(0, split).trim().lowercase()] = line.substring(split + 1).trim()
            }
            val method = request[0]
            val uri = Uri.parse("http://oak" + request[1])
            val path = uri.path ?: "/"
            fun q(name: String): String? = uri.getQueryParameter(name)

            if (method == "GET" && path == "/") {
                respond(out, "200 OK", "text/html; charset=utf-8", page())
                return
            }
            if (method == "GET" && path == "/icon.png") {
                val bytes = try {
                    appContext.assets.open("icon.png").use { it.readBytes() }
                } catch (e: Exception) {
                    ByteArray(0)
                }
                respond(out, "200 OK", "image/png", bytes)
                return
            }
            if (method == "GET" && path == "/info") {
                json(out, "200 OK", JSONObject().put("ok", true).put("app", "oak").put("name", Build.MODEL))
                return
            }
            val code = q("code") ?: headers["x-oak-code"]
            if (code.isNullOrEmpty() || code != ConfigStore.config.value.linkCode) {
                fail(out, "403 Forbidden", "Wrong code. Find it on the TV under Oak settings, Pair a phone.")
                return
            }
            val route = "$method $path"
            RemoteEdit.touch()
            when (route) {
                "POST /edit/start" -> {
                    RemoteEdit.start(appContext)
                    ok(out, "The TV is showing your edits")
                }
                "POST /edit/stop" -> {
                    RemoteEdit.stop()
                    ok(out, "Edit mode closed on the TV")
                }
                "POST /edit/select" -> {
                    RemoteEdit.select(q("row")?.ifEmpty { null }, q("app")?.ifEmpty { null })
                    json(out, "200 OK", JSONObject().put("ok", true).put("editing", RemoteEdit.active.value))
                }
                "GET /edit/state" -> {
                    json(out, "200 OK", JSONObject().put("ok", true).put("editing", RemoteEdit.active.value))
                }
                "GET /apps" -> {
                    val apps = JSONArray()
                    loadApps(appContext).forEach { apps.put(JSONObject().put("pkg", it.pkg).put("label", it.label)) }
                    json(out, "200 OK", JSONObject().put("ok", true).put("apps", apps))
                }
                "GET /config" -> {
                    val text = ConfigStore.encode(ConfigStore.config.value.copy(linkCode = ""))
                    json(out, "200 OK", JSONObject().put("ok", true).put("config", JSONObject(text))
                        .put("homeService", HomeGate.serviceEnabled(appContext)).put("homeReady", HomeGate.canRepair(appContext))
                        .put("airplay", AirPlay.installed(appContext)).put("airplayOpens", AirPlay.opensByItself(appContext)))
                }
                "POST /config" -> {
                    val length = headers["content-length"]?.toIntOrNull()
                    if (length == null || length <= 0 || length > 2_000_000) {
                        fail(out, "400 Bad Request", "No settings were sent")
                        return
                    }
                    val body = readBody(input, length)
                    if (body == null || !ConfigStore.applyRemote(String(body, Charsets.UTF_8))) {
                        fail(out, "400 Bad Request", "The TV could not read those settings")
                    } else {
                        ok(out, "Saved")
                    }
                }
                "POST /home/enable" -> {
                    if (HomeGate.ensureService(appContext)) ok(out, "The Home button service is on")
                    else fail(out, "409 Conflict", "Oak could not switch the Home button service on")
                }
                "POST /setup/wait" -> {
                    HomeGate.holdBack(95_000)
                    ok(out, "Oak will stay back while the TV asks")
                }
                "POST /setup/done" -> {
                    HomeGate.holdBack(0)
                    ok(out, "Done")
                }
                "GET /library" -> {
                    val files = JSONArray()
                    receivedDir.listFiles().orEmpty()
                        .filter { it.isFile && MediaTypes.kindOf(it.name) != null }
                        .sortedByDescending { it.lastModified() }
                        .forEach {
                            files.put(
                                JSONObject().put("name", it.name)
                                    .put("kind", MediaTypes.kindOf(it.name)!!.name.lowercase())
                                    .put("size", it.length()),
                            )
                        }
                    json(out, "200 OK", JSONObject().put("ok", true).put("files", files))
                }
                "GET /library/thumb" -> {
                    val bytes = libraryFile(q("name"))?.let { thumbnail(it) }
                    if (bytes == null) fail(out, "404 Not Found", "No preview") else respond(out, "200 OK", "image/jpeg", bytes)
                }
                "POST /library/apply" -> {
                    val file = libraryFile(q("name"))
                    if (file == null) fail(out, "404 Not Found", "That file is no longer on the TV") else ok(out, applyFile(file, q("apply"), q("pkg")))
                }
                "POST /library/delete" -> {
                    val file = libraryFile(q("name"))
                    if (file == null || !file.delete()) fail(out, "404 Not Found", "That file is no longer on the TV") else ok(out, "Deleted from the library")
                }
                "GET /plugins" -> {
                    val list = JSONArray()
                    WallpaperPlugins.installed(appContext).forEach {
                        list.put(JSONObject().put("id", it.id).put("label", it.label))
                    }
                    json(out, "200 OK", JSONObject().put("ok", true).put("plugins", list))
                }
                "GET /packs" -> {
                    val packs = JSONArray()
                    IconPacks.installed(appContext).forEach {
                        packs.put(JSONObject().put("pkg", it.id).put("label", it.label))
                    }
                    json(out, "200 OK", JSONObject().put("ok", true).put("packs", packs))
                }
                "GET /pack/icons" -> {
                    val wanted = q("pack").orEmpty()
                    val icons = JSONArray()
                    val list = if (wanted.isEmpty() || wanted == "all") {
                        IconPacks.allIcons(appContext)
                    } else {
                        IconPacks.iconNames(appContext, wanted).map { PackIcon(wanted, it) }
                    }
                    list.forEach { icons.put(JSONObject().put("p", it.pack).put("n", it.name)) }
                    json(out, "200 OK", JSONObject().put("ok", true).put("icons", icons))
                }
                "GET /pack/icon" -> {
                    val drawable = IconPacks.drawableByName(appContext, q("pack").orEmpty(), q("name").orEmpty())
                    if (drawable == null) {
                        fail(out, "404 Not Found", "That icon is not in the pack")
                    } else {
                        respond(out, "200 OK", "image/png", IconPacks.png(drawable, 240))
                    }
                }
                "POST /pack/apply" -> {
                    val target = q("pkg")
                    val drawable = IconPacks.drawableByName(appContext, q("pack").orEmpty(), q("name").orEmpty())
                    val ref = if (drawable == null || target.isNullOrEmpty()) {
                        null
                    } else {
                        ConfigStore.importPng(IconPacks.png(drawable, 960))
                    }
                    if (ref == null || target == null) {
                        fail(out, "400 Bad Request", "Choose an app and an icon first")
                    } else {
                        ConfigStore.setCardMedia(target, ref)
                        ok(out, "Card art updated on the TV")
                    }
                }
                "POST /card/reset" -> {
                    val target = q("pkg")
                    if (target.isNullOrEmpty()) {
                        fail(out, "400 Bad Request", "Choose an app first")
                    } else {
                        ConfigStore.setCardMedia(target, null)
                        ok(out, "Card art reset")
                    }
                }
                "GET /addons" -> {
                    val list = JSONArray()
                    Addons.catalog.forEach {
                        list.put(
                            JSONObject().put("id", it.id).put("name", it.name).put("author", it.author)
                                .put("kind", it.kind.name.lowercase()).put("licence", it.licence)
                                .put("state", Addons.state(appContext, it))
                                .put("ready", Addons.isReady(appContext, it)),
                        )
                    }
                    json(out, "200 OK", JSONObject().put("ok", true).put("addons", list))
                }
                "POST /addons/get" -> {
                    val addon = Addons.catalog.firstOrNull { it.id == q("id") }
                    if (addon == null) {
                        fail(out, "404 Not Found", "Unknown add-on")
                    } else {
                        Addons.get(appContext, addon)
                        ok(out, if (addon.kind == AddonKind.ICONS) "Downloading on the TV" else "Downloading. Confirm the install on the TV.")
                    }
                }
                "POST /addons/remove" -> {
                    val addon = Addons.catalog.firstOrNull { it.id == q("id") }
                    if (addon == null || addon.kind != AddonKind.ICONS) {
                        fail(out, "400 Bad Request", "Plugins are removed from the TV's own app settings")
                    } else {
                        Addons.remove(appContext, addon)
                        ok(out, "Removed")
                    }
                }
                "POST /upload" -> {
                    val length = headers["content-length"]?.toLongOrNull()
                    if (length == null || length <= 0) {
                        fail(out, "411 Length Required", "The file size was not sent")
                        return
                    }
                    if (receivedDir.usableSpace < length + 50_000_000L) {
                        fail(out, "507 Insufficient Storage", "The TV does not have enough free space")
                        return
                    }
                    val file = freeFile(safeName(q("name")))
                    var left = length
                    val buffer = ByteArray(64 * 1024)
                    file.outputStream().use { target ->
                        while (left > 0) {
                            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                            if (read < 0) break
                            target.write(buffer, 0, read)
                            left -= read
                        }
                    }
                    if (left > 0) {
                        file.delete()
                        fail(out, "400 Bad Request", "The upload was cut short")
                        return
                    }
                    val result = applyFile(file, q("apply"), q("pkg"))
                    json(out, "200 OK", JSONObject().put("ok", true).put("name", file.name).put("result", result))
                }
                "POST /play" -> {
                    val result = PlayLink.open(appContext, q("url").orEmpty(), q("t")?.toLongOrNull())
                    if (result.ok) ok(out, result.message) else fail(out, "409 Conflict", result.message)
                }
                "POST /fetch" -> {
                    val link = q("url")
                    if (link.isNullOrBlank()) {
                        fail(out, "400 Bad Request", "No link was sent")
                        return
                    }
                    val file = Remote.download(Remote.normalize(link), receivedDir)
                    if (file == null) {
                        fail(out, "502 Bad Gateway", "The TV could not download a picture, video or Lottie file from that link")
                        return
                    }
                    val result = applyFile(file, q("apply"), q("pkg"))
                    json(out, "200 OK", JSONObject().put("ok", true).put("name", file.name).put("result", result))
                }
                else -> fail(out, "404 Not Found", "Unknown request")
            }
        } catch (e: Exception) {
        } finally {
            try {
                socket.close()
            } catch (e: Exception) {
            }
        }
    }
}
