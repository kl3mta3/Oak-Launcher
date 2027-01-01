package com.oaklauncher

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.text.InputType
import android.view.LayoutInflater
import android.widget.EditText
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import android.graphics.BlurMaskFilter
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import androidx.compose.ui.geometry.Size
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.delay
import java.io.File

val Accent = Color(0xFFE0A860)
val Panel = Color(0xF21C1712)

val TintPresets: List<Pair<String, Int?>> = listOf(
    "None" to null,
    "Amber" to 0xFFE0A860.toInt(),
    "Red" to 0xFFD8443C.toInt(),
    "Blue" to 0xFF3D7BE0.toInt(),
    "Green" to 0xFF3FA66B.toInt(),
    "Purple" to 0xFF8A5BD6.toInt(),
    "Cyan" to 0xFF29C5E6.toInt(),
    "Pink" to 0xFFE85AA5.toInt(),
    "Orange" to 0xFFF28C28.toInt(),
    "Black" to 0xFF000000.toInt(),
    "White" to 0xFFFFFFFF.toInt(),
)

class FocusStyle(val color: Color, val glow: Boolean)

val LocalFocusStyle = staticCompositionLocalOf { FocusStyle(Color.White, false) }

fun Modifier.glow(color: Color, radius: Dp, corner: Dp): Modifier = drawBehind {
    val blur = radius.toPx()
    if (blur <= 0f) return@drawBehind
    val round = corner.toPx()
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = color.toArgb()
        paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, round, round, paint)
    }
}

fun tintName(value: Int?): String = TintPresets.firstOrNull { it.second == value }?.first ?: "Custom"

fun nextTint(value: Int?): Int? {
    val index = TintPresets.indexOfFirst { it.second == value }
    return TintPresets[(index + 1) % TintPresets.size].second
}

fun <T> List<T>.after(current: T): T = this[(indexOf(current) + 1) % size]

fun promptText(context: Context, title: String, initial: String, hint: String, onDone: (String) -> Unit) {
    val input = EditText(context).apply {
        setText(initial)
        this.hint = hint
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSelection(text.length)
    }
    AlertDialog.Builder(context)
        .setTitle(title)
        .setView(input)
        .setPositiveButton("OK") { _, _ -> onDone(input.text.toString().trim()) }
        .setNegativeButton("Cancel", null)
        .show()
}

val LocalCardsEnabled = staticCompositionLocalOf { true }

@Composable
fun AdjustRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    fraction: Float? = null,
    onStep: (Int) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight, Key.DirectionCenter, Key.Enter -> 1
                    else -> 0
                }
                if (delta == 0) {
                    false
                } else {
                    if (event.type == KeyEventType.KeyDown) onStep(delta)
                    true
                }
            }
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White else Color(0x22FFFFFF))
            .focusable()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = if (focused) Color.Black else Color.White,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "\u2039 $value \u203A",
                color = if (focused) Color.Black else Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        if (fraction != null) {
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (focused) Color(0x33000000) else Color(0x33FFFFFF)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(if (focused) Color(0xFFA8731A) else Accent),
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMenu: (() -> Unit)? = null,
    onFocus: (Boolean) -> Unit = {},
    shape: Shape = RoundedCornerShape(10.dp),
    scaleTo: Float = 1.08f,
    glowCorner: Dp? = null,
    idleGlow: Color? = null,
    idleGlowSize: Dp = 12.dp,
    content: @Composable BoxScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val enabled = LocalCardsEnabled.current
    val style = LocalFocusStyle.current
    val scale by animateFloatAsState(if (focused) scaleTo else 1f, label = "focusScale")
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (glowCorner != null && idleGlow != null) {
                    Modifier.glow(idleGlow.copy(alpha = 0.75f), idleGlowSize, glowCorner)
                } else {
                    Modifier
                },
            )
            .then(
                if (glowCorner != null && focused && style.glow) {
                    Modifier.glow(style.color.copy(alpha = 0.9f), 16.dp, glowCorner)
                } else {
                    Modifier
                },
            )
            .onFocusChanged {
                focused = it.isFocused
                onFocus(it.isFocused)
            }
            .onKeyEvent { event ->
                if (onMenu != null && event.key == Key.Menu) {
                    if (event.type == KeyEventType.KeyUp) onMenu()
                    true
                } else {
                    false
                }
            }
            .clip(shape)
            .border(3.dp, if (focused) style.color else Color.Transparent, shape)
            .then(
                if (enabled) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onLongClick = onMenu,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        content(focused)
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    FocusCard(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(50), scaleTo = 1.05f) { focused ->
        Box(
            Modifier
                .background(
                    when {
                        focused -> Color.White
                        selected -> Color(0xFF8A6327)
                        else -> Color(0x33FFFFFF)
                    },
                )
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(text, color = if (focused) Color.Black else Color.White, fontSize = 14.sp)
        }
    }
}

sealed interface Item {
    data class Header(val text: String) : Item
    data class Action(
        val title: String,
        val detail: String? = null,
        val icon: Any? = null,
        val checked: Boolean = false,
        val onClick: () -> Unit,
    ) : Item
}

@Composable
fun ActionRow(item: Item.Action, modifier: Modifier = Modifier) {
    FocusCard(
        onClick = item.onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        scaleTo = 1.01f,
    ) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (focused) Color.White else Color(0x22FFFFFF))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.icon != null) {
                AsyncImage(
                    model = item.icon,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.width(64.dp).height(36.dp).clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    color = if (focused) Color.Black else Color.White,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.detail != null) {
                    Text(
                        item.detail,
                        color = if (focused) Color(0xFF444444) else Color(0xFFBBBBBB),
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.checked) {
                Spacer(Modifier.width(14.dp))
                CheckMark(if (focused) Color(0xFFA8731A) else Accent)
            }
        }
    }
}

@Composable
fun CheckMark(color: Color) {
    Canvas(Modifier.size(26.dp)) {
        val stroke = 3.5.dp.toPx()
        val elbow = Offset(size.width * 0.4f, size.height * 0.8f)
        drawLine(color, Offset(size.width * 0.12f, size.height * 0.52f), elbow, stroke, StrokeCap.Round)
        drawLine(color, elbow, Offset(size.width * 0.9f, size.height * 0.2f), stroke, StrokeCap.Round)
    }
}

@Composable
fun MenuList(title: String, items: List<Item>, focusKey: Any? = Unit) {
    val first = remember { FocusRequester() }
    val firstAction = items.indexOfFirst { it is Item.Action }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .align(Alignment.CenterEnd)
            .width(SidePanelWidth)
            .fillMaxHeight()
            .background(Color(0xEB141210))
            .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        Text(
            title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 14.dp),
        ) {
            itemsIndexed(items) { index, item ->
                when (item) {
                    is Item.Header -> Text(
                        item.text,
                        color = Accent,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                    )
                    is Item.Action -> ActionRow(
                        item,
                        if (index == firstAction) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
    }
    }
    LaunchedEffect(focusKey, firstAction >= 0) {
        if (firstAction >= 0) {
            delay(120)
            runCatching { first.requestFocus() }
        }
    }
}

val SidePanelWidth = 300.dp

@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        try {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        } catch (e: Exception) {
            null
        }
    }
    Canvas(modifier.background(Color.White)) {
        val grid = matrix ?: return@Canvas
        val cell = size.minDimension / grid.width
        for (y in 0 until grid.height) {
            for (x in 0 until grid.width) {
                if (grid[x, y]) {
                    drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
                }
            }
        }
    }
}

@Composable
fun SidePanel(title: String, items: List<Item.Action>, focusKey: Any?, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(SidePanelWidth)
                    .fillMaxHeight()
                    .background(Color(0xEB141210))
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                )
                items.forEachIndexed { index, action ->
                    key(focusKey, index) {
                        ActionRow(action, if (index == 0) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
        }
    }
    LaunchedEffect(focusKey) {
        delay(120)
        runCatching { first.requestFocus() }
    }
}

@Composable
fun GearButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(50), scaleTo = 1.08f) { focused ->
        Box(
            Modifier.size(38.dp).background(if (focused) Color.White else Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            val color = if (focused) Color.Black else Color.White
            Canvas(Modifier.size(20.dp)) {
                val outer = size.minDimension / 2f
                val inner = outer * 0.6f
                for (i in 0 until 8) {
                    rotate(i * 45f) {
                        drawLine(
                            color,
                            Offset(center.x, center.y - outer),
                            Offset(center.x, center.y - inner),
                            strokeWidth = outer * 0.38f,
                        )
                    }
                }
                drawCircle(color, inner * 0.92f, style = Stroke(outer * 0.34f))
            }
        }
    }
}

@Composable
fun MediaView(ref: MediaRef, modifier: Modifier = Modifier, animate: Boolean = true) {
    val file = remember(ref.file) { ConfigStore.fileFor(ref) }
    when (ref.kind) {
        MediaKind.IMAGE -> AsyncImage(
            model = file,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
        MediaKind.LOTTIE -> {
            val composition by rememberLottieComposition(LottieCompositionSpec.File(file.absolutePath))
            LottieAnimation(
                composition = composition,
                modifier = modifier,
                isPlaying = animate,
                iterations = LottieConstants.IterateForever,
                contentScale = ContentScale.Crop,
            )
        }
        MediaKind.VIDEO -> Box(modifier) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (animate) VideoView(Uri.fromFile(file), Modifier.fillMaxSize())
        }
    }
}

@Composable
fun VideoWallpaper(ref: MediaRef, play: Boolean) {
    val file = remember(ref.file) { ConfigStore.fileFor(ref) }
    var poster by remember(ref.file) { mutableStateOf(Posters.existing(file)) }
    var canPlay by remember(ref.file) { mutableStateOf(poster != null) }
    LaunchedEffect(ref.file) {
        if (poster == null) poster = withContext(Dispatchers.IO) { Posters.make(file) }
        canPlay = true
    }
    Box(Modifier.fillMaxSize()) {
        poster?.let {
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (play && canPlay) VideoView(Uri.fromFile(file), Modifier.fillMaxSize())
    }
}

@Composable
fun FilePreview(file: File, playing: Boolean, modifier: Modifier = Modifier) {
    if (MediaTypes.kindOf(file.name) == MediaKind.LOTTIE) {
        val composition by rememberLottieComposition(LottieCompositionSpec.File(file.absolutePath))
        LottieAnimation(
            composition = composition,
            modifier = modifier,
            isPlaying = playing,
            iterations = LottieConstants.IterateForever,
            contentScale = ContentScale.Crop,
        )
    } else {
        val context = LocalContext.current
        val request = remember(file) {
            ImageRequest.Builder(context).data(file).videoFrameMillis(1500).build()
        }
        AsyncImage(
            model = request,
            contentDescription = file.name,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoView(file: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(file))
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { LayoutInflater.from(it).inflate(R.layout.video_view, null) as PlayerView },
        update = { it.player = player },
        modifier = modifier,
    )
}
