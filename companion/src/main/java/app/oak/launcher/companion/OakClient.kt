package app.oak.launcher.companion

import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class SendResult(val ok: Boolean, val message: String)

class TvApp(val pkg: String, val label: String)

object OakClient {
    private const val PORT = 8765

    private fun base(host: String): String {
        val clean = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        return "http://" + if (clean.contains(":")) clean else "$clean:$PORT"
    }

    fun pageUrl(host: String, code: String): String =
        base(host) + "/?code=" + Uri.encode(code.trim())

    private fun query(code: String, apply: String, pkg: String?, extra: Map<String, String>): String {
        val builder = Uri.Builder().appendQueryParameter("code", code.trim()).appendQueryParameter("apply", apply)
        if (!pkg.isNullOrEmpty()) builder.appendQueryParameter("pkg", pkg)
        extra.forEach { (key, value) -> builder.appendQueryParameter(key, value) }
        return builder.build().encodedQuery ?: ""
    }

    private fun readResult(connection: HttpURLConnection): SendResult {
        val code = connection.responseCode
        val stream = if (code >= 400) connection.errorStream else connection.inputStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return try {
            val json = JSONObject(text)
            if (json.optBoolean("ok")) {
                SendResult(true, json.optString("result", "Done"))
            } else {
                SendResult(false, json.optString("error", "The TV refused it"))
            }
        } catch (e: Exception) {
            SendResult(false, "Unexpected answer from the TV")
        }
    }

    fun address(host: String): String =
        host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/').substringBefore(':')

    fun config(host: String, code: String): JSONObject? = try {
        val connection = URL(base(host) + "/config?code=" + Uri.encode(code.trim())).openConnection() as HttpURLConnection
        connection.connectTimeout = 4000
        connection.readTimeout = 6000
        JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).takeIf { it.optBoolean("ok") }
    } catch (e: Exception) {
        null
    }

    fun enableHome(host: String, code: String): SendResult = tell(host, code, "/home/enable")

    fun tell(host: String, code: String, path: String): SendResult = try {
        val connection = URL(base(host) + path + "?code=" + Uri.encode(code.trim())).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 4000
        connection.readTimeout = 10000
        readResult(connection)
    } catch (e: Exception) {
        SendResult(false, "Oak did not answer after setup. Check the address and code.")
    }

    fun info(host: String): String? = try {
        val connection = URL(base(host) + "/info").openConnection() as HttpURLConnection
        connection.connectTimeout = 4000
        connection.readTimeout = 4000
        val text = connection.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(text)
        if (json.optString("app") == "oak") json.optString("name", "Oak") else null
    } catch (e: Exception) {
        null
    }

    fun apps(host: String, code: String): List<TvApp>? = try {
        val connection = URL(base(host) + "/apps?" + query(code, "none", null, emptyMap()))
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 15000
        if (connection.responseCode != 200) {
            null
        } else {
            val array = JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONArray("apps")
            (0 until array.length()).map {
                val item = array.getJSONObject(it)
                TvApp(item.getString("pkg"), item.getString("label"))
            }
        }
    } catch (e: Exception) {
        null
    }

    fun upload(
        host: String,
        code: String,
        name: String,
        length: Long,
        stream: InputStream,
        apply: String,
        pkg: String?,
        progress: (Float) -> Unit,
    ): SendResult = try {
        val address = base(host) + "/upload?" + query(code, apply, pkg, mapOf("name" to name))
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 120000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        connection.setFixedLengthStreamingMode(length)
        val buffer = ByteArray(64 * 1024)
        var sent = 0L
        connection.outputStream.use { out ->
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                sent += read
                progress(sent.toFloat() / length)
            }
        }
        readResult(connection)
    } catch (e: Exception) {
        SendResult(false, "Could not reach the TV")
    }

    fun fetch(host: String, code: String, link: String, apply: String, pkg: String?): SendResult = try {
        val address = base(host) + "/fetch?" + query(code, apply, pkg, mapOf("url" to link))
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 180000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(0)
        connection.outputStream.close()
        readResult(connection)
    } catch (e: Exception) {
        SendResult(false, "Could not reach the TV")
    }

    fun download(link: String, dir: File): File? = try {
        val text = link.trim()
        val address = if (text.startsWith("http://") || text.startsWith("https://")) text else "https://$text"
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 60000
        connection.setRequestProperty("User-Agent", "OakLauncherCompanion")
        if (connection.responseCode != 200) {
            null
        } else {
            val fromUrl = Uri.parse(connection.url.toString()).lastPathSegment.orEmpty()
            val name = fromUrl.ifEmpty { "download-" + System.currentTimeMillis() }
            val file = File(dir, name)
            connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            file
        }
    } catch (e: Exception) {
        null
    }
}
