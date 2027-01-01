package app.sobremesa

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import kotlinx.coroutines.flow.update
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var wav: String? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ListenService.start(this, wav)
        else ListenService.live.value = Live(error = t("Je ne peux pas écouter sans le micro. Autorise-le dans Paramètres > Applications > Sobremesa.", "I cannot listen without the microphone. Allow it in Settings > Apps > Sobremesa.", "No puedo escuchar sin el micrófono. Permítelo en Ajustes > Aplicaciones > Sobremesa."))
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
        i.getStringExtra("direct")?.let { v -> Settings.update { it.copy(direct = v == "on") } }
        i.getStringExtra("pace")?.let { v -> Settings.update { it.copy(pace = Pace.valueOf(v)) } }
        if (i.hasExtra("fake")) ListenService.fake = true
        i.getStringExtra("earUrl")?.let { ListenService.earUrl = it }
        i.getStringExtra("hostUrl")?.let { ListenService.hostUrl = it }
        if (i.hasExtra("gain")) ListenService.mostGain = i.getIntExtra("gain", 1).toFloat()
        i.getStringExtra("earModel")?.let { ListenService.earModel = it }
        i.getStringExtra("engine")?.let { v -> Settings.update { it.copy(engine = Engine.valueOf(v)) } }
        when (i.getStringExtra("do")) {
            "download" -> startForegroundService(Intent(this, DownloadService::class.java))
            "listen" -> startListening()
            "stress" -> ListenService.start(this, stress = 120)
            "stop" -> ListenService.stop(this)
            "now" -> ListenService.summariseNow = true
            "translate" -> ListenService.cards.value.lastOrNull()?.let { Tutor.translate(this, it) }
            // Shows a given summary, to try the screens without the models: --es sum, --es said, --es lines "one|two".
            "card" -> Settings.prefs.value.let { p ->
                val c = Card(System.nanoTime(), System.currentTimeMillis(), i.getStringExtra("sum").orEmpty(), i.hasExtra("called"), i.getStringExtra("said").orEmpty(), p.from, p.to, direct = p.direct)
                ListenService.cards.update { it + c }
                i.getStringExtra("lines")?.let { l -> Tutor.lessons.update { it + (c.id to Lesson(lines = l.split('|'))) } }
                if (p.learn && !p.direct) ListenService.addWords(c.id)
            }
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
    var settings by rememberSaveable { mutableStateOf(false) } // Stays open when the language of the app changes.
    val missing = remember(prefs.engine, dl.running, dl.error) { Models.missing(c, prefs.engine) }
    var notes by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf<Card?>(null) }
    BackHandler(settings) { settings = false }
    Box(Modifier.fillMaxSize()) {
        when {
            settings -> SettingsScreen(prefs) { settings = false }
            missing.isNotEmpty() || dl.running -> SetupScreen(missing.sumOf { it.size }, dl, prefs) { settings = true }
            else -> {
                Box(if (card != null || notes) Modifier.clearAndSetSemantics {} else Modifier) { TableScreen(prefs, start, { settings = true }, { notes = true }) { card = it } }
                // A Surface keeps the touches: nothing underneath may start the microphone.
                card?.let { open ->
                    // A live sentence may get its translation, or join its neighbours, while it is open.
                    val all by ListenService.cards.collectAsState()
                    Surface(color = Tone.Azul) { PhraseScreen(all.find { it.id == open.id } ?: open.copy(waiting = false)) { card = null } }
                }
                if (notes) Surface(color = Tone.Azul) { CarnetScreen { notes = false } }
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

private fun go(bytes: Long) = String.format(t("%.1f Go", "%.1f GB", "%.1f GB"), bytes / 1e9)

@Composable
private fun SetupScreen(bytes: Long, dl: Download, prefs: Prefs, openSettings: () -> Unit) {
    val c = LocalContext.current
    val metered = remember { c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).statusBarsPadding().verticalScroll(rememberScrollState())) {
            Title("Sobremesa") { TextButton(openSettings) { Text(t("Réglages", "Settings", "Ajustes")) } }
            Column(Modifier.padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(20.dp))
                Text(t("Ils parlent ${prefs.from.prompt}. Tu lis l'essentiel en ${prefs.to.prompt}.", "They speak ${prefs.from.label}. You read the gist in ${prefs.to.label}.", "Ellos hablan ${prefs.from.label.lowercase()}. Tú lees lo esencial en ${prefs.to.label.lowercase()}."), fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Text(if (prefs.engine == Engine.CLOUD) t("Avec le moteur Internet, le son et le texte partent sur Internet.", "With the Internet engine, the sound and the text go over the Internet.", "Con el motor de Internet, el sonido y el texto van por Internet.")
                    else t("Tu télécharges tout une seule fois. Ensuite, ça marche sans Internet et rien ne sort du téléphone.", "You download everything once. After that it works offline and nothing leaves the phone.", "Lo descargas todo una sola vez. Después funciona sin Internet y nada sale del móvil."),
                    color = Tone.Sky, fontSize = 17.sp, lineHeight = 25.sp)
                Spacer(Modifier.height(24.dp))
                NameField(prefs.name)
                if (prefs.engine != Engine.CLOUD && remember { Models.tooSmall(c) }) { Spacer(Modifier.height(12.dp)); Text(t("Ce téléphone a moins de 8 Go de mémoire : les résumés risquent d'être très lents ou de s'arrêter.", "This phone has less than 8 GB of memory: summaries may be very slow, or stop.", "Este móvil tiene menos de 8 GB de memoria: los resúmenes pueden ir muy lentos o pararse."), color = Tone.Tomato) }
                dl.error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = Tone.Tomato) }
                if (metered && !dl.running) { Spacer(Modifier.height(12.dp)); Text(t("Tu es sur le réseau mobile. Passe en Wi-Fi si ton forfait est limité.", "You are on mobile data. Switch to Wi-Fi if your plan is limited.", "Estás usando datos móviles. Cambia a Wi-Fi si tu tarifa es limitada."), color = Tone.Tomato) }
                Spacer(Modifier.height(20.dp))
            }
        }
        Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Plate(if (dl.running) dl.done.toFloat() / dl.total else 0f, 0f, dl.checking, 190.dp,
                label = if (dl.running) "${(100 * dl.done / dl.total)} %" else null)
            Spacer(Modifier.height(10.dp))
            if (dl.running) Text(if (dl.checking) t("Je vérifie le fichier", "Checking the file", "Comprobando el archivo") else t("${go(dl.done)} sur ${go(dl.total)}. Tu peux éteindre l'écran.", "${go(dl.done)} of ${go(dl.total)}. You can turn the screen off.", "${go(dl.done)} de ${go(dl.total)}. Puedes apagar la pantalla."), Modifier.height(60.dp).wrapContentHeight(), fontSize = 16.sp)
            else Button({
                (c as? android.app.Activity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
                c.startForegroundService(Intent(c, DownloadService::class.java))
            }, Modifier.fillMaxWidth().height(60.dp)) {
                Text(t("Télécharger ${go(bytes)}", "Download ${go(bytes)}", "Descargar ${go(bytes)}"), fontSize = 19.sp, fontWeight = FontWeight.Bold)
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
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { moving -> if (!moving) following = !list.canScrollForward } }
    val saying = live.saying
    LaunchedEffect(cards, saying, live.phase) { if ((newest != null || saying.isNotEmpty()) && following && !list.isScrollInProgress) { list.scrollToItem(cards.size - if (saying.isEmpty()) 1 else 0, 100_000); following = true } }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Title("Sobremesa") {
                TextButton(openNotes) { Text(t("Carnet", "Notebook", "Cuaderno")) }
                TextButton(openSettings) { Text(t("Réglages", "Settings", "Ajustes")) }
            }
            Modes(prefs)
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(prefs.voice, { Settings.update { it.copy(voice = !it.voice) } }, { Text(if (prefs.voice) t("Voix activée", "Voice on", "Voz activada") else t("Voix coupée", "Voice off", "Voz apagada")) })
                if (prefs.hasWords && !prefs.direct) FilterChip(prefs.learn, {
                    Settings.update { it.copy(learn = !it.learn) }
                    if (Settings.prefs.value.learn) cards.lastOrNull { !it.direct }?.let { ListenService.addWords(it.id) }
                }, { Text(t("J'apprends", "Learn", "Aprendo")) })
            }
            if (cards.isEmpty() && saying.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.BottomStart) {
                Text(when (live.phase) {
                    Phase.ON -> if (prefs.direct) t("Laisse-les parler. Je traduis chaque phrase.", "Let them talk. I translate every sentence.", "Déjalos hablar. Traduzco cada frase.") else t("Laisse-les parler. Je résume au fur et à mesure.", "Let them talk. I sum up as they go.", "Déjalos hablar. Resumo sobre la marcha.")
                    Phase.LOADING, Phase.STOPPING -> t("Je mets la table.", "Setting the table.", "Estoy poniendo la mesa.")
                    Phase.OFF -> t("Pose le téléphone au milieu de la table.", "Put the phone in the middle of the table.", "Pon el móvil en el centro de la mesa.")
                }, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
            } else Box(Modifier.fillMaxSize()) {
              LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.Bottom)) {
                items(cards, key = { it.id }) { if (it.direct) LineRow(it, it === cards.last()) { openCard(it) } else CardRow(it, it === cards.last(), prefs, { word = it }) { openCard(it) } }
                if (saying.isNotEmpty()) item(key = "saying") { Text(saying.trimEnd('.', '…') + "…", color = Tone.Sky, fontSize = 18.sp, lineHeight = 25.sp) }
              }
              if (!following) Button({ scope.launch { list.animateScrollToItem(maxOf(0, cards.size - if (saying.isEmpty()) 1 else 0)); following = true } }, Modifier.align(Alignment.BottomCenter).padding(12.dp)) { Text(if (prefs.direct) t("Revenir au direct", "Back to live", "Volver al directo") else t("Voir le dernier résumé", "See the latest summary", "Ver el último resumen")) }
            }
        }
        Bottom(live, prefs, start) { ListenService.stop(c) }
    }
    word?.let { WordSheet(it, speaker, live.phase != Phase.OFF && !Voice.headphones(c)) { word = null } }
}

private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())

@Composable
private fun CardRow(card: Card, latest: Boolean, prefs: Prefs, openWord: (String) -> Unit, open: () -> Unit) {
    val box = if (card.forYou) Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 4.dp)).background(Tone.Lemon) else Modifier
    val ink = if (card.forYou) Tone.Noche else Tone.Porcelain
    val soft = if (card.forYou) Tone.Noche.copy(alpha = .75f) else Tone.Sky
    Column(Modifier.fillMaxWidth().then(box).clickable(onClickLabel = t("Voir ce qu'ils ont dit", "See what they said", "Ver lo que han dicho"), onClick = open).then(if (card.forYou) Modifier.padding(20.dp) else Modifier)) {
        Text(if (card.forYou) t("On te parle, ${clock.format(Date(card.time))}", "For you, ${clock.format(Date(card.time))}", "Te hablan a ti, ${clock.format(Date(card.time))}") else clock.format(Date(card.time)), color = soft, fontSize = 15.sp)
        Spacer(Modifier.height(2.dp))
        Text(card.text, fontSize = if (latest) 28.sp else 20.sp, lineHeight = if (latest) 35.sp else 27.sp,
            fontWeight = if (latest) FontWeight.Medium else FontWeight.Normal, color = if (latest || card.forYou) ink else ink.copy(alpha = .8f))
        if (prefs.learn && card.words.isNotEmpty()) Words(card.words, ink, soft, openWord)
        if (prefs.showSpanish) { Spacer(Modifier.height(8.dp)); Text(card.original, color = soft, fontSize = 16.sp, lineHeight = 22.sp) }
    }
}

/** Sum up at the pauses, or translate every sentence as it comes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modes(prefs: Prefs) = SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
    listOf(t("Résumé", "Summary", "Resumen") to false, t("Direct", "Live", "Directo") to true).forEachIndexed { i, (label, direct) ->
        SegmentedButton(prefs.direct == direct, { Settings.update { it.copy(direct = direct) } }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
            colors = SegmentedButtonDefaults.colors(activeContainerColor = Tone.Porcelain, activeContentColor = Tone.Noche, inactiveContainerColor = Tone.Azul, inactiveContentColor = Tone.Porcelain)) {
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Live mode: what they said, and what it means as soon as it is known. */
@Composable
private fun LineRow(card: Card, latest: Boolean, open: () -> Unit) {
    val box = if (card.forYou) Modifier.clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 4.dp)).background(Tone.Lemon) else Modifier
    val ink = if (card.forYou) Tone.Noche else Tone.Porcelain
    Column(Modifier.fillMaxWidth().then(box).clickable(onClickLabel = t("Voir la phrase et ses mots", "See the sentence and its words", "Ver la frase y sus palabras"), onClick = open).then(if (card.forYou) Modifier.padding(16.dp) else Modifier)) {
        Text(card.original, color = if (card.forYou) Tone.Noche.copy(alpha = .75f) else Tone.Sky, fontSize = 16.sp, lineHeight = 22.sp)
        when {
            card.text.isNotEmpty() -> Text(card.text, color = ink, fontSize = if (latest) 26.sp else 22.sp, lineHeight = if (latest) 33.sp else 29.sp, fontWeight = FontWeight.Medium)
            card.waiting -> Text("…", color = ink, fontSize = 26.sp, lineHeight = 33.sp)
            else -> Text(t("Pas traduit. Touche pour réessayer.", "Not translated. Tap to try again.", "Sin traducir. Toca para reintentar."), color = if (card.forYou) Tone.Noche else Tone.Tomato, fontSize = 16.sp, lineHeight = 22.sp)
        }
    }
}

@Composable
private fun Bottom(live: Live, prefs: Prefs, start: () -> Unit, stop: () -> Unit) {
    val on = live.phase == Phase.ON
    Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        (if (live.silenced) t("Une autre application utilise le micro. Je reprends dès qu'elle le libère.", "Another app is using the microphone. I will continue as soon as it is free.", "Otra aplicación está usando el micrófono. Sigo en cuanto lo suelte.") else live.error)?.let { Text(it, Modifier.background(Tone.Noche, RoundedCornerShape(12.dp)).padding(10.dp), color = Tone.Tomato, fontSize = 16.sp); Spacer(Modifier.height(8.dp)) }
        if (live.phase == Phase.OFF) { Languages(prefs); Spacer(Modifier.height(10.dp)) }
        if (live.phase == Phase.OFF) Plate(0f, 0f, false, 200.dp, label = t("Écouter", "Listen", "Escuchar"), onClick = start)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Side(if (live.phase == Phase.STOPPING) t("Quitter", "Quit", "Salir") else t("Arrêter", "Stop", "Parar"), true, stop)
            Plate(if (live.thinking) 1f else if (prefs.direct) 0f else live.words / 80f, live.level, live.thinking || !on, 150.dp)
            if (prefs.direct) Spacer(Modifier.width(98.dp)) else Side(t("Résumer là", "Sum up now", "Resumir ya"), on && live.words > 0 && !live.thinking) { ListenService.summariseNow = true }
        }
        Text(when {
            live.phase == Phase.OFF -> if (prefs.voice) t("Branche tes écouteurs pour entendre la voix", "Plug in your earphones to hear the voice", "Conecta los auriculares para oír la voz") else t("Touche l'assiette pour commencer", "Tap the plate to start", "Toca el plato para empezar")
            live.phase == Phase.STOPPING -> if (prefs.direct) t("Je termine", "Finishing", "Estoy terminando") else t("Je termine le dernier résumé", "Finishing the last summary", "Estoy terminando el último resumen")
            !on -> live.loading
            live.notice.isNotEmpty() -> live.notice
            live.thinking -> t("Je résume, et j'écoute toujours", "Summing up, and still listening", "Resumo y sigo escuchando")
            live.words > 0 && !prefs.direct && prefs.engine != Engine.CLOUD -> t("Je les laisse finir", "Letting them finish", "Los dejo terminar")
            live.talking -> t("Ça parle", "They are talking", "Están hablando")
            else -> t("J'écoute", "Listening", "Escuchando")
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
        Title(t("Réglages", "Settings", "Ajustes")) { TextButton(close) { Text(t("Terminé", "Done", "Listo")) } }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val c = LocalContext.current
            Head(t("Langue de l'application", "Language of the app", "Idioma de la aplicación"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val now = AppLang.now(c)
                AppLang.entries.forEach { l -> FilterChip(l == now, { AppLang.choose(c, l) }, { Text(l.label) }) }
            }
            Head(t("Longueur des résumés", "Length of the summaries", "Longitud de los resúmenes"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail.entries.forEach { d -> FilterChip(p.detail == d, { Settings.update { it.copy(detail = d) } }, { Text(d.label) }) }
            }
            Head(t("Rythme des résumés", "Pace of the summaries", "Ritmo de los resúmenes"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pace.entries.forEach { r -> FilterChip(p.pace == r, { Settings.update { it.copy(pace = r) } }, { Text(r.label) }) }
            }
            Text(p.pace.hint(p.engine), color = Tone.Sky, fontSize = 14.sp)
            Head(t("Moteur de résumé", "Summary engine", "Motor de resumen"))
            val roomy = remember { Models.fitsPrecise(c) }
            Engine.entries.forEach { e ->
                val can = live.phase == Phase.OFF && (e != Engine.PRECISE || roomy)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(can) { Settings.update { it.copy(engine = e) } }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(p.engine == e, null, Modifier.padding(12.dp), enabled = can)
                    Column { Text(e.label, fontSize = 17.sp); Text(if (e == Engine.PRECISE && !roomy) t("Ce téléphone n'a pas assez de mémoire. Il en faut 12 Go.", "This phone does not have enough memory. It takes 12 GB.", "Este móvil no tiene memoria suficiente. Hacen falta 12 GB.") else e.hint, color = Tone.Sky, fontSize = 14.sp) }
                }
            }
            if (live.phase != Phase.OFF) Text(t("Arrête l'écoute pour changer de moteur.", "Stop listening to change the engine.", "Para la escucha para cambiar de motor."), color = Tone.Tomato, fontSize = 14.sp)
            if (p.engine == Engine.CLOUD) OnlineKeys(p, live.phase == Phase.OFF)
            NameField(p.name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Montrer l'original et les temps", "Show the original and the timings", "Mostrar el original y los tiempos"), fontWeight = FontWeight.Medium)
                    Text(t("Utile pour comprendre d'où vient une erreur. Sinon, touche un résumé pour voir chaque phrase.", "Useful to see where a mistake comes from. Otherwise, tap a summary to see every sentence.", "Útil para saber de dónde viene un error. Si no, toca un resumen para ver cada frase."), color = Tone.Sky, fontSize = 14.sp)
                }
                Switch(p.showSpanish, { v -> Settings.update { it.copy(showSpanish = v) } })
            }
            TextButton({ ListenService.cards.value = emptyList() }) { Text(t("Effacer les résumés affichés", "Clear the summaries on screen", "Borrar los resúmenes de la pantalla")) }
            Text(t("Version ${BuildConfig.VERSION_NAME}. Les conversations ne sont pas enregistrées : elles s'effacent quand l'application se ferme. Seuls ton carnet et la liste des mots déjà montrés restent sur le téléphone.\nDictionnaire : Wiktionnaire et UniMorph, licence CC BY-SA.", "Version ${BuildConfig.VERSION_NAME}. Conversations are not saved: they disappear when the app closes. Only your notebook and the list of words already shown stay on the phone.\nDictionary: Wiktionary and UniMorph, CC BY-SA licence.", "Versión ${BuildConfig.VERSION_NAME}. Las conversaciones no se guardan: desaparecen al cerrar la aplicación. Solo tu cuaderno y la lista de palabras ya mostradas se quedan en el móvil.\nDiccionario: Wikcionario y UniMorph, licencia CC BY-SA."), color = Tone.Sky, fontSize = 13.sp)
        }
    }
}

/** One key to recognise the speech, one to write; both can be tried here, before the meal. */
@Composable
private fun OnlineKeys(p: Prefs, idle: Boolean) {
    val scope = rememberCoroutineScope()
    var result by remember(p.earKey, p.host, p.keys) { mutableStateOf<List<Pair<Boolean, String>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    Head(t("Reconnaître la parole", "Recognising the speech", "Reconocer el habla"))
    KeyField("AssemblyAI", "assemblyai.com/dashboard", p.earKey, idle) { v -> Settings.update { it.copy(earKey = v) } }
    Text(t("Avec un compte gratuit, AssemblyAI peut garder le son pour entraîner ses modèles. Un compte payant permet de le refuser.", "With a free account, AssemblyAI may use the sound to train its models. A paid account lets you refuse.", "Con una cuenta gratuita, AssemblyAI puede usar el sonido para entrenar sus modelos. Una cuenta de pago permite negarse."), color = Tone.Sky, fontSize = 14.sp)
    Head(t("Écrire les résumés", "Writing the summaries", "Escribir los resúmenes"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Host.entries.forEach { h -> FilterChip(p.host == h, { Settings.update { it.copy(host = h) } }, { Text(h.label) }) }
    }
    if (p.host == Host.CLOUDFLARE) OutlinedTextField(p.account, { v -> Settings.update { it.copy(account = v.filter { c -> c.isLetterOrDigit() }) } }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("Account ID de Cloudflare", "Cloudflare Account ID", "Account ID de Cloudflare")) }, supportingText = { Text(t("Sur la même page que la clé.", "On the same page as the key.", "En la misma página que la clave.")) })
    KeyField(p.host.label, p.host.site, p.keys[p.host].orEmpty(), true) { v -> Settings.update { it.copy(keys = if (v.isEmpty()) it.keys - it.host else it.keys + (it.host to v)) } }
    Text(t("Si tu donnes la clé de plusieurs services, un autre prend le relais quand la limite gratuite du premier est atteinte.", "If you give the key of several services, another one takes over when the free limit of the first is reached.", "Si das la clave de varios servicios, otro toma el relevo cuando se alcanza el límite gratuito del primero."), color = Tone.Sky, fontSize = 14.sp)
    Button({
        busy = true
        scope.launch { result = withContext(Dispatchers.IO) { checkKeys(Settings.prefs.value) }; busy = false }
    }, enabled = !busy && idle && (p.earKey.isNotEmpty() || Host.entries.any(p::has))) { Text(if (busy) t("J'essaie", "Trying", "Probando") else t("Essayer mes clés", "Try my keys", "Probar mis claves")) }
    result?.forEach { (ok, text) -> Text(text, color = if (ok) Tone.Lemon else Tone.Tomato, fontSize = 16.sp) }
}

@Composable
private fun KeyField(who: String, site: String, value: String, enabled: Boolean, change: (String) -> Unit) = OutlinedTextField(value, { change(Net.key(it)) }, Modifier.fillMaxWidth(), enabled = enabled,
    label = { Text(t("Clé $who", "$who key", "Clave de $who")) }, supportingText = { Text(t("À créer sur $site", "Create it on $site", "Créala en $site")) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))

@Composable
private fun Head(t: String) = Text(t, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun NameField(name: String) = OutlinedTextField(name, { v -> Settings.update { it.copy(name = v) } }, Modifier.fillMaxWidth(),
    singleLine = true, label = { Text(t("Ton prénom", "Your first name", "Tu nombre")) }, supportingText = { Text(t("Pour repérer quand on te parle.", "To notice when people talk to you.", "Para notar cuándo te hablan a ti.")) })
