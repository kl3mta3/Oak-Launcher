package com.oaklauncher

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class MediaKind { IMAGE, VIDEO, LOTTIE }

@Serializable
data class MediaRef(val file: String, val kind: MediaKind)

@Serializable
data class CardConfig(val media: MediaRef? = null, val tint: Int? = null, val width: Int? = null)

@Serializable
enum class RowAlign { LEFT, CENTER, RIGHT }

@Serializable
data class RowConfig(
    val id: String,
    val title: String = "",
    val apps: List<String> = emptyList(),
    val startMargin: Int = 48,
    val align: RowAlign = RowAlign.LEFT,
    val showTitle: Boolean = true,
    val topGap: Int = 0,
    val cardWidth: Int? = null,
    val glowMode: Int = 0,
    val glowColor: Int? = null,
)

@Serializable
data class LauncherConfig(
    val wallpaper: MediaRef? = null,
    val wallpaperDim: Float = 0.35f,
    val cards: Map<String, CardConfig> = emptyMap(),
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val takeHome: Boolean = true,
    val openOnBoot: Boolean = true,
    val openOnWake: Boolean = true,
    val rows: List<RowConfig> = emptyList(),
    val showAllApps: Boolean = true,
    val cardWidth: Int = 158,
    val cardCorner: Int = 10,
    val tint: Int? = null,
    val tintStrength: Float = 0.3f,
    val links: List<String> = emptyList(),
    val linkCode: String = "",
    val clockRight: Boolean = false,
    val showClock: Boolean = true,
    val showBluetooth: Boolean = true,
    val showNetwork: Boolean = true,
    val showDeviceSettings: Boolean = true,
    val showAppNames: Boolean = true,
    val showRowTitles: Boolean = true,
    val rowsTop: Int = 0,
    val rowGap: Int = 0,
    val topBarFixed: Boolean = false,
    val homeScroll: Boolean = true,
    val glowColor: Int? = null,
    val glowSize: Int = 12,
    val focusColor: Int = -1,
    val focusGlow: Boolean = false,
    val iconPack: String? = null,
    val wallpaperPlugin: String? = null,
    val pluginSeconds: Int = 300,
    val showWeather: Boolean = false,
    val weatherSide: String = "RIGHT",
    val weatherPlace: String = "",
    val weatherCelsius: Boolean = false,
)

object MediaTypes {
    val image = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
    val video = setOf("mp4", "m4v", "mkv", "webm", "mov")
    val lottie = setOf("json", "lottie")

    fun kindOf(name: String): MediaKind? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in image -> MediaKind.IMAGE
            in video -> MediaKind.VIDEO
            in lottie -> MediaKind.LOTTIE
            else -> null
        }
    }
}

object ConfigStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private lateinit var configFile: File
    private lateinit var backupFile: File
    private lateinit var mediaDir: File
    private var ready = false

    private val state = MutableStateFlow(LauncherConfig())
    val config: StateFlow<LauncherConfig> = state

    @Synchronized
    fun init(context: Context) {
        if (ready) return
        val dir = context.applicationContext.filesDir
        configFile = File(dir, "config.json")
        backupFile = File(dir, "config.backup.json")
        mediaDir = File(dir, "media").apply { mkdirs() }
        state.value = read(configFile) ?: read(backupFile) ?: LauncherConfig()
        ready = true
    }

    private fun read(file: File): LauncherConfig? = try {
        if (file.exists()) json.decodeFromString(LauncherConfig.serializer(), file.readText()) else null
    } catch (e: Exception) {
        null
    }

    @Synchronized
    fun update(change: (LauncherConfig) -> LauncherConfig) {
        val next = change(state.value)
        if (next == state.value) return
        val text = json.encodeToString(LauncherConfig.serializer(), next)
        val temp = File(configFile.parentFile, "config.tmp.json")
        temp.writeText(text)
        if (configFile.exists()) configFile.copyTo(backupFile, overwrite = true)
        if (!temp.renameTo(configFile)) {
            configFile.writeText(text)
            temp.delete()
        }
        state.value = next
    }

    fun fileFor(ref: MediaRef): File = File(mediaDir, ref.file)

    fun encode(config: LauncherConfig): String = json.encodeToString(LauncherConfig.serializer(), config)

    fun applyRemote(text: String): Boolean = try {
        val incoming = json.decodeFromString(LauncherConfig.serializer(), text)
        update { current ->
            val cards = HashMap<String, CardConfig>()
            incoming.cards.forEach { (pkg, card) -> cards[pkg] = card.copy(media = current.cards[pkg]?.media) }
            current.cards.forEach { (pkg, card) ->
                if (pkg !in cards && card.media != null) cards[pkg] = CardConfig(media = card.media)
            }
            incoming.copy(
                wallpaper = current.wallpaper,
                linkCode = current.linkCode,
                links = current.links,
                cards = cards.filterValues { it != CardConfig() },
            )
        }
        true
    } catch (e: Exception) {
        false
    }

    fun importMedia(source: File): MediaRef? {
        val kind = MediaTypes.kindOf(source.name) ?: return null
        val ext = source.name.substringAfterLast('.', "").lowercase()
        val name = UUID.randomUUID().toString() + "." + ext
        val target = File(mediaDir, name)
        return try {
            source.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            MediaRef(name, kind)
        } catch (e: Exception) {
            target.delete()
            null
        }
    }

    fun importPng(bytes: ByteArray): MediaRef? {
        val name = UUID.randomUUID().toString() + ".png"
        return try {
            File(mediaDir, name).writeBytes(bytes)
            MediaRef(name, MediaKind.IMAGE)
        } catch (e: Exception) {
            null
        }
    }

    fun setWallpaper(ref: MediaRef?) {
        val old = state.value.wallpaper
        update { it.copy(wallpaper = ref, wallpaperPlugin = if (ref != null) null else it.wallpaperPlugin) }
        if (old != null && old != ref) {
            fileFor(old).delete()
            Posters.forget(fileFor(old))
        }
    }

    fun setCardMedia(pkg: String, ref: MediaRef?) {
        val old = state.value.cards[pkg]?.media
        updateCard(pkg) { it.copy(media = ref) }
        if (old != null && old != ref) fileFor(old).delete()
    }

    fun updateCard(pkg: String, change: (CardConfig) -> CardConfig) {
        update {
            val cards = it.cards.toMutableMap()
            val next = change(cards[pkg] ?: CardConfig())
            if (next == CardConfig()) cards.remove(pkg) else cards[pkg] = next
            it.copy(cards = cards)
        }
    }

    fun updateRow(id: String, change: (RowConfig) -> RowConfig) {
        update { config -> config.copy(rows = config.rows.map { if (it.id == id) change(it) else it }) }
    }

    fun addRow(): String {
        val id = UUID.randomUUID().toString().take(8)
        update { it.copy(rows = it.rows + RowConfig(id = id, title = "Row ${it.rows.size + 1}")) }
        return id
    }

    fun moveRow(id: String, delta: Int) {
        update { config ->
            val rows = config.rows.toMutableList()
            val from = rows.indexOfFirst { it.id == id }
            val to = from + delta
            if (from < 0 || to !in rows.indices) return@update config
            val row = rows.removeAt(from)
            rows.add(to, row)
            config.copy(rows = rows)
        }
    }

    fun rememberLink(link: String) {
        update { it.copy(links = (listOf(link) + it.links).distinct().take(8)) }
    }
}
