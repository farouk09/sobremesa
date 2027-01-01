package app.sobremesa

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun rememberSpeaker(): Speaker {
    val c = LocalContext.current
    val s = remember { Speaker(c.applicationContext) }
    DisposableEffect(Unit) { onDispose { s.close() } }
    return s
}

@Composable
private fun kept(id: String): Boolean { val notes by Carnet.notes.collectAsState(); return notes.any { it.id == id } }

/** The words offered under a summary: what they said, what it means, and one tap to keep it. */
@Composable
fun Words(words: List<Found>, ink: Color, soft: Color, open: (String) -> Unit) = Column(Modifier.padding(top = 10.dp)) {
    words.forEach { f ->
        val note = Carnet.of(f.word)
        val has = kept(note.id)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { open(f.form) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(f.word.withArticle, color = ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(f.word.fr + if (f.form == f.word.lemma) "" else t(". Ils ont dit « ${f.form} ».", ". They said \"${f.form}\".", ". Han dicho «${f.form}»."), color = soft, fontSize = 16.sp, lineHeight = 20.sp)
            }
            TextButton({ Carnet.toggle(note) }, colors = ButtonDefaults.textButtonColors(contentColor = ink)) { Text(if (has) t("Gardé", "Kept", "Guardada") else t("Garder", "Keep", "Guardar"), fontWeight = FontWeight.Bold, textDecoration = if (has) null else TextDecoration.Underline) }
        }
    }
}

@Composable
private fun Top(title: String, close: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, modifier = Modifier.weight(1f))
    TextButton(close) { Text(t("Fermer", "Close", "Cerrar")) }
}

/** One summary taken apart: every sentence they said, with its meaning, its sound and its words. */
@Composable
fun PhraseScreen(card: Card, close: () -> Unit) {
    val c = LocalContext.current
    val lessons by Tutor.lessons.collectAsState()
    val live by ListenService.live.collectAsState()
    val prefs by Settings.prefs.collectAsState()
    // A live card already translated stays in one piece, so that nothing sits under the wrong sentence.
    val whole = card.direct && card.text.isNotEmpty() && !card.waiting && card.id !in lessons
    val said = remember(card.id, card.original, whole) { if (whole) listOf(card.original) else Prompt.sentences(card.original) }
    val lesson = lessons[card.id] ?: if (whole) Lesson(lines = listOf(card.text), cloud = prefs.engine == Engine.CLOUD) else Lesson()
    val words = card.from == Lang.ES && card.to == Lang.FR
    var word by remember { mutableStateOf<String?>(null) }
    val speaker = rememberSpeaker()
    val muted = live.phase != Phase.OFF && !Voice.headphones(c)
    BackHandler { close() }
    Column(Modifier.fillMaxSize().background(Tone.Azul)) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Top(t("Ce qu'ils ont dit", "What they said", "Lo que han dicho"), close)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    if (card.text.isNotEmpty() && lesson.lines.singleOrNull() != card.text) { Text(card.text, color = Tone.Sky, fontSize = 18.sp, lineHeight = 25.sp); Spacer(Modifier.height(10.dp)) }
                    if (words) { Text(t("Touche un mot pour voir son sens et sa conjugaison.", "Tap a word to see its meaning and its conjugation.", "Toca una palabra para ver su significado y su conjugación."), color = Tone.Lemon, fontSize = 15.sp) }
                    if (muted) { Spacer(Modifier.height(6.dp)); Text(t("Pour écouter une phrase pendant que je suis à table, branche tes écouteurs.", "To play a sentence while I am listening, plug in your earphones.", "Para oír una frase mientras escucho la mesa, conecta los auriculares."), color = Tone.Tomato, fontSize = 15.sp) }
                }
                itemsIndexed(said) { i, s ->
                    val fr = lesson.lines.getOrNull(i)
                    Column {
                        Text(if (words) linked(s) { word = it } else buildAnnotatedString { append(s) }, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium)
                        if (fr != null) { Spacer(Modifier.height(4.dp)); Text(fr, color = Tone.Sky, fontSize = 17.sp, lineHeight = 24.sp) }
                        Row(Modifier.offset(x = (-12).dp)) {
                            TextButton({ speaker.say(s, card.from) }, enabled = !muted) { Text(t("Écouter", "Listen", "Escuchar")) }
                            if (fr != null) { val n = Carnet.of(s, fr, card.from); TextButton({ Carnet.toggle(n) }) { Text(if (kept(n.id)) t("Gardée", "Kept", "Guardada") else t("Garder la phrase", "Keep sentence", "Guardar la frase")) } }
                        }
                    }
                }
            }
        }
        if (lesson.lines.count { it != null } < said.size) Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (prefs.engine == Engine.CLOUD) { Text(t("Ces phrases seront envoyées à ${prefs.host.label}.", "These sentences will be sent to ${prefs.host.label}.", "Estas frases se enviarán a ${prefs.host.label}."), color = Tone.Lemon, fontSize = 15.sp, modifier = Modifier.background(Tone.Noche, RoundedCornerShape(12.dp)).padding(10.dp)); Spacer(Modifier.height(8.dp)) }
            lesson.error?.let { Text(it, color = Tone.Tomato, modifier = Modifier.background(Tone.Noche, RoundedCornerShape(12.dp)).padding(10.dp)); Spacer(Modifier.height(8.dp)) }
            Button({ Tutor.translate(c, card) }, Modifier.fillMaxWidth().height(60.dp), enabled = !lesson.busy && !card.waiting,
                colors = ButtonDefaults.buttonColors(disabledContainerColor = Tone.Azul, disabledContentColor = Tone.Porcelain)) {
                Text(if (lesson.busy || card.waiting) t("Je traduis", "Translating", "Traduciendo") else if (lesson.lines.any { it != null }) t("Traduire ce qui manque", "Translate what is missing", "Traducir lo que falta") else t("Traduire les phrases", "Translate the sentences", "Traducir las frases"), fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        } else Text(if (lesson.cloud) t("Traduit par une IA sur Internet : elle peut se tromper.", "Translated by an AI on the Internet: it can be wrong.", "Traducido por una IA en Internet: puede equivocarse.") else t("Traduit par l'IA du téléphone : elle peut se tromper.", "Translated by the AI on your phone: it can be wrong.", "Traducido por la IA del móvil: puede equivocarse."), Modifier.fillMaxWidth().background(Tone.Noche).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp), color = Tone.Sky, fontSize = 14.sp)
    }
    word?.let { WordSheet(it, speaker, muted) { word = null } }
}

/** Only words the dictionary knows can be touched, so a misheard word never looks like a real one. */
private fun linked(s: String, open: (String) -> Unit) = buildAnnotatedString {
    val d = Dico.ready
    var at = 0
    Dico.TOKEN.findAll(s).forEach { m ->
        append(s.substring(at, m.range.first)); at = m.range.last + 1
        if (d == null || d.read(m.value).isEmpty()) withStyle(SpanStyle(color = Tone.Sky)) { append(m.value) }
        else withLink(LinkAnnotation.Clickable(m.value, TextLinkStyles(SpanStyle(color = Tone.Porcelain))) { open(m.value) }) { append(m.value) }
    }
    append(s.substring(at))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(form: String, speaker: Speaker, muted: Boolean, close: () -> Unit) {
    val readings = remember(form) { Dico.ready?.read(form).orEmpty().take(3) }
    ModalBottomSheet(close, containerColor = Tone.Porcelain, contentColor = Tone.Noche, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(form.lowercase(), Modifier.weight(1f), fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                TextButton({ speaker.say(form, Lang.ES) }, enabled = !muted, colors = ButtonDefaults.textButtonColors(contentColor = Tone.Azul)) { Text(t("Écouter", "Listen", "Escuchar"), fontWeight = FontWeight.Bold) }
            }
            if (readings.size > 1) Text(t("Ce mot a plusieurs sens possibles :", "This word can mean several things:", "Esta palabra puede significar varias cosas:"), color = Tone.Azul, fontSize = 15.sp)
            readings.forEach { r ->
                Spacer(Modifier.height(14.dp))
                val note = Carnet.of(r.word)
                Text("${r.word.withArticle} : ${r.word.fr}", fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
                Text(listOf(r.word.nature, r.grammar).filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar { it.uppercase() }, color = Tone.Azul, fontSize = 16.sp, lineHeight = 22.sp)
                if (r.word.kind == 'v') Conjugation(r)
                if (r.word.kind != 'x') Row(Modifier.offset(x = (-12).dp)) {
                    val colors = ButtonDefaults.textButtonColors(contentColor = Tone.Azul)
                    TextButton({ Carnet.toggle(note) }, colors = colors) { Text(if (kept(note.id)) t("Gardé dans le carnet", "In the notebook", "En el cuaderno") else t("Garder", "Keep", "Guardar"), fontWeight = FontWeight.Bold) }
                    if (!kept(note.id)) TextButton({ Carnet.knows(r.word); ListenService.forget(r.word); close() }, colors = colors) { Text(t("Je connais déjà", "I know it already", "Ya la conozco")) }
                }
            }
        }
    }
}

@Composable
private fun Conjugation(r: Reading) {
    val table = remember(r.word.lemma) { Dico.ready?.conjugation(r.word.lemma) } ?: return
    val first = r.cells.firstOrNull { it.length == 2 && it[0].toString() in table }?.take(1) ?: "p"
    var tense by remember(r) { mutableStateOf(first) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        table.keys.forEach { t ->
            FilterChip(t == tense, { tense = t }, { Text(Reading.TENSES.getValue(t)) },
                colors = FilterChipDefaults.filterChipColors(labelColor = Tone.Azul, selectedContainerColor = Tone.Azul, selectedLabelColor = Tone.Porcelain))
        }
    }
    table.getValue(tense).forEachIndexed { i, f ->
        val here = "$tense$i" in r.cells
        Row(Modifier.fillMaxWidth().background(if (here) Tone.Lemon else Color.Transparent, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(Reading.ES[i], Modifier.width(120.dp), color = Tone.Azul, fontSize = 16.sp)
            Text(f, fontSize = 18.sp, fontWeight = if (here) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
fun CarnetScreen(close: () -> Unit) {
    val c = LocalContext.current
    val notes by Carnet.notes.collectAsState()
    val live by ListenService.live.collectAsState()
    val prefs by Settings.prefs.collectAsState()
    var queue by remember { mutableStateOf<List<String>?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    val speaker = rememberSpeaker()
    val muted = live.phase != Phase.OFF && !Voice.headphones(c)
    BackHandler { if (queue != null) queue = null else close() }
    val due = notes.filter { it.step == 0 || it.due <= System.currentTimeMillis() }
    queue?.let { q -> Review(q, notes, turn, speaker, muted, { knew -> turn++; queue = if (knew) q.drop(1) else q.drop(1) + q[0] }) { queue = null }; return }
    Column(Modifier.fillMaxSize().background(Tone.Azul)) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Top(t("Carnet", "Notebook", "Cuaderno"), close)
            if (notes.isEmpty()) Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Bottom) {
                Text(t("Garde les mots qui te plaisent.", "Keep the words you like.", "Guarda las palabras que te gusten."), fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(if (prefs.hasWords) t("Active « J'apprends » pendant le repas, ou touche un résumé et choisis un mot ou une phrase. Tu les réviseras ici.", "Turn on \"Learn\" during the meal, or tap a summary and pick a word or a sentence. You will review them here.", "Activa «Aprendo» durante la comida, o toca un resumen y elige una palabra o una frase. Las repasarás aquí.") else t("Touche un résumé, traduis ses phrases et garde celles qui te plaisent. Tu les réviseras ici.", "Tap a summary, translate it, and keep the sentences you want to learn. You will review them here.", "Toca un resumen, traduce sus frases y guarda las que te gusten. Las repasarás aquí."), color = Tone.Sky, fontSize = 17.sp, lineHeight = 25.sp)
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(notes.asReversed(), key = { it.id }) { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.front, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                            Text(n.back, color = Tone.Sky, fontSize = 16.sp, lineHeight = 22.sp)
                        }
                        TextButton({ Carnet.toggle(n) }) { Text(t("Retirer", "Remove", "Quitar")) }
                    }
                }
            }
        }
        if (notes.isNotEmpty()) Column(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp)) {
            Button({ queue = (due.ifEmpty { notes }).map { it.id }.shuffled().take(20) }, Modifier.fillMaxWidth().height(60.dp)) {
                Text(if (due.isEmpty()) t("Rien à réviser, revoir quand même", "Nothing due, review anyway", "Nada pendiente, repasar igualmente") else t("Réviser (${due.size})", "Review (${due.size})", "Repasar (${due.size})"), fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Review(queue: List<String>, notes: List<Note>, turn: Int, speaker: Speaker, muted: Boolean, next: (Boolean) -> Unit, close: () -> Unit) {
    val note = notes.find { it.id == queue.firstOrNull() }
    var shown by remember(turn) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Tone.Azul)) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Top(if (note == null) t("C'est fini", "All done", "Se acabó") else if (queue.size == 1) t("Dernière carte", "Last card", "Última tarjeta") else t("Encore ${queue.size}", "${queue.size} to go", "Quedan ${queue.size}"), close)
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                if (note == null) Text(t("Bravo. Je te redonnerai chaque mot juste avant que tu l'oublies.", "Well done. Each card will come back just before you forget it.", "Muy bien. Cada tarjeta volverá justo antes de que la olvides."), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                else Column(Modifier.fillMaxWidth().heightIn(min = 280.dp).clip(RoundedCornerShape(28.dp)).background(Tone.Porcelain).clickable { shown = true }.padding(28.dp), verticalArrangement = Arrangement.Center) {
                    val big = note.front.length < 30
                    Text(note.front, color = Tone.Noche, fontSize = if (big) 36.sp else 25.sp, lineHeight = if (big) 42.sp else 32.sp, fontWeight = FontWeight.ExtraBold)
                    TextButton({ speaker.say(note.front.removeSuffix(" (féminin)"), note.lang) }, Modifier.offset(x = (-12).dp), enabled = !muted, colors = ButtonDefaults.textButtonColors(contentColor = Tone.Azul)) { Text(t("Écouter", "Listen", "Escuchar"), fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(16.dp))
                    if (shown) { Text(note.back, color = Tone.Azul, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium); if (note.detail.isNotEmpty()) Text(note.detail, color = Tone.Azul, fontSize = 16.sp) }
                    else Text(t("Touche la carte pour voir le sens", "Tap the card to see the meaning", "Toca la tarjeta para ver el significado"), color = Tone.Azul, fontSize = 17.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val m = Modifier.weight(1f).height(60.dp)
            if (note == null) Button(close, m) { Text(t("Retour au carnet", "Back to the notebook", "Volver al cuaderno"), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            else if (!shown) Button({ shown = true }, m) { Text(t("Voir le sens", "Show meaning", "Ver el significado"), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            else {
                Button({ Carnet.answer(note.id, false); next(false) }, m, colors = ButtonDefaults.buttonColors(Tone.Azul, Tone.Porcelain)) { Text(t("À revoir", "Not yet", "Aún no"), fontSize = 18.sp) }
                Button({ Carnet.answer(note.id, true); next(true) }, m) { Text(t("Je savais", "I knew it", "Lo sabía"), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** Who speaks what: shown right above the plate, because it must be right before listening starts. */
@Composable
fun Languages(p: Prefs) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Pick(t("Ils parlent", "They speak", "Ellos hablan"), p.from, Modifier.weight(1f)) { l -> Settings.update { if (l == it.to) it.copy(from = l, to = it.from) else it.copy(from = l) } }
    Pick(t("Je lis en", "I read", "Yo leo en"), p.to, Modifier.weight(1f)) { l -> Settings.update { if (l == it.from) it.copy(to = l, from = it.to) else it.copy(to = l) } }
}

@Composable
private fun Pick(title: String, now: Lang, modifier: Modifier, choose: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tone.Azul).clickable { open = true }.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(title, color = Tone.Sky, fontSize = 14.sp)
            Text(now.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(open, { open = false }, containerColor = Tone.Porcelain) {
            Lang.entries.forEach { l ->
                DropdownMenuItem({ Text(l.label, color = Tone.Noche, fontSize = 18.sp, fontWeight = if (l == now) FontWeight.ExtraBold else FontWeight.Normal) }, { choose(l); open = false },
                    Modifier.background(if (l == now) Tone.Lemon else Color.Transparent))
            }
        }
    }
}
