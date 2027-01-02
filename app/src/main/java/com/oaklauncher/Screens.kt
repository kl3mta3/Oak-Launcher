package com.oaklauncher

import android.Manifest
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import android.net.Uri
import android.os.SystemClock
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import android.content.pm.PackageManager
import android.os.Environment
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface PickTarget {
    data object Wallpaper : PickTarget
    data class Card(val pkg: String, val label: String) : PickTarget
}

sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data object DevicePages : Screen
    data object Hidden : Screen
    data object Rows : Screen
    data class RowEdit(val id: String) : Screen
    data class RowApps(val id: String) : Screen
    data class LayoutEditor(val rowId: String?) : Screen
    data object PhoneLink : Screen
    data object Addons : Screen
    data class IconPick(val pkg: String, val label: String) : Screen
    data class Pick(val target: PickTarget) : Screen
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

private val cardSpacing = 18.dp
private val cardSizes = ((90..320 step 10) + 158).sorted()
private val optionalSizes: List<Int?> = listOf<Int?>(null) + cardSizes
private val cornerSizes = listOf(0, 6, 10, 16, 24, 40)
private val tintStrengths = listOf(0.15f, 0.3f, 0.45f, 0.6f)
private val dimSteps = listOf(0f, 0.2f, 0.35f, 0.5f, 0.65f)

@Composable
fun OakRoot(nav: Nav, apps: List<AppEntry>?, active: Boolean) {
    val config by ConfigStore.config.collectAsState()
    BackHandler { nav.pop() }
    val focusStyle = remember(config.focusColor, config.focusGlow) {
        FocusStyle(Color(config.focusColor), config.focusGlow)
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val reveal = animateFloatAsState(if (apps != null) 1f else 0f, tween(450), label = "reveal")
        val loading by remember { derivedStateOf { reveal.value < 1f } }
        Wallpaper(config, active && !loading)
        if (loading) {
            Image(
                painter = painterResource(R.drawable.oak_splash),
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).size(112.dp).graphicsLayer { alpha = 1f - reveal.value },
            )
        }
        if (apps == null) return@Box
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = reveal.value }) {
        CompositionLocalProvider(LocalFocusStyle provides focusStyle) {
        val remoteEditing by RemoteEdit.active.collectAsState()
        if (remoteEditing) {
            RemoteEditScreen(apps, config, nav)
            return@CompositionLocalProvider
        }
        val shown = nav.current
        val fullScreen = shown is Screen.IconPick || (shown is Screen.Pick && !pickBrowsing.value)
        if (shown != Screen.Home && shown !is Screen.LayoutEditor && !fullScreen) {
            CompositionLocalProvider(LocalCardsEnabled provides false) {
                HomeScreen(apps, config, false, nav, preview = true)
            }
        }
        when (val screen = nav.current) {
            Screen.Home -> HomeScreen(apps, config, active, nav)
            Screen.Settings -> SettingsScreen(config, nav)
            Screen.DevicePages -> DevicePagesScreen()
            Screen.Hidden -> HiddenScreen(apps, config)
            Screen.Rows -> RowsScreen(config, nav)
            is Screen.RowEdit -> RowEditScreen(screen.id, config, nav)
            is Screen.RowApps -> RowAppsScreen(screen.id, apps, config)
            is Screen.LayoutEditor -> LayoutEditorScreen(screen.rowId, apps, config, nav)
            Screen.PhoneLink -> PhoneLinkScreen(config)
            Screen.Addons -> AddonsScreen()
            is Screen.IconPick -> IconPickScreen(screen.pkg, screen.label, nav)
            is Screen.Pick -> PickScreen(screen.target, config, nav)
        }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private val NoScrollSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

val pickBrowsing = mutableStateOf(false)

private val pluginIntervals = listOf(30, 60, 300, 900, 3600)

private fun pluginIntervalName(seconds: Int): String = when {
    seconds < 60 -> "$seconds seconds"
    seconds == 60 -> "1 minute"
    seconds < 3600 -> "${seconds / 60} minutes"
    else -> "1 hour"
}

private val glowSizes = listOf(6, 9, 12, 16, 20, 26)
private val colourChoices: List<Int> = TintPresets.mapNotNull { it.second }
private val glowChoices: List<Int?> = listOf<Int?>(null) + colourChoices
private val rowGlowChoices: List<Pair<Int, Int?>> =
    listOf<Pair<Int, Int?>>(0 to null, 1 to null) + colourChoices.map { 2 to it }

private fun rowGlowName(row: RowConfig): String = when (row.glowMode) {
    0 -> "Same as all"
    1 -> "Off"
    else -> tintName(row.glowColor)
}

@Composable
fun PluginWallpaperView(plugin: WallpaperPlugin, seconds: Int, active: Boolean): Boolean {
    val context = LocalContext.current
    val items by produceState<List<PluginWallpaper>>(emptyList(), plugin.id) {
        while (true) {
            val fetched = withContext(Dispatchers.IO) { WallpaperPlugins.fetch(context, plugin) }
            if (!fetched.isNullOrEmpty()) value = fetched.shuffled()
            delay(if (fetched.isNullOrEmpty()) 60_000L else 30 * 60_000L)
        }
    }
    var index by remember(plugin.id) { mutableStateOf(0) }
    LaunchedEffect(items, seconds, active) {
        while (active && items.size > 1) {
            delay(seconds.coerceAtLeast(10) * 1000L)
            index++
        }
    }
    val current = items.getOrNull(if (items.isEmpty()) 0 else index % items.size) ?: return false
    key(current.uri) {
        when (current.type) {
            WallpaperPlugins.TYPE_VIDEO -> {
                if (active) VideoView(Uri.parse(current.uri), Modifier.fillMaxSize())
            }
            WallpaperPlugins.TYPE_COLOR -> {
                val colour = try {
                    Color(android.graphics.Color.parseColor(current.uri))
                } catch (e: Exception) {
                    Color.Black
                }
                Box(Modifier.fillMaxSize().background(colour))
            }
            WallpaperPlugins.TYPE_LOTTIE -> {
                val spec = if (current.uri.startsWith("http")) {
                    LottieCompositionSpec.Url(current.uri)
                } else {
                    LottieCompositionSpec.ContentProvider(Uri.parse(current.uri))
                }
                val composition by rememberLottieComposition(spec)
                LottieAnimation(
                    composition = composition,
                    modifier = Modifier.fillMaxSize(),
                    isPlaying = active,
                    iterations = LottieConstants.IterateForever,
                    contentScale = ContentScale.Crop,
                )
            }
            else -> AsyncImage(
                model = current.uri,
                contentDescription = current.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    return true
}

@Composable
fun Wallpaper(config: LauncherConfig, active: Boolean) {
    val context = LocalContext.current
    val plugin = remember(config.wallpaperPlugin) { WallpaperPlugins.find(context, config.wallpaperPlugin) }
    if (plugin != null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        PluginWallpaperView(plugin, config.pluginSeconds, active)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = config.wallpaperDim.coerceIn(0f, 0.9f))))
        return
    }
    val ref = config.wallpaper
    if (ref != null && ConfigStore.fileFor(ref).exists()) {
        key(ref.file) {
            if (ref.kind == MediaKind.VIDEO) {
                VideoWallpaper(ref, active)
            } else {
                MediaView(ref, Modifier.fillMaxSize(), animate = active)
            }
        }
    } else {
        Image(
            painter = painterResource(R.drawable.default_wallpaper),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(Color(0xFF07140F)),
        )
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = config.wallpaperDim.coerceIn(0f, 0.9f))))
}

@Composable
fun Clock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }
    val text = remember(now / 60_000) { DateFormat.getTimeFormat(context).format(Date(now)) }
    Text(text, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Light)
}

@Composable
fun GearMenu(config: LauncherConfig, nav: Nav, onClose: () -> Unit) {
    val context = LocalContext.current
    val items = buildList {
        if (config.showBluetooth) {
            add(Item.Action("Bluetooth and controllers") {
                onClose()
                DeviceSettings.open(context, DeviceLink.BLUETOOTH)
            })
        }
        if (config.showNetwork) {
            add(Item.Action("Network") {
                onClose()
                DeviceSettings.open(context, DeviceLink.NETWORK)
            })
        }
        if (config.showDeviceSettings) {
            add(Item.Action("Device settings") {
                onClose()
                DeviceSettings.open(context, DeviceLink.ALL)
            })
        }
        add(Item.Action("Adjust layout on screen") {
            onClose()
            nav.push(Screen.LayoutEditor(null))
        })
        add(Item.Action("Oak settings") {
            onClose()
            nav.push(Screen.Settings)
        })
        add(Item.Action("Pair a phone") {
            onClose()
            nav.push(Screen.PhoneLink)
        })
    }
    SidePanel("Settings", items, focusKey = Unit, onClose = onClose)
}

class MenuTarget(val app: AppEntry, val rowId: String?)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    apps: List<AppEntry>,
    config: LauncherConfig,
    active: Boolean,
    nav: Nav,
    preview: Boolean = false,
    highlightRow: String? = null,
    highlightApp: String? = null,
    frameHeight: Dp? = null,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val allVisible = remember(apps, config.order, config.hidden) { orderedApps(apps, config) }
    val first = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<MenuTarget?>(null) }
    var gearOpen by remember { mutableStateOf(false) }
    val cardsActive = active && menuFor == null

    val rowApps = config.rows.map { row -> row.apps.distinct().mapNotNull { byPkg[it] } }
    val firstRow = rowApps.indexOfFirst { it.isNotEmpty() }
    val showAll = config.showAllApps
    val nothingToFocus = firstRow < 0 && (!showAll || allVisible.isEmpty())
    val gearFocus = if (nothingToFocus) Modifier.focusRequester(first) else Modifier

    fun open(app: AppEntry) {
        try {
            context.startActivity(app.launchIntent)
        } catch (e: Exception) {
            Toast.makeText(context, "Could not open ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val perRow = max(1, ((maxWidth - 96.dp + cardSpacing) / (config.cardWidth.dp + cardSpacing)).toInt())
        val chunks = allVisible.chunked(perRow)
        val defaultSpec = LocalBringIntoViewSpec.current
        var barHeight by remember { mutableStateOf(0) }
        val topBar: @Composable () -> Unit = {
            val weatherAt = if (config.showWeather) config.weatherSide else ""
            Box(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 10.dp)) {
                Column(
                    Modifier.align(Alignment.TopStart),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (config.clockRight) GearButton({ gearOpen = true }, gearFocus) else if (config.showClock) Clock()
                    if (weatherAt == "LEFT") WeatherBadge(config)
                }
                if (weatherAt == "CENTER") WeatherBadge(config, Modifier.align(Alignment.TopCenter))
                Column(
                    Modifier.align(Alignment.TopEnd),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (config.clockRight) { if (config.showClock) Clock() } else GearButton({ gearOpen = true }, gearFocus)
                    if (weatherAt == "RIGHT") WeatherBadge(config)
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
        if (config.topBarFixed) {
            Box(Modifier.onSizeChanged { barHeight = it.height }) { topBar() }
        }
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides if (config.homeScroll || preview) defaultSpec else NoScrollSpec,
        ) {
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = listState,
            userScrollEnabled = config.homeScroll,
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "frame") {
                Box(
                    Modifier.fillMaxWidth().height(1.dp).zIndex(1f).drawBehind {
                        if (frameHeight != null) {
                            val top = if (config.topBarFixed) -barHeight.toFloat() else 0f
                            val bottom = top + frameHeight.toPx()
                            drawRect(Color(0xA6000000), Offset(0f, bottom), Size(size.width, 6000f))
                            drawRect(
                                Color(0xFFFF5A4F),
                                Offset(2f, top + 2f),
                                Size(size.width - 4f, bottom - top - 4f),
                                style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))),
                            )
                        }
                    },
                )
            }
            if (!config.topBarFixed) {
                item(key = "top") { topBar() }
            }
            item(key = "top-space") { Spacer(Modifier.height(config.rowsTop.dp)) }
            itemsIndexed(config.rows, key = { _, row -> "row-" + row.id }) { rowIndex, row ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec) {
                    CustomRow(
                        highlight = preview && row.id == highlightRow,
                        highlightApp = if (preview && row.id == highlightRow) highlightApp else null,
                        row = row,
                        apps = rowApps[rowIndex],
                        config = config,
                        active = cardsActive,
                        firstFocus = if (rowIndex == firstRow) first else null,
                        onOpen = { open(it) },
                        onMenu = { menuFor = MenuTarget(it, row.id) },
                    )
                }
            }
            if (config.rows.isEmpty() && !showAll) {
                item(key = "nothing") {
                    Text(
                        "Your home screen is empty. Add a row from your phone, or press the gear, then Oak settings, Rows.",
                        color = Color(0xB3FFFFFF),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 12.dp),
                    )
                }
            }
            if (showAll) {
                if (config.rows.isNotEmpty() && config.showRowTitles) {
                    item(key = "all-title") { RowTitle("All apps", 48, RowAlign.LEFT) }
                }
                itemsIndexed(chunks, key = { index, _ -> "all-$index" }) { chunkIndex, chunk ->
                    Row(
                        Modifier.padding(horizontal = 48.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(cardSpacing),
                    ) {
                        chunk.forEachIndexed { index, app ->
                            key(app.pkg) {
                                AppCard(
                                    app = app,
                                    config = config,
                                    active = cardsActive,
                                    focusRequester = if (firstRow < 0 && chunkIndex == 0 && index == 0) first else null,
                                    modifier = Modifier.width(config.cardWidth.dp).then(
                                        if (preview && highlightRow == ALL_APPS && highlightApp == app.pkg) {
                                            Modifier.border(2.dp, Color.White, RoundedCornerShape(config.cardCorner.dp))
                                        } else {
                                            Modifier
                                        },
                                    ),
                                    glow = config.glowColor,
                                    onOpen = { open(app) },
                                    onMenu = { menuFor = MenuTarget(app, null) },
                                )
                            }
                        }
                    }
                }
            }
        }
        }
        }
    }

    LaunchedEffect(apps.isNotEmpty(), preview, nothingToFocus) {
        if (apps.isNotEmpty() && !preview) {
            delay(150)
            runCatching { first.requestFocus() }
        }
    }

    LaunchedEffect(highlightRow, preview, config.homeScroll, config.topBarFixed) {
        val index = if (highlightRow == ALL_APPS && showAll) config.rows.size else config.rows.indexOfFirst { it.id == highlightRow }
        if (preview) {
            val base = if (config.topBarFixed) 2 else 3
            runCatching {
                if (!config.homeScroll || index <= 0) listState.animateScrollToItem(0)
                else listState.animateScrollToItem(base + index)
            }
        }
    }

    menuFor?.let { target ->
        AppMenu(target, config, allVisible, nav) { menuFor = null }
    }
    if (gearOpen && !preview) {
        GearMenu(config, nav) { gearOpen = false }
    }
}

private const val ALL_APPS = "all"

@Composable
fun RowTitle(text: String, startMargin: Int, align: RowAlign) {
    Text(
        text,
        color = Color(0xE6FFFFFF),
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = when (align) {
            RowAlign.LEFT -> TextAlign.Start
            RowAlign.CENTER -> TextAlign.Center
            RowAlign.RIGHT -> TextAlign.End
        },
        modifier = Modifier.fillMaxWidth().padding(start = startMargin.dp, end = 48.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
fun CustomRow(
    highlight: Boolean,
    highlightApp: String?,
    row: RowConfig,
    apps: List<AppEntry>,
    config: LauncherConfig,
    active: Boolean,
    firstFocus: FocusRequester?,
    onOpen: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = (config.rowGap + row.topGap).dp)
            .then(if (highlight) Modifier.border(2.dp, Accent, RoundedCornerShape(8.dp)) else Modifier),
    ) {
        if (row.title.isNotBlank() && row.showTitle && config.showRowTitles) {
            RowTitle(row.title, row.startMargin, row.align)
        }
        if (apps.isEmpty()) {
            Text(
                "Empty row. Add apps from your phone, or in Oak settings, Rows.",
                color = Color(0x99FFFFFF),
                fontSize = 12.sp,
                modifier = Modifier.padding(start = row.startMargin.dp, top = 6.dp, bottom = 10.dp),
            )
        } else {
            val alignment = when (row.align) {
                RowAlign.LEFT -> Alignment.Start
                RowAlign.CENTER -> Alignment.CenterHorizontally
                RowAlign.RIGHT -> Alignment.End
            }
            val glow = when (row.glowMode) {
                0 -> config.glowColor
                1 -> null
                else -> row.glowColor
            }
            val room = if (glow != null || config.focusGlow) max(8, config.glowSize + 4) else 8
            LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = max(row.startMargin, if (glow != null) config.glowSize + 4 else 0).dp,
                    end = 48.dp,
                    top = room.dp,
                    bottom = (room - 4).dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(cardSpacing, alignment),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(apps, key = { _, app -> app.pkg }) { index, app ->
                    val width = config.cards[app.pkg]?.width ?: row.cardWidth ?: config.cardWidth
                    AppCard(
                        app = app,
                        config = config,
                        active = active,
                        focusRequester = if (index == 0) firstFocus else null,
                        modifier = Modifier.width(width.dp).then(
                            if (app.pkg == highlightApp) {
                                Modifier.border(2.dp, Color.White, RoundedCornerShape(config.cardCorner.dp))
                            } else {
                                Modifier
                            },
                        ),
                        glow = glow,
                        onOpen = { onOpen(app) },
                        onMenu = { onMenu(app) },
                    )
                }
            }
        }
    }
}

@Composable
fun AppCard(
    app: AppEntry,
    config: LauncherConfig,
    active: Boolean,
    focusRequester: FocusRequester?,
    modifier: Modifier,
    glow: Int?,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val card = config.cards[app.pkg]
    val media = card?.media?.takeIf { ConfigStore.fileFor(it).exists() }
    val tint = card?.tint ?: config.tint
    Column(modifier.zIndex(if (focused) 1f else 0f)) {
        FocusCard(
            onClick = onOpen,
            onMenu = onMenu,
            onFocus = { focused = it },
            shape = RoundedCornerShape(config.cardCorner.dp),
            glowCorner = config.cardCorner.dp,
            idleGlow = glow?.let { Color(it) },
            idleGlowSize = config.glowSize.dp,
            modifier = (if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) { isFocused ->
            when {
                media != null -> key(media.file) {
                    MediaView(media, Modifier.fillMaxSize(), animate = isFocused && active)
                }
                app.packArt != null && app.packArt.isWide() -> AsyncImage(
                    model = app.packArt,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(Color(0xFF2B2620)),
                )
                app.packArt != null -> Box(
                    Modifier.fillMaxSize().background(Color(0xFF2B2620)),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = app.packArt,
                        contentDescription = app.label,
                        modifier = Modifier.fillMaxHeight(0.8f).aspectRatio(1f),
                    )
                }
                app.banner != null -> AsyncImage(
                    model = app.banner,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(Color(0xFF2B2620)),
                )
                else -> Box(
                    Modifier.fillMaxSize().background(Color(0xFF2B2620)),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = app.icon,
                        contentDescription = app.label,
                        modifier = Modifier.fillMaxHeight(0.6f).aspectRatio(1f),
                    )
                }
            }
            if (tint != null) {
                Box(Modifier.fillMaxSize().background(Color(tint).copy(alpha = config.tintStrength.coerceIn(0f, 0.9f))))
            }
        }
        if (config.showAppNames) {
            Text(
                app.label,
                color = if (focused) Color.White else Color(0xB3FFFFFF),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp),
            )
        } else {
            Spacer(Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun AppMenu(target: MenuTarget, config: LauncherConfig, allVisible: List<AppEntry>, nav: Nav, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = target.app
    val first = remember { FocusRequester() }
    var choosingRow by remember { mutableStateOf(false) }
    val card = config.cards[app.pkg]
    val row = config.rows.firstOrNull { it.id == target.rowId }

    fun moveInRow(delta: Int) {
        val current = row ?: return
        ConfigStore.updateRow(current.id) {
            val list = it.apps.distinct().toMutableList()
            val from = list.indexOf(app.pkg)
            val to = from + delta
            if (from >= 0 && to in list.indices) {
                list[from] = list[to]
                list[to] = app.pkg
            }
            it.copy(apps = list)
        }
    }

    val actions = if (choosingRow) {
        buildList {
            config.rows.forEach { option ->
                val inRow = app.pkg in option.apps
                add(Item.Action(
                    option.title.ifBlank { "Untitled row" },
                    if (inRow) "Already in this row" else null,
                    checked = inRow,
                ) {
                    if (!inRow) ConfigStore.updateRow(option.id) { it.copy(apps = it.apps + app.pkg) }
                    onClose()
                })
            }
            add(Item.Action("New row", "Creates a row with this app in it") {
                val id = ConfigStore.addRow()
                ConfigStore.updateRow(id) { it.copy(apps = listOf(app.pkg)) }
                onClose()
            })
        }
    } else {
        buildList {
            add(Item.Action("Choose an icon", "From your icon libraries") {
                onClose()
                nav.push(Screen.IconPick(app.pkg, app.label))
            })
            add(Item.Action("Change card art", "Picture, GIF, video or Lottie") {
                onClose()
                nav.push(Screen.Pick(PickTarget.Card(app.pkg, app.label)))
            })
            if (card?.media != null) {
                add(Item.Action("Reset card art") {
                    ConfigStore.setCardMedia(app.pkg, null)
                    onClose()
                })
            }
            add(Item.Action("Card tint", if (card?.tint == null) "Follows the home setting" else tintName(card.tint)) {
                ConfigStore.updateCard(app.pkg) { it.copy(tint = nextTint(it.tint)) }
            })
            add(Item.Action("Card size", card?.width?.let { "$it wide" } ?: "Follows its row") {
                ConfigStore.updateCard(app.pkg) { it.copy(width = optionalSizes.after(it.width)) }
            })
            add(Item.Action("Add to a row") { choosingRow = true })
            if (row != null) {
                add(Item.Action("Remove from this row") {
                    ConfigStore.updateRow(row.id) { it.copy(apps = it.apps - app.pkg) }
                    onClose()
                })
                add(Item.Action("Move earlier") { moveInRow(-1) })
                add(Item.Action("Move later") { moveInRow(1) })
            } else {
                add(Item.Action("Move earlier") { moveApp(allVisible, app.pkg, -1) })
                add(Item.Action("Move later") { moveApp(allVisible, app.pkg, 1) })
            }
            add(Item.Action("Hide from home") {
                ConfigStore.update { it.copy(hidden = it.hidden + app.pkg) }
                onClose()
            })
            add(Item.Action("App info") {
                onClose()
                DeviceSettings.appInfo(context, app.pkg)
            })
            add(Item.Action("Uninstall") {
                onClose()
                DeviceSettings.uninstall(context, app.pkg)
            })
        }
    }

    SidePanel(
        title = if (choosingRow) "Add ${app.label} to" else app.label,
        items = actions,
        focusKey = choosingRow,
        onClose = { if (choosingRow) choosingRow = false else onClose() },
    )
}

@Composable
fun SettingsScreen(config: LauncherConfig, nav: Nav) {
    val context = LocalContext.current
    val serviceOn = remember(config) { HomeGate.serviceEnabled(context) }
    val airplayInstalled = remember { AirPlay.installed(context) }
    val airplayOpens = remember { AirPlay.opensByItself(context) }
    val packs = remember { IconPacks.installed(context) }
    val plugins = remember { WallpaperPlugins.installed(context) }
    val activePlugin = plugins.firstOrNull { it.id == config.wallpaperPlugin }
    val items = buildList {
        add(Item.Header("Wallpaper"))
        add(
            Item.Action(
                "Wallpaper source",
                when {
                    plugins.isEmpty() -> "My own wallpaper. No wallpaper plugins are installed."
                    activePlugin == null -> "My own wallpaper. ${plugins.size} plugins installed. Select to use one."
                    else -> "Plugin: ${activePlugin.label}"
                },
            ) {
                val choices: List<String?> = listOf<String?>(null) + plugins.map { it.id }
                ConfigStore.update { it.copy(wallpaperPlugin = choices.after(it.wallpaperPlugin)) }
            },
        )
        if (activePlugin != null) {
            add(
                Item.Action("Plugin settings", "Opens ${activePlugin.label}'s own settings") {
                    val intent = WallpaperPlugins.settingsIntent(activePlugin)
                    if (intent == null || !DeviceSettings.startFirst(context, listOf(intent))) {
                        Toast.makeText(context, "This plugin has no settings screen", Toast.LENGTH_SHORT).show()
                    }
                },
            )
            add(
                Item.Action("Change picture every", pluginIntervalName(config.pluginSeconds)) {
                    ConfigStore.update { it.copy(pluginSeconds = pluginIntervals.after(it.pluginSeconds)) }
                },
            )
        }
        add(
            Item.Action(
                "Choose wallpaper",
                when (config.wallpaper?.kind) {
                    MediaKind.IMAGE -> "Current: picture"
                    MediaKind.VIDEO -> "Current: video"
                    MediaKind.LOTTIE -> "Current: Lottie animation"
                    null -> "Using the built-in background"
                },
            ) { nav.push(Screen.Pick(PickTarget.Wallpaper)) },
        )
        if (config.wallpaper != null) {
            add(Item.Action("Remove wallpaper") { ConfigStore.setWallpaper(null) })
        }
        add(
            Item.Action("Wallpaper dimming", "${(config.wallpaperDim * 100).roundToInt()}%") {
                val index = dimSteps.indexOfFirst { it > config.wallpaperDim + 0.01f }
                val next = if (index < 0) dimSteps.first() else dimSteps[index]
                ConfigStore.update { it.copy(wallpaperDim = next) }
            },
        )
        add(Item.Header("Top bar"))
        add(
            Item.Action("Clock side", if (config.clockRight) "Right, buttons on the left" else "Left, buttons on the right") {
                ConfigStore.update { it.copy(clockRight = !it.clockRight) }
            },
        )
        add(
            Item.Action("Show the clock", if (config.showClock) "On" else "Off") {
                ConfigStore.update { it.copy(showClock = !it.showClock) }
            },
        )
        add(
            Item.Action("Show the weather", if (config.showWeather) "On" else "Off") {
                ConfigStore.update { it.copy(showWeather = !it.showWeather) }
            },
        )
        if (config.showWeather) {
            val sides = listOf("LEFT", "CENTER", "RIGHT")
            add(
                Item.Action("Weather position", config.weatherSide.lowercase().replaceFirstChar { it.uppercase() }) {
                    ConfigStore.update { it.copy(weatherSide = sides[(sides.indexOf(it.weatherSide) + 1) % sides.size]) }
                },
            )
            add(
                Item.Action(
                    "Weather location",
                    if (config.weatherPlace.isBlank()) "Automatic, from this TV's internet connection" else config.weatherPlace,
                ) {
                    promptText(context, "City name. Leave empty for automatic", config.weatherPlace, "Chicago") { place ->
                        ConfigStore.update { it.copy(weatherPlace = place) }
                    }
                },
            )
            add(
                Item.Action("Temperature", if (config.weatherCelsius) "Celsius" else "Fahrenheit") {
                    ConfigStore.update { it.copy(weatherCelsius = !it.weatherCelsius) }
                },
            )
        }
        add(
            Item.Action("Show the Bluetooth button", if (config.showBluetooth) "On" else "Off") {
                ConfigStore.update { it.copy(showBluetooth = !it.showBluetooth) }
            },
        )
        add(
            Item.Action("Show the Network button", if (config.showNetwork) "On" else "Off") {
                ConfigStore.update { it.copy(showNetwork = !it.showNetwork) }
            },
        )
        add(
            Item.Action("Show the Device settings button", if (config.showDeviceSettings) "On" else "Off") {
                ConfigStore.update { it.copy(showDeviceSettings = !it.showDeviceSettings) }
            },
        )
        add(Item.Header("Icons"))
        add(
            Item.Action(
                "Icon pack",
                when {
                    packs.isEmpty() -> "No icon pack apps are installed on this device"
                    config.iconPack == null -> "Off. ${packs.size} installed. Select to use one."
                    else -> packs.firstOrNull { it.id == config.iconPack }?.label ?: "The chosen pack was removed"
                },
            ) {
                val choices: List<String?> = listOf<String?>(null) + packs.map { it.id }
                ConfigStore.update { it.copy(iconPack = choices.after(it.iconPack)) }
            },
        )
        add(
            Item.Action("Add-ons", "Get icon libraries and wallpaper plugins") { nav.push(Screen.Addons) },
        )
        add(Item.Header("Home layout"))
        add(
            Item.Action("Adjust layout on screen", "Sliders on the right while you watch the home screen change") {
                nav.push(Screen.LayoutEditor(null))
            },
        )
        add(Item.Action("Rows", "${config.rows.size} custom rows") { nav.push(Screen.Rows) })
        add(
            Item.Action("Show the All apps section", if (config.showAllApps) "On" else "Off") {
                ConfigStore.update { it.copy(showAllApps = !it.showAllApps) }
            },
        )
        add(
            Item.Action("Show row titles", if (config.showRowTitles) "On" else "Off") {
                ConfigStore.update { it.copy(showRowTitles = !it.showRowTitles) }
            },
        )
        add(
            Item.Action("Show app names under cards", if (config.showAppNames) "On" else "Off") {
                ConfigStore.update { it.copy(showAppNames = !it.showAppNames) }
            },
        )
        add(
            Item.Action("Top bar", if (config.topBarFixed) "Stays in place" else "Scrolls with the rows") {
                ConfigStore.update { it.copy(topBarFixed = !it.topBarFixed) }
            },
        )
        add(
            Item.Action(
                "Home screen scrolling",
                if (config.homeScroll) "On" else "Off. Only what fits on one screen is shown.",
            ) { ConfigStore.update { it.copy(homeScroll = !it.homeScroll) } },
        )
        add(
            Item.Action("App glow", if (config.glowColor == null) "Off" else tintName(config.glowColor)) {
                ConfigStore.update { it.copy(glowColor = glowChoices.after(it.glowColor)) }
            },
        )
        add(
            Item.Action("Glow size", "${config.glowSize}") {
                ConfigStore.update { it.copy(glowSize = glowSizes.after(it.glowSize)) }
            },
        )
        add(
            Item.Action("Selection colour", tintName(config.focusColor)) {
                ConfigStore.update { it.copy(focusColor = colourChoices.after(it.focusColor)) }
            },
        )
        add(
            Item.Action("Selection glow", if (config.focusGlow) "On" else "Off") {
                ConfigStore.update { it.copy(focusGlow = !it.focusGlow) }
            },
        )
        add(
            Item.Action("Card size", "${config.cardWidth} wide") {
                ConfigStore.update { it.copy(cardWidth = cardSizes.after(it.cardWidth)) }
            },
        )
        add(
            Item.Action("Corner rounding", if (config.cardCorner == 0) "Square" else "${config.cardCorner}") {
                ConfigStore.update { it.copy(cardCorner = cornerSizes.after(it.cardCorner)) }
            },
        )
        add(
            Item.Action("Card tint colour", tintName(config.tint)) {
                ConfigStore.update { it.copy(tint = nextTint(it.tint)) }
            },
        )
        add(
            Item.Action("Tint strength", "${(config.tintStrength * 100).roundToInt()}%") {
                ConfigStore.update { it.copy(tintStrength = tintStrengths.after(it.tintStrength)) }
            },
        )
        add(Item.Header("Device settings"))
        DeviceLink.entries.forEach { link ->
            add(Item.Action(link.title) { DeviceSettings.open(context, link) })
        }
        add(
            Item.Action("All settings pages", "Every settings page this device lets apps open") {
                nav.push(Screen.DevicePages)
            },
        )
        add(Item.Header("Home button and startup"))
        add(
            Item.Action("Open Oak when Home is pressed", if (config.takeHome) "On" else "Off") {
                ConfigStore.update { it.copy(takeHome = !it.takeHome) }
            },
        )
        add(
            Item.Action("Open Oak when the TV starts", if (config.openOnBoot) "On" else "Off") {
                ConfigStore.update { it.copy(openOnBoot = !it.openOnBoot) }
            },
        )
        add(
            Item.Action("Open Oak when the TV wakes up", if (config.openOnWake) "On" else "Off") {
                ConfigStore.update { it.copy(openOnWake = !it.openOnWake) }
            },
        )
        add(
            Item.Action(
                "Home button service",
                when {
                    serviceOn && HomeGate.canRepair(context) -> "Running, and Oak can switch it back on by itself"
                    serviceOn -> "Running. Finish TV setup in the phone app so Oak can switch it back on by itself."
                    HomeGate.canRepair(context) -> "Off. Select to switch it on."
                    else -> "Not switched on yet. Use TV setup in the Oak Launcher Companion phone app."
                },
            ) {
                if (!HomeGate.ensureService(context)) {
                    Toast.makeText(context, "Use TV setup in the Oak Launcher Companion phone app", Toast.LENGTH_LONG).show()
                }
            },
        )
        if (airplayInstalled) {
            add(
                Item.Action(
                    "Open AirPlay when a phone connects",
                    (if (airplayOpens) "On. " else "Off. ") + "Change it under TV setup in the phone app.",
                ) {
                    Toast.makeText(context, "Use TV setup in the Oak Launcher Companion phone app", Toast.LENGTH_LONG).show()
                },
            )
        }
        add(
            Item.Action("Open the Amazon home screen") {
                if (!HomeGate.openAmazonHome(context)) {
                    Toast.makeText(context, "Amazon home screen not found", Toast.LENGTH_SHORT).show()
                }
            },
        )
        add(Item.Header("Phone link"))
        add(
            Item.Action("Pair a phone", "Shows a QR code to scan. Works on your home network only.") {
                nav.push(Screen.PhoneLink)
            },
        )
        add(Item.Header("Apps"))
        add(Item.Action("Hidden apps", "${config.hidden.size} hidden") { nav.push(Screen.Hidden) })
    }
    MenuList("Oak settings", items)
}

private fun <T> List<T>.stepFrom(current: T, delta: Int): T =
    this[(indexOf(current).coerceAtLeast(0) + delta).coerceIn(0, lastIndex)]

private fun <T> List<T>.positionOf(current: T): Float =
    if (size < 2) 0f else indexOf(current).coerceAtLeast(0).toFloat() / (size - 1)

@Composable
fun LayoutEditorScreen(startRow: String?, apps: List<AppEntry>, config: LauncherConfig, nav: Nav) {
    var rowId by remember { mutableStateOf(startRow ?: config.rows.firstOrNull()?.id) }
    val row = config.rows.firstOrNull { it.id == rowId }
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val rowPkgs = row?.apps.orEmpty().distinct().filter { byPkg.containsKey(it) }
    var appPkg by remember(rowId) { mutableStateOf<String?>(null) }
    val chosenPkg = appPkg?.takeIf { it in rowPkgs }
    val first = remember { FocusRequester() }
    val panelWidth = 330.dp
    val tints = TintPresets.map { it.second }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = (maxWidth - panelWidth) / maxWidth
        val screenHeight = maxHeight
        Box(
            Modifier.requiredSize(maxWidth, maxHeight / scale).graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
        ) {
            CompositionLocalProvider(LocalCardsEnabled provides false) {
                HomeScreen(
                    apps,
                    config,
                    false,
                    nav,
                    preview = true,
                    highlightRow = rowId,
                    highlightApp = chosenPkg,
                    frameHeight = screenHeight,
                )
            }
        }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(panelWidth)
                .fillMaxHeight()
                .background(Color(0xEB141210))
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Adjust layout", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Left and right change a value. The red dashed frame is the edge of the TV screen. Back when done.",
                color = Color(0xFFBBBBBB),
                fontSize = 11.sp,
            )

            if (row != null) {
                val ids = config.rows.map { it.id }
                AdjustRow(
                    "Row",
                    "${row.title.ifBlank { "Untitled" }}  (${ids.indexOf(row.id) + 1} of ${ids.size})",
                    Modifier.focusRequester(first),
                ) { d -> rowId = ids.stepFrom(row.id, d) }
            }
            ActionRow(
                Item.Action("Add a new row") { rowId = ConfigStore.addRow() },
                if (row == null) Modifier.focusRequester(first) else Modifier,
            )

            if (row != null) {
                val ids = config.rows.map { it.id }
                Text("This row", color = Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                ActionRow(
                    Item.Action("Add or remove apps", "${rowPkgs.size} in this row") {
                        nav.stack[nav.stack.lastIndex] = Screen.LayoutEditor(row.id)
                        nav.push(Screen.RowApps(row.id))
                    },
                )
                AdjustRow("Up / down", "${row.topGap}", fraction = row.topGap / 300f) { d ->
                    ConfigStore.updateRow(row.id) { it.copy(topGap = (it.topGap + d * 8).coerceIn(0, 300)) }
                }
                AdjustRow("Left / right", "${row.startMargin}", fraction = row.startMargin / 600f) { d ->
                    ConfigStore.updateRow(row.id) { it.copy(startMargin = (it.startMargin + d * 12).coerceIn(0, 600)) }
                }
                AdjustRow("Alignment", row.align.name.lowercase().replaceFirstChar { it.uppercase() }) { d ->
                    ConfigStore.updateRow(row.id) { it.copy(align = RowAlign.entries.toList().stepFrom(it.align, d)) }
                }
                AdjustRow(
                    "Card size",
                    row.cardWidth?.toString() ?: "Same as all",
                    fraction = optionalSizes.positionOf(row.cardWidth),
                ) { d -> ConfigStore.updateRow(row.id) { it.copy(cardWidth = optionalSizes.stepFrom(it.cardWidth, d)) } }
                AdjustRow("Glow", rowGlowName(row)) { d ->
                    ConfigStore.updateRow(row.id) {
                        val current = it.glowMode to (if (it.glowMode == 2) it.glowColor else null)
                        val next = rowGlowChoices.stepFrom(current, d)
                        it.copy(glowMode = next.first, glowColor = next.second)
                    }
                }
                AdjustRow("Title", if (row.showTitle) "On" else "Off") {
                    ConfigStore.updateRow(row.id) { it.copy(showTitle = !it.showTitle) }
                }
                AdjustRow("Order on screen", "${ids.indexOf(row.id) + 1} of ${ids.size}") { d ->
                    ConfigStore.moveRow(row.id, d)
                }

                Text("One app in this row", color = Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (rowPkgs.isEmpty()) {
                    Text("This row has no apps yet.", color = Color(0xFFBBBBBB), fontSize = 12.sp)
                } else {
                    val choices: List<String?> = listOf<String?>(null) + rowPkgs
                    AdjustRow("App", chosenPkg?.let { byPkg[it]?.label } ?: "None chosen") { d ->
                        appPkg = choices.stepFrom(chosenPkg, d)
                    }
                    if (chosenPkg != null) {
                        val card = config.cards[chosenPkg]
                        AdjustRow(
                            "This app's size",
                            card?.width?.toString() ?: "Same as row",
                            fraction = optionalSizes.positionOf(card?.width),
                        ) { d ->
                            ConfigStore.updateCard(chosenPkg) { it.copy(width = optionalSizes.stepFrom(it.width, d)) }
                        }
                        AdjustRow("This app's tint", if (card?.tint == null) "Same as all" else tintName(card.tint)) { d ->
                            ConfigStore.updateCard(chosenPkg) { it.copy(tint = tints.stepFrom(it.tint, d)) }
                        }
                        AdjustRow("Place in row", "${rowPkgs.indexOf(chosenPkg) + 1} of ${rowPkgs.size}") { d ->
                            ConfigStore.updateRow(row.id) {
                                val list = it.apps.distinct().toMutableList()
                                val from = list.indexOf(chosenPkg)
                                val to = from + d
                                if (from >= 0 && to in list.indices) {
                                    list[from] = list[to]
                                    list[to] = chosenPkg
                                }
                                it.copy(apps = list)
                            }
                        }
                    }
                }
            }

            Text("Whole screen", color = Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            AdjustRow("All rows up / down", "${config.rowsTop}", fraction = config.rowsTop / 300f) { d ->
                ConfigStore.update { it.copy(rowsTop = (it.rowsTop + d * 8).coerceIn(0, 300)) }
            }
            AdjustRow("Space between rows", "${config.rowGap}", fraction = config.rowGap / 120f) { d ->
                ConfigStore.update { it.copy(rowGap = (it.rowGap + d * 4).coerceIn(0, 120)) }
            }
            AdjustRow("Card size", "${config.cardWidth}", fraction = cardSizes.positionOf(config.cardWidth)) { d ->
                ConfigStore.update { it.copy(cardWidth = cardSizes.stepFrom(it.cardWidth, d)) }
            }
            AdjustRow(
                "Corner rounding",
                "${config.cardCorner}",
                fraction = cornerSizes.positionOf(config.cardCorner),
            ) { d -> ConfigStore.update { it.copy(cardCorner = cornerSizes.stepFrom(it.cardCorner, d)) } }
            AdjustRow("App glow", if (config.glowColor == null) "Off" else tintName(config.glowColor)) { d ->
                ConfigStore.update { it.copy(glowColor = glowChoices.stepFrom(it.glowColor, d)) }
            }
            AdjustRow("Glow size", "${config.glowSize}", fraction = glowSizes.positionOf(config.glowSize)) { d ->
                ConfigStore.update { it.copy(glowSize = glowSizes.stepFrom(it.glowSize, d)) }
            }
            AdjustRow("Selection colour", tintName(config.focusColor)) { d ->
                ConfigStore.update { it.copy(focusColor = colourChoices.stepFrom(it.focusColor, d)) }
            }
            AdjustRow("Selection glow", if (config.focusGlow) "On" else "Off") {
                ConfigStore.update { it.copy(focusGlow = !it.focusGlow) }
            }
            AdjustRow("Tint colour", tintName(config.tint)) { d ->
                ConfigStore.update { it.copy(tint = tints.stepFrom(it.tint, d)) }
            }
            AdjustRow(
                "Tint strength",
                "${(config.tintStrength * 100).roundToInt()}%",
                fraction = tintStrengths.positionOf(config.tintStrength),
            ) { d -> ConfigStore.update { it.copy(tintStrength = tintStrengths.stepFrom(it.tintStrength, d)) } }
            AdjustRow(
                "Wallpaper dimming",
                "${(config.wallpaperDim * 100).roundToInt()}%",
                fraction = dimSteps.positionOf(config.wallpaperDim),
            ) { d -> ConfigStore.update { it.copy(wallpaperDim = dimSteps.stepFrom(it.wallpaperDim, d)) } }
            AdjustRow("Row titles", if (config.showRowTitles) "On" else "Off") {
                ConfigStore.update { it.copy(showRowTitles = !it.showRowTitles) }
            }
            AdjustRow("App names", if (config.showAppNames) "On" else "Off") {
                ConfigStore.update { it.copy(showAppNames = !it.showAppNames) }
            }
            AdjustRow("Top bar", if (config.topBarFixed) "Stays in place" else "Scrolls with rows") {
                ConfigStore.update { it.copy(topBarFixed = !it.topBarFixed) }
            }
            AdjustRow("Home screen scrolling", if (config.homeScroll) "On" else "Off") {
                ConfigStore.update { it.copy(homeScroll = !it.homeScroll) }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }
}

@Composable
fun RemoteEditScreen(apps: List<AppEntry>, config: LauncherConfig, nav: Nav) {
    val rowId by RemoteEdit.row.collectAsState()
    val appPkg by RemoteEdit.app.collectAsState()
    val close = remember { FocusRequester() }
    BackHandler { RemoteEdit.stop() }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalCardsEnabled provides false) {
            HomeScreen(apps, config, false, nav, preview = true, highlightRow = rowId, highlightApp = appPkg)
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Editing from your phone",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            PillButton("Close", { RemoteEdit.stop() }, Modifier.focusRequester(close))
        }
    }
    LaunchedEffect(Unit) {
        delay(200)
        runCatching { close.requestFocus() }
        while (true) {
            delay(15_000)
            if (SystemClock.elapsedRealtime() - RemoteEdit.lastSeen > 5 * 60_000L) RemoteEdit.stop()
        }
    }
}

@Composable
fun AddonsScreen() {
    val context = LocalContext.current
    val status by Addons.status.collectAsState()
    var version by remember { mutableStateOf(0) }
    val items = buildList<Item> {
        for (kind in listOf(AddonKind.ICONS, AddonKind.WALLPAPER)) {
            add(
                Item.Header(
                    if (kind == AddonKind.ICONS) {
                        "Icon libraries. Downloaded from their authors, not installed as apps."
                    } else {
                        "Wallpaper plugins. These are apps, so you confirm each install."
                    },
                ),
            )
            Addons.catalog.filter { it.kind == kind }.forEach { addon ->
                val ready = Addons.isReady(context, addon)
                val state = status[addon.id] ?: Addons.state(context, addon)
                add(
                    Item.Action(
                        addon.name,
                        "By ${addon.author}. ${addon.licence}. $state",
                        checked = ready,
                    ) {
                        if (ready && kind == AddonKind.ICONS) Addons.remove(context, addon) else Addons.get(context, addon)
                        version++
                    },
                )
            }
        }
    }
    key(version) {}
    MenuList("Add-ons", items)
}

@Composable
fun IconPickScreen(pkg: String, label: String, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by produceState<List<PackIcon>?>(null) {
        value = withContext(Dispatchers.IO) { IconPacks.allIcons(context.applicationContext) }
    }
    var showAll by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val words = remember(label, pkg) {
        (label.lowercase().split(Regex("[^a-z0-9]+")) + pkg.lowercase().split('.'))
            .filter { it.length >= 3 && it !in setOf("com", "android", "app", "the", "for", "apps", "amazon") }
    }
    val icons = all.orEmpty()
    val matches = remember(icons, words) { icons.filter { icon -> words.any { icon.name.contains(it) } } }
    val shown = if (showAll || matches.isEmpty()) icons else matches

    Column(
        Modifier.fillMaxSize().background(Color(0xD9000000)).padding(horizontal = 56.dp, vertical = 24.dp),
    ) {
        Text("Icon for $label", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                "Matches for this app (${matches.size})",
                { showAll = false },
                Modifier.focusRequester(first),
                selected = !showAll,
            )
            PillButton("All icons (${icons.size})", { showAll = true }, selected = showAll)
        }
        when {
            all == null -> Text("Loading icons", color = Color(0xCCFFFFFF), fontSize = 14.sp)
            icons.isEmpty() -> Text(
                "No icon libraries yet. Add one under Oak settings, Add-ons.",
                color = Color(0xCCFFFFFF),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 20.dp),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { it.pack + "/" + it.name }) { icon ->
                    val drawable = remember(icon.pack, icon.name) {
                        IconPacks.drawableByName(context, icon.pack, icon.name)
                    }
                    var focused by remember { mutableStateOf(false) }
                    Column(Modifier.zIndex(if (focused) 1f else 0f)) {
                        FocusCard(
                            onClick = {
                                scope.launch {
                                    val ref = withContext(Dispatchers.IO) {
                                        drawable?.let { ConfigStore.importPng(IconPacks.png(it, 960)) }
                                    }
                                    if (ref != null) {
                                        ConfigStore.setCardMedia(pkg, ref)
                                        nav.pop()
                                    }
                                }
                            },
                            onFocus = { focused = it },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                        ) {
                            AsyncImage(
                                model = drawable,
                                contentDescription = icon.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().background(Color(0xFF2B2620)),
                            )
                        }
                        Text(
                            icon.name,
                            color = if (focused) Color.White else Color(0xB3FFFFFF),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }
}

@Composable
fun PhoneLinkScreen(config: LauncherConfig) {
    val address = remember { OakServer.address() }
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(SidePanelWidth)
                .fillMaxHeight()
                .background(Color(0xEB141210))
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Pair a phone", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (address == null || config.linkCode.isEmpty()) {
                Text("This TV is not connected to a network yet.", color = Color(0xFFDDDDDD), fontSize = 13.sp)
            } else {
                QrCode(
                    "http://$address:${OakServer.PORT}/?code=${config.linkCode}",
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)),
                )
                Text(
                    "Scan with your phone's camera. The phone must be on the same Wi-Fi or home network as this TV. " +
                        "Nothing is sent over the internet.",
                    color = Color(0xFFDDDDDD),
                    fontSize = 12.sp,
                )
                Text("Address  $address:${OakServer.PORT}", color = Color.White, fontSize = 14.sp)
                Text("Code  ${config.linkCode}", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            ActionRow(
                Item.Action("Make a new code", "Phones paired with the old code must scan again") {
                    OakServer.newCode()
                },
                Modifier.focusRequester(first),
            )
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }
}

@Composable
fun RowsScreen(config: LauncherConfig, nav: Nav) {
    val items = buildList<Item> {
        add(Item.Action("Add a row") { nav.push(Screen.RowEdit(ConfigStore.addRow())) })
        if (config.rows.isNotEmpty()) add(Item.Header("Your rows, top to bottom"))
        config.rows.forEach { row ->
            add(Item.Action(row.title.ifBlank { "Untitled row" }, "${row.apps.size} apps") {
                nav.push(Screen.RowEdit(row.id))
            })
        }
    }
    MenuList("Rows", items)
}

@Composable
fun RowEditScreen(id: String, config: LauncherConfig, nav: Nav) {
    val context = LocalContext.current
    val row = config.rows.firstOrNull { it.id == id }
    if (row == null) {
        MenuList("Row", listOf(Item.Header("This row was deleted")))
        return
    }
    val items = buildList<Item> {
        add(Item.Action("Name", row.title.ifBlank { "No title shown" }) {
            promptText(context, "Row name", row.title, "Leave empty for no title") { text ->
                ConfigStore.updateRow(id) { it.copy(title = text) }
            }
        })
        add(Item.Action("Show this row's title", if (row.showTitle) "On" else "Off") {
            ConfigStore.updateRow(id) { it.copy(showTitle = !it.showTitle) }
        })
        add(Item.Action("Apps in this row", "${row.apps.size} apps") { nav.push(Screen.RowApps(id)) })
        add(Item.Header("Position"))
        add(Item.Action("Adjust this row on screen", "Sliders on the right while you watch it move") {
            nav.push(Screen.LayoutEditor(id))
        })
        add(Item.Action("Alignment", row.align.name.lowercase().replaceFirstChar { it.uppercase() }) {
            ConfigStore.updateRow(id) { it.copy(align = RowAlign.entries.toList().after(it.align)) }
        })
        add(Item.Action("Move row start right", "Start margin ${row.startMargin}") {
            ConfigStore.updateRow(id) { it.copy(startMargin = (it.startMargin + 24).coerceAtMost(600)) }
        })
        add(Item.Action("Move row start left", "Start margin ${row.startMargin}") {
            ConfigStore.updateRow(id) { it.copy(startMargin = (it.startMargin - 24).coerceAtLeast(0)) }
        })
        add(Item.Action("Move row up") { ConfigStore.moveRow(id, -1) })
        add(Item.Action("Move row down") { ConfigStore.moveRow(id, 1) })
        add(Item.Header("Remove"))
        add(Item.Action("Delete this row", "Apps stay installed and stay in All apps") {
            ConfigStore.update { it.copy(rows = it.rows.filter { other -> other.id != id }) }
            nav.pop()
        })
    }
    MenuList(row.title.ifBlank { "Untitled row" }, items)
}

@Composable
fun RowAppsScreen(id: String, apps: List<AppEntry>, config: LauncherConfig) {
    val row = config.rows.firstOrNull { it.id == id }
    if (row == null) {
        MenuList("Row", listOf(Item.Header("This row was deleted")))
        return
    }
    val ordered = remember(id, apps) { apps.sortedBy { it.pkg !in row.apps } }
    val items = ordered.map { app ->
        val inRow = app.pkg in row.apps
        Item.Action(
            app.label,
            if (inRow) "In this row. Select to remove." else "Select to add",
            icon = app.banner ?: app.icon,
            checked = inRow,
        ) {
            ConfigStore.updateRow(id) {
                it.copy(apps = if (inRow) it.apps - app.pkg else it.apps + app.pkg)
            }
        }
    }
    MenuList("Apps in ${row.title.ifBlank { "this row" }}", items)
}

@Composable
fun DevicePagesScreen() {
    val context = LocalContext.current
    val pages by produceState<List<SettingsPage>?>(null) {
        value = withContext(Dispatchers.IO) { DeviceSettings.pages(context.applicationContext) }
    }
    val list = pages
    val items = when {
        list == null -> listOf<Item>(Item.Header("Looking for settings pages"))
        list.isEmpty() -> listOf<Item>(Item.Header("This device does not expose any settings pages"))
        else -> list.map { page ->
            Item.Action(page.title, page.detail) {
                if (!DeviceSettings.startFirst(context, listOf(page.intent()))) {
                    Toast.makeText(context, "That page would not open", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    MenuList("All settings pages", items, focusKey = list?.size)
}

@Composable
fun HiddenScreen(apps: List<AppEntry>, config: LauncherConfig) {
    val hidden = apps.filter { it.pkg in config.hidden }
    val items = if (hidden.isEmpty()) {
        listOf<Item>(Item.Header("No hidden apps"))
    } else {
        hidden.map { app ->
            Item.Action(app.label, "Select to show on home again", icon = app.banner ?: app.icon) {
                ConfigStore.update { it.copy(hidden = it.hidden - app.pkg) }
            }
        }
    }
    MenuList("Hidden apps", items, focusKey = hidden.size)
}

private fun storagePermissions(): Array<String> =
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun storageRoots(): List<File> {
    val roots = ArrayList<File>()
    roots.add(Environment.getExternalStorageDirectory())
    File("/storage").listFiles()?.forEach {
        if (it.isDirectory && it.canRead() && it.name != "emulated" && it.name != "self") roots.add(it)
    }
    return roots
}

private fun kindLabel(name: String): String = when (MediaTypes.kindOf(name)) {
    MediaKind.VIDEO -> "Video"
    MediaKind.LOTTIE -> "Lottie animation"
    else -> "Picture"
}

@Composable
fun LibraryGallery(
    title: String,
    startOnVideos: Boolean,
    onPick: (File) -> Unit,
    onLink: () -> Unit,
    onBrowse: () -> Unit,
) {
    var videos by remember { mutableStateOf(startOnVideos) }
    var version by remember { mutableStateOf(0) }
    var deleting by remember { mutableStateOf<File?>(null) }
    val firstTab = remember { FocusRequester() }
    val files = remember(videos, version) {
        OakServer.receivedDir.listFiles().orEmpty()
            .filter { file ->
                val kind = MediaTypes.kindOf(file.name)
                file.isFile && kind != null && (kind == MediaKind.VIDEO) == videos
            }
            .sortedByDescending { it.lastModified() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xB0000000))
            .padding(horizontal = 64.dp, vertical = 28.dp),
    ) {
        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.padding(top = 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillButton("Pictures", { videos = false }, Modifier.focusRequester(firstTab), selected = !videos)
            PillButton("Videos", { videos = true }, selected = videos)
            PillButton("Add from a web link", onLink)
            PillButton("Browse this device", onBrowse)
        }
        if (files.isEmpty()) {
            Text(
                if (videos) {
                    "No videos in the library yet. Send some from your phone with Oak Launcher Companion, or add one from a web link."
                } else {
                    "No pictures in the library yet. Send some from your phone with Oak Launcher Companion, or add one from a web link."
                },
                color = Color(0xCCFFFFFF),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(files, key = { it.name }) { file ->
                    var focused by remember { mutableStateOf(false) }
                    Column(Modifier.zIndex(if (focused) 1f else 0f)) {
                        FocusCard(
                            onClick = { onPick(file) },
                            onMenu = { deleting = file },
                            onFocus = { focused = it },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                        ) { isFocused ->
                            FilePreview(file, isFocused, Modifier.fillMaxSize().background(Color(0xFF2B2620)))
                        }
                        Text(
                            file.name,
                            color = if (focused) Color.White else Color(0xB3FFFFFF),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { firstTab.requestFocus() }
    }

    deleting?.let { file ->
        val first = remember { FocusRequester() }
        Dialog(onDismissRequest = { deleting = null }) {
            Column(
                Modifier.width(360.dp).clip(RoundedCornerShape(16.dp)).background(Panel).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    file.name,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp),
                )
                ActionRow(Item.Action("Keep it") { deleting = null }, Modifier.focusRequester(first))
                ActionRow(
                    Item.Action("Delete from the library", "A wallpaper or card already using it is not affected") {
                        file.delete()
                        deleting = null
                        version++
                    },
                )
            }
        }
        LaunchedEffect(file) {
            delay(120)
            runCatching { first.requestFocus() }
        }
    }
}

@Composable
fun PickScreen(target: PickTarget, config: LauncherConfig, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(
            storagePermissions().all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            },
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result.values.all { it }
    }

    val roots = remember(granted) { storageRoots() }
    var dir by remember { mutableStateOf<File?>(null) }
    var remote by remember { mutableStateOf<GitHubLocation?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var browsing by pickBrowsing
    DisposableEffect(Unit) {
        pickBrowsing.value = false
        onDispose { pickBrowsing.value = false }
    }

    BackHandler(enabled = busy == null && (dir != null || remote != null || browsing)) {
        val folder = dir
        val location = remote
        if (location != null) {
            remote = location.parent()
        } else if (folder != null) {
            dir = if (roots.any { it == folder }) null else folder.parentFile
        } else {
            browsing = false
        }
    }

    fun apply(ref: MediaRef) {
        when (target) {
            PickTarget.Wallpaper -> ConfigStore.setWallpaper(ref)
            is PickTarget.Card -> ConfigStore.setCardMedia(target.pkg, ref)
        }
        nav.pop()
    }

    fun useLocal(file: File) {
        busy = "Saving"
        scope.launch {
            val ref = withContext(Dispatchers.IO) {
                if (file.parentFile != OakServer.receivedDir) {
                    try {
                        file.copyTo(OakServer.freeFile(file.name))
                    } catch (e: Exception) {
                    }
                }
                ConfigStore.importMedia(file)
            }
            if (ref == null) {
                busy = null
                Toast.makeText(context, "Could not read that file", Toast.LENGTH_SHORT).show()
            } else {
                apply(ref)
            }
        }
    }

    fun useRemote(url: String, remember: Boolean) {
        busy = "Downloading"
        scope.launch {
            val ref = withContext(Dispatchers.IO) {
                val file = Remote.download(url, OakServer.receivedDir) ?: return@withContext null
                ConfigStore.importMedia(file)
            }
            if (ref == null) {
                busy = null
                Toast.makeText(
                    context,
                    "Could not download a picture, video or Lottie file from that link",
                    Toast.LENGTH_LONG,
                ).show()
            } else {
                if (remember) ConfigStore.rememberLink(url)
                apply(ref)
            }
        }
    }

    fun openLink(text: String) {
        if (text.isBlank()) return
        val url = Remote.normalize(text)
        val location = Remote.parseGitHub(url)
        if (location != null) {
            ConfigStore.rememberLink(url)
            remote = location
        } else {
            useRemote(url, remember = true)
        }
    }

    val location = remote
    val listing by produceState<List<RemoteEntry>?>(null, location) {
        value = null
        if (location != null) {
            value = withContext(Dispatchers.IO) { Remote.list(location) } ?: emptyList()
        }
    }

    val title = when (target) {
        PickTarget.Wallpaper -> "Choose wallpaper"
        is PickTarget.Card -> "Card art for ${target.label}"
    }

    if (busy == null && !browsing && remote == null && dir == null) {
        LibraryGallery(
            title = title,
            startOnVideos = target == PickTarget.Wallpaper && config.wallpaper?.kind == MediaKind.VIDEO,
            onPick = { useLocal(it) },
            onLink = { promptText(context, "Web link", "", "https://") { openLink(it) } },
            onBrowse = { browsing = true },
        )
        return
    }

    val current = dir
    val entries = listing
    val items = buildList<Item> {
        when {
            busy != null -> add(Item.Header(busy ?: ""))
            location != null -> {
                add(Item.Header("GitHub: ${location.label}"))
                when {
                    entries == null -> add(Item.Header("Loading"))
                    entries.isEmpty() -> add(Item.Header("Nothing usable here, or GitHub could not be reached"))
                    else -> entries.forEach { entry ->
                        if (entry.isDir) {
                            add(Item.Action(entry.name, "Folder") { remote = location.child(entry.name) })
                        } else {
                            add(Item.Action(entry.name, kindLabel(entry.name)) {
                                entry.downloadUrl?.let { useRemote(it, remember = false) }
                            })
                        }
                    }
                }
            }
            current == null -> {
                add(Item.Header("From the internet"))
                add(
                    Item.Action(
                        "Add from a web link",
                        "A direct link to a picture, GIF, video or Lottie file, or a GitHub folder of icons",
                    ) {
                        promptText(context, "Web link", "", "https://") { openLink(it) }
                    },
                )
                config.links.forEach { link ->
                    add(Item.Action(link, "Recent link") { openLink(link) })
                }
                add(Item.Header("From this device"))
                if (!granted) {
                    add(
                        Item.Action("Allow file access", "Oak needs this to read your pictures and videos") {
                            ask.launch(storagePermissions())
                        },
                    )
                } else {
                    roots.forEachIndexed { index, root ->
                        add(
                            Item.Action(
                                if (index == 0) "Internal storage" else "USB or SD: ${root.name}",
                                root.path,
                            ) { dir = root },
                        )
                    }
                }
            }
            else -> {
                add(Item.Header(current.path))
                val found = current.listFiles()?.toList().orEmpty().filter { !it.name.startsWith(".") }
                val folders = found.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
                val files = found
                    .filter { it.isFile && MediaTypes.kindOf(it.name) != null }
                    .sortedBy { it.name.lowercase() }
                if (folders.isEmpty() && files.isEmpty()) add(Item.Header("Nothing usable in this folder"))
                folders.forEach { folder -> add(Item.Action(folder.name, "Folder") { dir = folder }) }
                files.forEach { file -> add(Item.Action(file.name, kindLabel(file.name)) { useLocal(file) }) }
            }
        }
    }
    MenuList(title, items, focusKey = listOf(current, location, granted, busy, entries?.size))
}
