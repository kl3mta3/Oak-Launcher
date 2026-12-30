package com.oaklauncher

import android.net.Uri
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class GitHubLocation(val owner: String, val repo: String, val ref: String?, val path: String) {
    val label: String get() = "$owner/$repo" + if (path.isEmpty()) "" else "/$path"

    fun child(name: String): GitHubLocation = copy(path = if (path.isEmpty()) name else "$path/$name")

    fun parent(): GitHubLocation? = if (path.isEmpty()) null else copy(path = path.substringBeforeLast('/', ""))
}

class RemoteEntry(val name: String, val isDir: Boolean, val downloadUrl: String?)

object Remote {
    private const val AGENT = "OakLauncher"

    fun normalize(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    }

    fun parseGitHub(url: String): GitHubLocation? {
        val uri = Uri.parse(url)
        val host = uri.host?.lowercase() ?: return null
        if (host != "github.com" && host != "www.github.com") return null
        val parts = uri.pathSegments
        return when {
            parts.size == 2 -> GitHubLocation(parts[0], parts[1].removeSuffix(".git"), null, "")
            parts.size >= 4 && parts[2] == "tree" ->
                GitHubLocation(parts[0], parts[1], parts[3], parts.drop(4).joinToString("/"))
            else -> null
        }
    }

    private fun directUrl(url: String): String {
        val uri = Uri.parse(url)
        val host = uri.host?.lowercase()
        val parts = uri.pathSegments
        if ((host == "github.com" || host == "www.github.com") && parts.size >= 5 && parts[2] == "blob") {
            val rest = parts.drop(3).joinToString("/") { Uri.encode(it) }
            return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/$rest"
        }
        return url
    }

    fun list(location: GitHubLocation): List<RemoteEntry>? {
        val path = Uri.encode(location.path, "/")
        val query = location.ref?.let { "?ref=" + Uri.encode(it) } ?: ""
        val address = "https://api.github.com/repos/${location.owner}/${location.repo}/contents/$path$query"
        return try {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("User-Agent", AGENT)
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != 200) {
                connection.disconnect()
                return null
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()
            val array = JSONArray(text)
            val entries = ArrayList<RemoteEntry>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val name = item.getString("name")
                val isDir = item.optString("type") == "dir"
                val download = if (item.isNull("download_url")) null else item.optString("download_url")
                if (isDir || (download != null && MediaTypes.kindOf(name) != null)) {
                    entries.add(RemoteEntry(name, isDir, download))
                }
            }
            entries.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        } catch (e: Exception) {
            null
        }
    }

    private fun extensionFor(url: String, contentType: String?): String? {
        val fromUrl = Uri.parse(url).lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (MediaTypes.kindOf("x.$fromUrl") != null) return fromUrl
        return when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "application/json" -> "json"
            else -> null
        }
    }

    fun download(url: String, dir: File): File? {
        var current = directUrl(url)
        try {
            repeat(6) {
                val connection = URL(current).openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.setRequestProperty("User-Agent", AGENT)
                val code = connection.responseCode
                if (code in 300..399) {
                    val next = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (next == null) return null
                    current = URL(URL(current), next).toString()
                    return@repeat
                }
                if (code != 200) {
                    connection.disconnect()
                    return null
                }
                val ext = extensionFor(current, connection.contentType)
                if (ext == null) {
                    connection.disconnect()
                    return null
                }
                val base = Uri.parse(current).lastPathSegment.orEmpty()
                    .substringBeforeLast('.')
                    .replace(Regex("[^A-Za-z0-9._ ()-]"), "_")
                    .trim().trimStart('.').take(80)
                    .ifEmpty { "download" }
                var file = File(dir, "$base.$ext")
                var count = 1
                while (file.exists()) {
                    file = File(dir, "$base ($count).$ext")
                    count++
                }
                connection.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                connection.disconnect()
                return file
            }
        } catch (e: Exception) {
        }
        return null
    }
}
