package app.sobremesa

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF14110F)
private val Panel = Color(0xFF211C18)
private val Line = Color(0xFF3A322B)
private val Cream = Color(0xFFF6EBDD)
private val Muted = Color(0xFFB3A494)
private val Lamp = Color(0xFFF4B860)
private val Alert = Color(0xFFFF9C82)

class MainActivity : ComponentActivity() {
    private var wav: String? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true) ListenService.start(this, wav)
        else ListenService.live.value = Live(error = "Sans le micro, impossible d'écouter. Autorise-le dans les paramètres de l'application.")
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        debugCommands(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Lamp, onPrimary = Night, background = Night, onBackground = Cream,
                surface = Panel, onSurface = Cream, onSurfaceVariant = Muted, outline = Line, secondaryContainer = Lamp, onSecondaryContainer = Night)) {
                Surface(Modifier.fillMaxSize(), color = Night) { Root(::startListening) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); debugCommands(intent) }

    private fun debugCommands(i: Intent) {
        if (!BuildConfig.DEBUG) return
        wav = i.getStringExtra("wav")
        i.getStringExtra("voice")?.let { v -> Settings.update { it.copy(voice = v == "on") } }
        when (i.getStringExtra("do")) {
            "download" -> startForegroundService(Intent(this, DownloadService::class.java))
            "listen" -> startListening()
            "stop" -> ListenService.stop(this)
        }
    }

    private fun startListening() {
        val want = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        if (checkSelfPermission(want[0]) == PackageManager.PERMISSION_GRANTED) ListenService.start(this, wav) else ask.launch(want)
    }
}

@Composable
private fun Root(start: () -> Unit) {
    val c = LocalContext.current
    val prefs by Settings.prefs.collectAsState()
    val dl by DownloadService.state.collectAsState()
    var settings by remember { mutableStateOf(false) }
    val missing = remember(prefs.engine, dl.running, dl.error) { Models.missing(c, prefs.engine) }
    BackHandler(settings) { settings = false }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when {
            settings -> SettingsScreen(prefs) { settings = false }
            missing.isNotEmpty() || dl.running -> SetupScreen(missing.sumOf { it.size }, dl) { settings = true }
            else -> TableScreen(prefs, start) { settings = true }
        }
    }
}

@Composable
private fun Title(right: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("Sobremesa", fontFamily = FontFamily.Serif, fontSize = 24.sp, color = Cream, modifier = Modifier.weight(1f))
    right()
}

private fun go(bytes: Long) = String.format(Locale.FRANCE, "%.1f Go", bytes / 1e9)

@Composable
private fun SetupScreen(bytes: Long, dl: Download, openSettings: () -> Unit) {
    val c = LocalContext.current
    val metered = remember { c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }
    Column(Modifier.fillMaxSize()) {
        Title { TextButton(openSettings) { Text("Réglages") } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
            Text("Pose le téléphone sur la table, il te raconte la conversation en français.", fontSize = 28.sp, lineHeight = 36.sp)
            Spacer(Modifier.height(16.dp))
            Text("À faire une seule fois : télécharger les modèles. Ensuite, l'écoute marche même sans Internet et rien ne sort du téléphone.",
                color = Muted, fontSize = 17.sp, lineHeight = 25.sp)
            Spacer(Modifier.height(24.dp))
            NameField(Settings.prefs.collectAsState().value.name)
            Spacer(Modifier.height(24.dp))
            if (dl.running) {
                LinearProgressIndicator({ (dl.done.toFloat() / dl.total) }, Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), trackColor = Line)
                Spacer(Modifier.height(10.dp))
                Text(if (dl.checking) "Vérification du fichier…" else "${go(dl.done)} sur ${go(dl.total)}", color = Muted)
            } else {
                dl.error?.let { Text(it, color = Alert); Spacer(Modifier.height(12.dp)) }
                if (metered) { Text("Tu es sur le réseau mobile : passe en Wi-Fi si ton forfait est limité.", color = Alert); Spacer(Modifier.height(12.dp)) }
                Button({ c.startForegroundService(Intent(c, DownloadService::class.java)) }, Modifier.fillMaxWidth().height(60.dp)) {
                    Text("Télécharger ${go(bytes)}", fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
private fun TableScreen(prefs: Prefs, start: () -> Unit, openSettings: () -> Unit) {
    val c = LocalContext.current
    val live by ListenService.live.collectAsState()
    val cards by ListenService.cards.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(cards.size) { if (cards.isNotEmpty()) list.animateScrollToItem(cards.size - 1) }
    Column(Modifier.fillMaxSize()) {
        Title {
            FilterChip(prefs.voice, { Settings.update { it.copy(voice = !it.voice) } }, { Text(if (prefs.voice) "Voix activée" else "Voix coupée") })
            TextButton(openSettings) { Text("Réglages") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (cards.isEmpty()) Text(
                if (live.phase == Phase.ON) "J'écoute. Le premier résumé arrive à la première vraie pause." else "Pose le téléphone au milieu de la table et appuie sur Écouter.",
                Modifier.align(Alignment.Center).padding(32.dp), color = Muted, fontSize = 20.sp, lineHeight = 28.sp)
            LazyColumn(state = list, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(cards, key = { it.id }) { CardRow(it, it === cards.last(), prefs.showSpanish) }
            }
        }
        Bottom(live, prefs, { start() }, { ListenService.stop(c) })
    }
}

private val clock = SimpleDateFormat("HH:mm", Locale.FRANCE)

@Composable
private fun CardRow(card: Card, latest: Boolean, spanish: Boolean) {
    var open by remember { mutableStateOf(false) }
    val box = if (card.forYou) Modifier.border(2.dp, Lamp, RoundedCornerShape(16.dp)).padding(16.dp) else Modifier
    Column(Modifier.fillMaxWidth().clickable { open = !open }.then(box)) {
        Text(clock.format(Date(card.time)) + if (card.forYou) "  Pour toi" else "", color = if (card.forYou) Lamp else Muted, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text(card.text, fontSize = if (latest) 25.sp else 19.sp, lineHeight = if (latest) 34.sp else 27.sp, color = if (latest) Cream else Cream.copy(alpha = .72f))
        if (open || spanish) { Spacer(Modifier.height(6.dp)); Text(card.spanish, color = Muted, fontSize = 15.sp, lineHeight = 21.sp) }
    }
}

@Composable
private fun Bottom(live: Live, prefs: Prefs, start: () -> Unit, stop: () -> Unit) {
    val on = live.phase == Phase.ON
    Column(Modifier.fillMaxWidth().background(Panel).padding(20.dp)) {
        live.error?.let { Text(it, color = Alert, fontSize = 15.sp); Spacer(Modifier.height(10.dp)) }
        if (live.phase != Phase.OFF) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val w by animateFloatAsState(live.level.coerceIn(0f, 1f), label = "level")
                Box(Modifier.width(56.dp).height(8.dp).clip(CircleShape).background(Line)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(kotlin.math.sqrt(w)).background(if (live.talking) Lamp else Muted))
                }
                Spacer(Modifier.width(12.dp))
                Text(when {
                    !on -> live.loading
                    live.thinking -> "Je résume…"
                    live.words > 0 -> "Je laisse finir · ${live.words} mots en attente"
                    live.talking -> "Quelqu'un parle"
                    else -> "J'écoute"
                }, color = Cream, fontSize = 16.sp)
            }
            if (prefs.showSpanish) {
                Spacer(Modifier.height(6.dp))
                Text(live.heard, color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(live.stats, color = Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(14.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (live.phase == Phase.OFF) Button(start, Modifier.weight(1f).height(60.dp)) { Text("Écouter", fontSize = 19.sp) }
            else {
                OutlinedButton(stop, Modifier.weight(1f).height(60.dp)) { Text("Arrêter", fontSize = 17.sp) }
                Button({ ListenService.summariseNow = true }, Modifier.weight(1.4f).height(60.dp), enabled = on && live.words > 0) { Text("Résumer là", fontSize = 17.sp) }
            }
        }
    }
}

@Composable
private fun SettingsScreen(p: Prefs, close: () -> Unit) {
    val live by ListenService.live.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Title { TextButton(close) { Text("Terminé") } }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head("Longueur des résumés")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail.entries.forEach { d -> FilterChip(p.detail == d, { Settings.update { it.copy(detail = d) } }, { Text(d.label) }) }
            }
            Head("Silence avant de résumer : ${String.format(Locale.FRANCE, "%.1f", p.pauseSec)} s")
            Slider(p.pauseSec, { v -> Settings.update { it.copy(pauseSec = v) } }, valueRange = 0.8f..5f)
            Text("Plus c'est long, plus je laisse les gens finir. S'ils ne s'arrêtent jamais, je résume quand même au bout d'une minute environ.", color = Muted, fontSize = 14.sp)
            Head("Moteur de résumé")
            Engine.entries.forEach { e ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(live.phase == Phase.OFF) { Settings.update { it.copy(engine = e) } }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(p.engine == e, null, Modifier.padding(12.dp), enabled = live.phase == Phase.OFF)
                    Column { Text(e.label, fontSize = 17.sp); Text(e.hint, color = Muted, fontSize = 14.sp) }
                }
            }
            if (live.phase != Phase.OFF) Text("Arrête l'écoute pour changer de moteur.", color = Alert, fontSize = 14.sp)
            if (p.engine == Engine.CLOUD) OutlinedTextField(p.apiKey, { v -> Settings.update { it.copy(apiKey = v.trim()) } }, Modifier.fillMaxWidth(),
                label = { Text("Clé Gemini (aistudio.google.com)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            NameField(p.name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Montrer l'espagnol et les temps", fontWeight = FontWeight.Medium)
                    Text("Utile pour comprendre d'où vient une erreur. Sinon, touche un résumé pour voir l'original.", color = Muted, fontSize = 14.sp)
                }
                Switch(p.showSpanish, { v -> Settings.update { it.copy(showSpanish = v) } })
            }
            TextButton({ ListenService.cards.value = emptyList() }) { Text("Effacer les résumés affichés") }
            Text("Version ${BuildConfig.VERSION_NAME}. Les résumés restent en mémoire et disparaissent à la fermeture.", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Head(t: String) = Text(t, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun NameField(name: String) = OutlinedTextField(name, { v -> Settings.update { it.copy(name = v) } }, Modifier.fillMaxWidth(),
    singleLine = true, label = { Text("Ton prénom") }, supportingText = { Text("Pour repérer quand on te parle.") })
