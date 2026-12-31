package app.sobremesa

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var wav: String? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ListenService.start(this, wav)
        else ListenService.live.value = Live(error = "Je ne peux pas écouter sans le micro. Autorise-le dans Paramètres > Applications > Sobremesa.")
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT).let { enableEdgeToEdge(it, it) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (BuildConfig.DEBUG) { setShowWhenLocked(true) }
        debugCommands(intent)
        setContent {
            val base = Typography()
            MaterialTheme(
                darkColorScheme(primary = Tone.Lemon, onPrimary = Tone.Noche, background = Tone.Azul, onBackground = Tone.Porcelain,
                    surface = Tone.Azul, onSurface = Tone.Porcelain, onSurfaceVariant = Tone.Sky, outline = Tone.Sky.copy(alpha = .5f), outlineVariant = Tone.Sky.copy(alpha = .3f),
                    surfaceContainerHighest = Tone.Noche, secondaryContainer = Tone.Lemon, onSecondaryContainer = Tone.Noche),
                typography = Typography(bodyLarge = base.bodyLarge.copy(fontFamily = Bricolage), bodyMedium = base.bodyMedium.copy(fontFamily = Bricolage),
                    bodySmall = base.bodySmall.copy(fontFamily = Bricolage), labelLarge = base.labelLarge.copy(fontFamily = Bricolage, fontWeight = FontWeight.Medium)),
            ) { Surface(Modifier.fillMaxSize(), color = Tone.Azul) { Root(::startListening) } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); debugCommands(intent) }

    private fun debugCommands(i: Intent) {
        if (!BuildConfig.DEBUG) return
        wav = i.getStringExtra("wav")
        i.getStringExtra("voice")?.let { v -> Settings.update { it.copy(voice = v == "on") }; Voice.testOnSpeaker = true }
        i.getStringExtra("name")?.let { v -> Settings.update { it.copy(name = v) } }
        i.getStringExtra("from")?.let { v -> Settings.update { it.copy(from = Lang.valueOf(v)) } }
        i.getStringExtra("to")?.let { v -> Settings.update { it.copy(to = Lang.valueOf(v)) } }
        i.getStringExtra("learn")?.let { v -> Settings.update { it.copy(learn = v == "on") } }
        i.getStringExtra("engine")?.let { v -> Settings.update { it.copy(engine = Engine.valueOf(v)) } }
        when (i.getStringExtra("do")) {
            "download" -> startForegroundService(Intent(this, DownloadService::class.java))
            "listen" -> startListening()
            "stress" -> ListenService.start(this, stress = 120)
            "stop" -> ListenService.stop(this)
            "now" -> ListenService.summariseNow = true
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
    var notes by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf<Card?>(null) }
    BackHandler(settings) { settings = false }
    Box(Modifier.fillMaxSize()) {
        when {
            settings -> SettingsScreen(prefs) { settings = false }
            missing.isNotEmpty() || dl.running -> SetupScreen(missing.sumOf { it.size }, dl, prefs) { settings = true }
            else -> {
                TableScreen(prefs, start, { settings = true }, { notes = true }) { card = it }
                card?.let { PhraseScreen(it) { card = null } }
                if (notes) CarnetScreen { notes = false }
            }
        }
    }
}

@Composable
private fun Title(name: String, right: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, modifier = Modifier.weight(1f))
    right()
}

private fun go(bytes: Long) = String.format(Locale.FRANCE, "%.1f Go", bytes / 1e9)

@Composable
private fun SetupScreen(bytes: Long, dl: Download, prefs: Prefs, openSettings: () -> Unit) {
    val c = LocalContext.current
    val metered = remember { c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).statusBarsPadding().verticalScroll(rememberScrollState())) {
            Title("Sobremesa") { TextButton(openSettings) { Text("Réglages") } }
            Column(Modifier.padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(20.dp))
                Text("Ils parlent ${prefs.from.prompt}. Tu lis l'essentiel en ${prefs.to.prompt}.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Text(if (prefs.engine == Engine.CLOUD) "Avec le moteur Internet, le son reste sur le téléphone et le texte entendu part chez Google."
                    else "Tu télécharges tout une seule fois. Ensuite, ça marche sans Internet et rien ne sort du téléphone.",
                    color = Tone.Sky, fontSize = 17.sp, lineHeight = 25.sp)
                Spacer(Modifier.height(24.dp))
                NameField(prefs.name)
                dl.error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = Tone.Tomato) }
                if (metered && !dl.running) { Spacer(Modifier.height(12.dp)); Text("Tu es sur le réseau mobile. Passe en Wi-Fi si ton forfait est limité.", color = Tone.Tomato) }
                Spacer(Modifier.height(20.dp))
            }
        }
        Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Plate(if (dl.running) dl.done.toFloat() / dl.total else 0f, 0f, dl.checking, 190.dp,
                label = if (dl.running) "${(100 * dl.done / dl.total)} %" else null)
            Spacer(Modifier.height(10.dp))
            if (dl.running) Text(if (dl.checking) "Je vérifie le fichier" else "${go(dl.done)} sur ${go(dl.total)}. Tu peux éteindre l'écran.", Modifier.height(60.dp).wrapContentHeight(), fontSize = 16.sp)
            else Button({
                (c as? android.app.Activity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
                c.startForegroundService(Intent(c, DownloadService::class.java))
            }, Modifier.fillMaxWidth().height(60.dp)) {
                Text("Télécharger ${go(bytes)}", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TableScreen(prefs: Prefs, start: () -> Unit, openSettings: () -> Unit, openNotes: () -> Unit, openCard: (Card) -> Unit) {
    val c = LocalContext.current
    val live by ListenService.live.collectAsState()
    val cards by ListenService.cards.collectAsState()
    val list = rememberLazyListState()
    var word by remember { mutableStateOf<String?>(null) }
    val speaker = rememberSpeaker()
    // Follow the newest summary, unless the reader has scrolled back to an older one.
    val scope = rememberCoroutineScope()
    var following by remember { mutableStateOf(true) }
    val newest = cards.lastOrNull()?.id
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (moving, more) -> if (!moving) following = !more } }
    LaunchedEffect(newest, cards.lastOrNull()?.words?.size) { if (newest != null && following) { list.scrollToItem(cards.size - 1, 100_000); following = true } }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Title("Sobremesa") {
                TextButton(openNotes) { Text("Carnet") }
                TextButton(openSettings) { Text("Réglages") }
            }
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(prefs.voice, { Settings.update { it.copy(voice = !it.voice) } }, { Text(if (prefs.voice) "Voix activée" else "Voix coupée") })
                if (prefs.hasWords) FilterChip(prefs.learn, {
                    Settings.update { it.copy(learn = !it.learn) }
                    if (Settings.prefs.value.learn) cards.takeLast(1).forEach { ListenService.addWords(it.id) }
                }, { Text("J'apprends") })
            }
            if (cards.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.BottomStart) {
                Text(when (live.phase) {
                    Phase.ON -> "Laisse-les parler. Je résume à la première vraie pause."
                    Phase.LOADING, Phase.STOPPING -> "Je mets la table."
                    Phase.OFF -> "Pose le téléphone au milieu de la table."
                }, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
            } else Box(Modifier.fillMaxSize()) {
              LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.Bottom)) {
                items(cards, key = { it.id }) { CardRow(it, it === cards.last(), prefs, { word = it }) { openCard(it) } }
              }
              if (!following) Button({ scope.launch { list.animateScrollToItem(cards.size - 1); following = true } }, Modifier.align(Alignment.BottomCenter).padding(12.dp)) { Text("Voir le dernier résumé") }
            }
        }
        Bottom(live, prefs, start) { ListenService.stop(c) }
    }
    word?.let { WordSheet(it, speaker, live.phase != Phase.OFF && !Voice.headphones(c)) { word = null } }
}

private val clock = SimpleDateFormat("HH:mm", Locale.FRANCE)

@Composable
private fun CardRow(card: Card, latest: Boolean, prefs: Prefs, openWord: (String) -> Unit, open: () -> Unit) {
    val box = if (card.forYou) Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 4.dp)).background(Tone.Lemon) else Modifier
    val ink = if (card.forYou) Tone.Noche else Tone.Porcelain
    val soft = if (card.forYou) Tone.Noche.copy(alpha = .75f) else Tone.Sky
    Column(Modifier.fillMaxWidth().then(box).clickable(onClickLabel = "Voir ce qu'ils ont dit", onClick = open).then(if (card.forYou) Modifier.padding(20.dp) else Modifier)) {
        Text(if (card.forYou) "On te parle, ${clock.format(Date(card.time))}" else clock.format(Date(card.time)), color = soft, fontSize = 15.sp)
        Spacer(Modifier.height(2.dp))
        Text(card.text, fontSize = if (latest) 28.sp else 20.sp, lineHeight = if (latest) 35.sp else 27.sp,
            fontWeight = if (latest) FontWeight.Medium else FontWeight.Normal, color = if (latest || card.forYou) ink else ink.copy(alpha = .8f))
        if (prefs.learn && card.words.isNotEmpty()) Words(card.words, ink, soft, openWord)
        if (prefs.showSpanish) { Spacer(Modifier.height(8.dp)); Text(card.original, color = soft, fontSize = 16.sp, lineHeight = 22.sp) }
    }
}

@Composable
private fun Bottom(live: Live, prefs: Prefs, start: () -> Unit, stop: () -> Unit) {
    val on = live.phase == Phase.ON
    Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        live.error?.let { Text(it, Modifier.background(Tone.Noche, RoundedCornerShape(12.dp)).padding(10.dp), color = Tone.Tomato, fontSize = 16.sp); Spacer(Modifier.height(8.dp)) }
        if (live.phase == Phase.OFF) { Languages(prefs); Spacer(Modifier.height(10.dp)) }
        if (live.phase == Phase.OFF) Plate(0f, 0f, false, 200.dp, label = "Écouter", onClick = start)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Side(if (live.phase == Phase.STOPPING) "Quitter" else "Arrêter", true, stop)
            Plate(if (live.thinking) 1f else live.words / 80f, live.level, live.thinking || !on, 150.dp)
            Side("Résumer là", on && live.words > 0 && !live.thinking) { ListenService.summariseNow = true }
        }
        Text(when {
            live.phase == Phase.OFF -> if (prefs.voice) "Branche tes écouteurs pour entendre la voix" else "Touche l'assiette pour commencer"
            live.phase == Phase.STOPPING -> "Je termine le dernier résumé"
            !on -> live.loading
            live.notice.isNotEmpty() -> live.notice
            live.thinking -> "Je résume"
            live.words > 0 -> "Je les laisse finir"
            live.talking -> "Ça parle"
            else -> "J'écoute"
        }, Modifier.background(Tone.Noche.copy(alpha = .7f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 2.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium)
        if (prefs.showSpanish && on) {
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth().background(Tone.Noche, RoundedCornerShape(12.dp)).padding(10.dp)) {
                Text(live.heard, color = Tone.Sky, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(live.stats, color = Tone.Sky, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Side(label: String, enabled: Boolean, onClick: () -> Unit) = Button(onClick, Modifier.width(98.dp).height(64.dp), enabled = enabled,
    shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(6.dp),
    colors = ButtonDefaults.buttonColors(Tone.Azul, Tone.Porcelain, Tone.Noche, Tone.Sky.copy(alpha = .5f))) {
    Text(label, fontSize = 16.sp, lineHeight = 19.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun SettingsScreen(p: Prefs, close: () -> Unit) {
    val live by ListenService.live.collectAsState()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Title("Réglages") { TextButton(close) { Text("Terminé") } }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head("Longueur des résumés")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail.entries.forEach { d -> FilterChip(p.detail == d, { Settings.update { it.copy(detail = d) } }, { Text(d.label) }) }
            }
            Head("Silence avant de résumer : ${String.format(Locale.FRANCE, "%.1f", p.pauseSec)} s")
            Slider(p.pauseSec, { v -> Settings.update { it.copy(pauseSec = v) } }, valueRange = 0.8f..5f)
            Text("Plus c'est long, plus je laisse les gens finir. S'ils ne s'arrêtent jamais, je résume quand même au bout de ${(65 * (p.pauseSec / 1.8f).coerceIn(.6f, 2.5f)).toInt()} secondes au plus tard.", color = Tone.Sky, fontSize = 14.sp)
            Head("Moteur de résumé")
            val c = LocalContext.current
            val roomy = remember { Models.fitsPrecise(c) }
            Engine.entries.forEach { e ->
                val can = live.phase == Phase.OFF && (e != Engine.PRECISE || roomy)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(can) { Settings.update { it.copy(engine = e) } }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(p.engine == e, null, Modifier.padding(12.dp), enabled = can)
                    Column { Text(e.label, fontSize = 17.sp); Text(if (e == Engine.PRECISE && !roomy) "Ce téléphone n'a pas assez de mémoire. Il en faut 12 Go." else e.hint, color = Tone.Sky, fontSize = 14.sp) }
                }
            }
            if (live.phase != Phase.OFF) Text("Arrête l'écoute pour changer de moteur.", color = Tone.Tomato, fontSize = 14.sp)
            if (p.engine == Engine.CLOUD) OutlinedTextField(p.apiKey, { v -> Settings.update { it.copy(apiKey = v.trim()) } }, Modifier.fillMaxWidth(),
                label = { Text("Clé Gemini (aistudio.google.com)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            NameField(p.name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Montrer l'original et les temps", fontWeight = FontWeight.Medium)
                    Text("Utile pour comprendre d'où vient une erreur. Sinon, touche un résumé pour voir chaque phrase.", color = Tone.Sky, fontSize = 14.sp)
                }
                Switch(p.showSpanish, { v -> Settings.update { it.copy(showSpanish = v) } })
            }
            TextButton({ ListenService.cards.value = emptyList() }) { Text("Effacer les résumés affichés") }
            Text("Version ${BuildConfig.VERSION_NAME}. Les conversations ne sont pas enregistrées : elles s'effacent quand l'application se ferme. Seuls ton carnet et la liste des mots déjà montrés restent sur le téléphone.\nDictionnaire : Wiktionnaire et UniMorph, licence CC BY-SA.", color = Tone.Sky, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Head(t: String) = Text(t, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun NameField(name: String) = OutlinedTextField(name, { v -> Settings.update { it.copy(name = v) } }, Modifier.fillMaxWidth(),
    singleLine = true, label = { Text("Ton prénom") }, supportingText = { Text("Pour repérer quand on te parle.") })
