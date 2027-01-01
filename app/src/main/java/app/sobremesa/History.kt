package app.sobremesa

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun startOfDay(time: Long): Long = Calendar.getInstance().apply { timeInMillis = time; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
private fun date(pattern: String, time: Long) = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(time))
/** « le 1 janvier » */
fun onDay(time: Long) = t("le ${date("d MMMM", time)}", date("d MMMM", time), "el ${date("d 'de' MMMM", time)}")
private fun day(d: Dinner) = date(t("EEEE d MMMM yyyy", "EEEE d MMMM yyyy", "EEEE d 'de' MMMM 'de' yyyy"), d.id).replaceFirstChar { it.uppercase() }
private fun hours(d: Dinner) = date("HH:mm", d.id).let { a -> date("HH:mm", d.end).let { b -> if (a == b) a else t("de $a à $b", "$a to $b", "de $a a $b") } }

/** Every dinner kept on this phone, the latest first. */
@Composable
fun DinnersScreen(openCard: (Card) -> Unit, close: () -> Unit) {
    val all by Dinners.all.collectAsState()
    val now by Dinners.now.collectAsState()
    var open by remember { mutableStateOf<Dinner?>(null) }
    BackHandler { if (open != null) open = null else close() }
    open?.let { d -> DinnerScreen(d, openCard, { open = null }, close); return }
    Column(Modifier.fillMaxSize().background(Tone.Azul).safeDrawingPadding()) {
        Top(t("Mes dîners", "My dinners", "Mis cenas"), close)
        if (all.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.BottomStart) {
            Text(t("Ton premier dîner apparaîtra ici.", "Your first dinner will show up here.", "Tu primera cena aparecerá aquí."), fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            items(all, key = { it.id }) { d ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = d }) {
                    Text(day(d), fontSize = 16.sp, color = if (d.id == now.id) Tone.Lemon else Tone.Sky)
                    Text(d.title.ifEmpty { t("Dîner sans titre", "Untitled dinner", "Cena sin título") }, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                    Text(hours(d).replaceFirstChar { it.uppercase() } + if (d.id == now.id) t(", encore ouvert", ", still open", ", aún abierta") else "", fontSize = 16.sp, color = Tone.Sky)
                }
            }
        }
    }
}

@Composable
private fun DinnerScreen(d: Dinner, openCard: (Card) -> Unit, back: () -> Unit, toTable: () -> Unit) {
    val prefs by Settings.prefs.collectAsState()
    val live by ListenService.live.collectAsState()
    val cards by produceState<List<Card>?>(null, d.id) { value = withContext(Dispatchers.IO) { Dinners.cards(d.id) } }
    var asking by remember { mutableStateOf(false) }
    val idle = live.phase == Phase.OFF
    Column(Modifier.fillMaxSize().background(Tone.Azul)) {
        Column(Modifier.weight(1f).statusBarsPadding()) {
            Top(d.title.ifEmpty { t("Dîner", "Dinner", "Cena") }, back)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                item { Text("${day(d)}, ${hours(d)}", color = Tone.Lemon, fontSize = 16.sp) }
                items(cards.orEmpty(), key = { it.id }) { if (it.direct) LineRow(it, false) { openCard(it) } else CardRow(it, false, prefs) { openCard(it) } }
            }
        }
        Row(Modifier.fillMaxWidth().tablecloth().navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val m = Modifier.weight(1f).height(60.dp)
            Button({ asking = true }, m, enabled = idle, colors = ButtonDefaults.buttonColors(Tone.Azul, Tone.Porcelain)) { Text(t("Effacer", "Delete", "Borrar"), fontSize = 18.sp) }
            Button({ Dinners.resume(d.id); toTable() }, m, enabled = idle) { Text(t("Reprendre", "Go on", "Continuar"), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
    if (asking) AlertDialog({ asking = false }, containerColor = Tone.Porcelain, titleContentColor = Tone.Noche, textContentColor = Tone.Azul,
        title = { Text(t("Effacer ce dîner ?", "Delete this dinner?", "¿Borrar esta cena?")) },
        text = { Text(t("Ses résumés disparaîtront du téléphone pour toujours. Les phrases du carnet restent.", "Its summaries will be gone from the phone for good. The sentences in the notebook stay.", "Sus resúmenes desaparecerán del móvil para siempre. Las frases del cuaderno se quedan.")) },
        confirmButton = { TextButton({ asking = false; Dinners.delete(d.id); back() }, colors = ButtonDefaults.textButtonColors(contentColor = Tone.Azul)) { Text(t("Effacer", "Delete", "Borrar"), fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ asking = false }, colors = ButtonDefaults.textButtonColors(contentColor = Tone.Azul)) { Text(t("Garder", "Keep", "Conservar")) } })
}
