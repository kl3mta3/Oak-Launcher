package app.oak.launcher.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FoundTv(val name: String, val host: String)

class MainActivity : ComponentActivity() {
    private val shared = mutableStateListOf<Uri>()
    private val sharedLink = mutableStateOf("")
    private val paired = mutableStateOf<Pair<String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readShare(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE0A860),
                    onPrimary = Color(0xFF15120F),
                    background = Color(0xFF15120F),
                    surface = Color(0xFF241F1A),
                ),
            ) {
                SendScreen(shared, sharedLink.value, paired.value) { sharedLink.value = it }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    @Suppress("DEPRECATION")
    private fun readShare(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data
                val host = data?.getQueryParameter("host")
                val code = data?.getQueryParameter("code")
                if (data?.scheme == "oaklaunchercompanion" && !host.isNullOrBlank()) paired.value = host to code.orEmpty()
            }
            Intent.ACTION_SEND -> {
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) {
                    shared.add(uri)
                } else {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                        sharedLink.value = text.split(Regex("\\s+")).firstOrNull { it.startsWith("http") } ?: text
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { shared.addAll(it) }
            }
        }
    }
}

private fun describe(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    var size = -1L
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    } catch (e: Exception) {
    }
    return name to size
}

@Composable
fun PanelView(url: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(
        Modifier
            .fillMaxSize()
            .oakBackground()
            .systemBarsPadding(),
    ) {
        GlassButton(
            "Back to Oak Launcher Companion",
            onClick = onClose,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            primary = false,
        )
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    setBackgroundColor(0xFF15120F.toInt())
                    loadUrl(url)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = OakGold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun SendScreen(
    shared: MutableList<Uri>,
    sharedLink: String,
    paired: Pair<String, String>?,
    onLinkChange: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("oak", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var code by remember { mutableStateOf(prefs.getString("code", "") ?: "") }
    var apply by remember { mutableStateOf("none") }
    var apps by remember { mutableStateOf<List<TvApp>>(emptyList()) }
    var chosenApp by remember { mutableStateOf<TvApp?>(null) }
    var busy by remember { mutableStateOf(false) }
    var panelUrl by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    val found = remember { mutableStateListOf<FoundTv>() }
    val log = remember { mutableStateListOf<String>() }
    var note by remember { mutableStateOf<ConnectionNote?>(null) }
    var checking by remember { mutableStateOf(false) }

    var tv by remember { mutableStateOf<TvState?>(null) }
    var setupText by remember { mutableStateOf<String?>(null) }
    var settingUp by remember { mutableStateOf(false) }

    fun setUpTv(airplay: Boolean?) {
        settingUp = true
        val askedHost = host
        val askedCode = code
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                TvSetup.run(askedHost, askedCode, airplay) { step -> scope.launch { if (settingUp) setupText = step } }
            }
            val now = withContext(Dispatchers.IO) { TvSetup.state(askedHost, askedCode) }
            settingUp = false
            setupText = result.message
            if (now != null) tv = now
        }
    }

    LaunchedEffect(host, code, note) {
        tv = if (host.isBlank() || code.length != 4) null else withContext(Dispatchers.IO) { TvSetup.state(host, code) }
    }

    fun save() {
        prefs.edit().putString("host", host).putString("code", code).apply()
    }

    fun say(text: String) {
        log.add(0, text)
    }

    LaunchedEffect(paired) {
        if (paired != null) {
            host = paired.first
            if (paired.second.isNotEmpty()) code = paired.second
            save()
            note = ConnectionNote(paired.first, "Paired with the TV at ${paired.first}", true)
        }
    }

    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {}

            @Suppress("DEPRECATION")
            override fun onServiceFound(info: NsdServiceInfo) {
                try {
                    manager.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                val address = resolved.host?.hostAddress ?: return
                                scope.launch {
                                    if (found.none { it.host == address }) {
                                        found.add(FoundTv(resolved.serviceName, address))
                                    }
                                }
                            }
                        },
                    )
                } catch (e: Exception) {
                }
            }
        }
        try {
            manager.discoverServices("_oak._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
        }
        onDispose {
            try {
                manager.stopServiceDiscovery(listener)
            } catch (e: Exception) {
            }
        }
    }

    fun ready(): Boolean {
        if (host.isBlank() || code.isBlank()) {
            say("Enter the TV address and the code first")
            return false
        }
        if (apply == "card" && chosenApp == null) {
            say("Choose which app's card to change")
            return false
        }
        save()
        return true
    }

    fun sendUris(uris: List<Uri>) {
        if (uris.isEmpty() || !ready()) return
        busy = true
        scope.launch {
            for (uri in uris) {
                val (name, size) = describe(context, uri)
                progress = 0f
                val result = withContext(Dispatchers.IO) {
                    try {
                        if (size > 0) {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                OakClient.upload(host, code, name, size, stream, apply, chosenApp?.pkg) { progress = it }
                            } ?: SendResult(false, "Could not open the file")
                        } else {
                            val copy = File(context.cacheDir, "send-" + System.nanoTime())
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                copy.outputStream().use { input.copyTo(it) }
                            }
                            val sent = copy.inputStream().use { stream ->
                                OakClient.upload(host, code, name, copy.length(), stream, apply, chosenApp?.pkg) {
                                    progress = it
                                }
                            }
                            copy.delete()
                            sent
                        }
                    } catch (e: Exception) {
                        SendResult(false, "Could not read the file")
                    }
                }
                say("$name: ${result.message}")
            }
            shared.clear()
            busy = false
        }
    }

    fun sendLink(viaPhone: Boolean) {
        val link = sharedLink.trim()
        if (link.isEmpty()) {
            say("Paste a link first")
            return
        }
        if (!ready()) return
        busy = true
        progress = 0f
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (viaPhone) {
                    val file = OakClient.download(link, context.cacheDir)
                    if (file == null) {
                        SendResult(false, "This phone could not download that link")
                    } else {
                        val sent = file.inputStream().use { stream ->
                            OakClient.upload(host, code, file.name, file.length(), stream, apply, chosenApp?.pkg) {
                                progress = it
                            }
                        }
                        file.delete()
                        sent
                    }
                } else {
                    OakClient.fetch(host, code, link, apply, chosenApp?.pkg)
                }
            }
            say("Link: ${result.message}")
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        sendUris(uris)
    }

    val openPanel = panelUrl
    if (openPanel != null) {
        PanelView(openPanel) { panelUrl = null }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .oakBackground()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(
                painter = painterResource(R.drawable.oak_icon),
                contentDescription = null,
                modifier = Modifier
                    .size(68.dp)
                    .shadow(10.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, Color(0x8CE2CD78), RoundedCornerShape(18.dp)),
            )
            Column {
                Text("Oak Launcher Companion", color = Color(0xFFF1E3A0), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("Works on your home network only", color = OakSoft, fontSize = 13.sp)
            }
        }

        GlassCard {
            SectionTitle("Your TV")
            Text(
                "Easiest: on the TV open Oak settings, Pair a phone, and scan the QR code with this phone's camera.",
                color = OakSoft,
                fontSize = 13.sp,
            )
            found.forEach { tv ->
                GlassButton(
                    "${tv.name}  (${tv.host})",
                    onClick = {
                        host = tv.host
                        save()
                    },
                    primary = tv.host == host,
                )
            }
            GlassField(host, { host = it }, "TV address, for example 192.168.1.50", KeyboardType.Uri)
            GlassField(code, { code = it.filter(Char::isDigit).take(4) }, "Code from Oak settings, Pair a phone", KeyboardType.Number)
            GlassButton(
                "Check connection",
                onClick = {
                    val asked = host
                    checking = true
                    scope.launch {
                        val name = withContext(Dispatchers.IO) { OakClient.info(asked) }
                        note = if (name == null) {
                            ConnectionNote(asked, "No Oak found at that address", false)
                        } else {
                            ConnectionNote(asked, "Connected to Oak on $name", true)
                        }
                        checking = false
                        if (name != null) save()
                    }
                },
                enabled = !checking,
                primary = false,
            )
            val shown = note
            if (checking) {
                Text("Checking", color = OakSoft, fontSize = 15.sp)
            } else if (shown != null && shown.host == host) {
                Text(
                    (if (shown.good) "\u2713  " else "!  ") + shown.text,
                    color = if (shown.good) OakGold else Color(0xFFFFA04D),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        GlassCard {
            SectionTitle("Customize the TV")
            Text("Rows, apps, wallpaper, icons and look, shown live on the TV.", color = OakSoft, fontSize = 13.sp)
            GlassButton(
                "Open the editor",
                onClick = {
                    if (host.isBlank() || code.isBlank()) {
                        say("Enter the TV address and the code first")
                    } else {
                        save()
                        panelUrl = OakClient.pageUrl(host, code)
                    }
                },
            )
        }

        tv?.let { state ->
            GlassCard {
                SectionTitle("TV setup")
                Text(
                    "Needs ADB debugging turned on in the TV's Developer options. The TV then asks you to allow this phone.",
                    color = OakSoft,
                    fontSize = 13.sp,
                )
                if (!state.homeReady || !state.homeOn) {
                    GlassButton("Set up the Home button", onClick = { setUpTv(null) }, enabled = !settingUp)
                }
                if (state.airplay) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Open AirPlay when a phone connects", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Switch(checked = state.airplayOpens, onCheckedChange = { setUpTv(it) }, enabled = !settingUp)
                    }
                }
                if (state.homeReady && state.homeOn) Text("The Home button is set up.", color = OakSoft, fontSize = 13.sp)
                setupText?.let { Text(it, color = OakGold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        GlassCard {
            SectionTitle("Send to the TV")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("Just save", apply == "none", Modifier.weight(1f)) { apply = "none" }
                GlassChip("Wallpaper", apply == "wallpaper", Modifier.weight(1f)) { apply = "wallpaper" }
                GlassChip("Card art", apply == "card", Modifier.weight(1f)) {
                    apply = "card"
                    if (apps.isEmpty()) {
                        scope.launch {
                            val list = withContext(Dispatchers.IO) { OakClient.apps(host, code) }
                            if (list == null) say("Could not read the app list. Check the address and code.") else apps = list
                        }
                    }
                }
            }
            if (apply == "card") {
                val chosen = chosenApp
                if (chosen == null) {
                    Text("Choose the app:", color = Color.White, fontSize = 14.sp)
                    apps.forEach { app -> GlassButton(app.label, onClick = { chosenApp = app }, primary = false) }
                } else {
                    Text("Card for: ${chosen.label}", color = Color.White, fontSize = 14.sp)
                    GlassButton("Choose a different app", onClick = { chosenApp = null }, primary = false)
                }
            }
            if (shared.isNotEmpty()) {
                GlassButton("Send ${shared.size} shared item(s)", onClick = { sendUris(shared.toList()) }, enabled = !busy)
            }
            GlassButton("Pick files to send", onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy)
        }

        GlassCard {
            SectionTitle("Web link")
            GlassField(sharedLink, onLinkChange, "https://", KeyboardType.Uri)
            GlassButton("Download here, then send to TV", onClick = { sendLink(viaPhone = true) }, enabled = !busy)
            GlassButton("Let the TV download it", onClick = { sendLink(viaPhone = false) }, enabled = !busy, primary = false)
        }

        if (busy) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                color = OakGold,
                trackColor = Color(0x33FFFFFF),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        log.forEach { line -> Text(line, color = OakSoft, fontSize = 13.sp) }
        Text(
            "Privacy policy",
            color = OakGold,
            fontSize = 15.sp,
            modifier = Modifier
                .clickable {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY)))
                    } catch (e: Exception) {
                        say("The privacy policy is at $PRIVACY_POLICY")
                    }
                }
                .padding(vertical = 14.dp),
        )
    }
}

private const val PRIVACY_POLICY = "https://oaklauncher.app/privacy.html"

private class ConnectionNote(val host: String, val text: String, val good: Boolean)

val OakGold = Color(0xFFE2CD78)
val OakSoft = Color(0xFFC9D6BD)

fun Modifier.oakBackground(): Modifier = drawBehind {
    drawRect(
        Brush.linearGradient(
            listOf(Color(0xFF05160E), Color(0xFF0A2215), Color(0xFF0F2C1A)),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
    )
    drawRect(
        Brush.radialGradient(
            listOf(Color(0x99969632), Color(0x553C5F28), Color.Transparent),
            center = Offset(size.width, 0f),
            radius = size.width * 1.1f,
        ),
    )
    drawRect(
        Brush.radialGradient(
            listOf(Color(0x66285A32), Color.Transparent),
            center = Offset(0f, size.height),
            radius = size.width * 0.9f,
        ),
    )
}

@Composable
fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(Color(0x30BEE1A0), Color(0x1478AA6E), Color(0x0DFFFFFF))),
            )
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x40D6BE69))), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(15.dp)
    val colours = if (primary) {
        listOf(Color(0xFFF3E195), Color(0xFFD9BB58), Color(0xFFA98730))
    } else {
        listOf(Color(0xFF7E9F6A), Color(0xFF3F6A49), Color(0xFF1F4530))
    }
    Box(
        modifier
            .fillMaxWidth()
            .offset(y = if (pressed) 2.dp else 0.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(if (pressed) 2.dp else 9.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(colours))
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0x73FFFFFF), Color(0x14FFFFFF), Color.Transparent),
                        endY = size.height * 0.55f,
                    ),
                )
                drawRect(Color(0x38000000), Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
            }
            .border(1.dp, if (primary) Color(0xFFF6E9AE) else Color(0x80C8E4AA), shape)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (primary) Color(0xFF1F1B06) else Color(0xFFF1F5E8),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
        )
    }
}

@Composable
fun GlassChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GlassButton(text, onClick, modifier, primary = selected)
}

@Composable
fun GlassField(value: String, onChange: (String) -> Unit, label: String, keyboard: KeyboardType) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedContainerColor = Color(0x26000000),
            unfocusedContainerColor = Color(0x1F000000),
            focusedBorderColor = OakGold,
            unfocusedBorderColor = Color(0x59D6BE69),
            focusedLabelColor = OakGold,
            unfocusedLabelColor = OakSoft,
            cursorColor = OakGold,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
