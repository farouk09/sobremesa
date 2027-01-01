package app.sobremesa

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

data class Lesson(val busy: Boolean = false, val lines: List<String?> = emptyList(), val error: String? = null)

/** Translates the sentences of a card when asked. */
object Tutor {
    val lessons = MutableStateFlow<Map<Long, Lesson>>(emptyMap())
    private val work = Executors.newSingleThreadExecutor()

    fun translate(card: Card) {
        val before = lessons.value[card.id]
        if (before?.busy == true) return
        fun put(l: Lesson) = lessons.update { (it + (card.id to l)).entries.toList().takeLast(100).associate { e -> e.key to e.value } }
        val said = Prompt.sentences(card.original)
        // Only what is still missing: after a failure, the lines already there stay.
        val lines = MutableList(said.size) { before?.lines?.getOrNull(it) }
        put(Lesson(busy = true, lines = lines.toList()))
        work.execute {
            try {
                // A few at a time: the first lines appear sooner.
                said.indices.filter { lines[it] == null }.chunked(8).forEach { part ->
                    val text = part.map { said[it] }
                    val help = if (card.from == Lang.ES && card.to == Lang.FR) Dico.ready?.sayings(text).orEmpty() else emptyList()
                    val raw = OnlineBrain { ListenService.hostUrl ?: it.url }.plain(Prompt.translate(text, card.from, card.to, help), Settings.prefs.value)
                    Prompt.parseTranslation(raw, part.size).forEachIndexed { i, t -> if (t != null) lines[part[i]] = t }
                    put(Lesson(busy = true, lines = lines.toList()))
                }
                if (BuildConfig.DEBUG) Log.i(ListenService.TAG, "translated: $lines")
                // A live sentence that had no translation gets it in the list too.
                if (card.direct && null !in lines) ListenService.cards.update { l -> l.map { if (it.id == card.id && it.text.isEmpty()) it.copy(text = lines.joinToString(" "), waiting = false) else it } }
                put(Lesson(lines = lines.toList(), error = if (null in lines) t("Il manque des phrases. Réessaie.", "Some sentences are missing. Try again.", "Faltan frases. Vuelve a intentarlo.") else null))
            } catch (e: Throwable) {
                Log.e(ListenService.TAG, "tutor", e)
                put(Lesson(lines = lines.toList(), error = if (e is SettingsError || e is LimitError) e.message else t("La traduction n'a pas marché. Réessaie.", "The translation failed. Try again.", "La traducción no ha funcionado. Vuelve a intentarlo.")))
            }
        }
    }
}

/** Says a word or a sentence in the language of the table. */
class Speaker(private val c: Context) : AutoCloseable {
    private var ready = false
    private var waiting: (() -> Unit)? = null
    private val tts: TextToSpeech = TextToSpeech(c) { s -> ready = s == TextToSpeech.SUCCESS; if (ready) waiting?.invoke(); waiting = null }

    /** While the microphone is open, a loudspeaker would be heard as one more guest. */
    fun blocked() = ListenService.live.value.phase != Phase.OFF && !Voice.headphones(c)

    fun say(text: String, lang: Lang) {
        if (blocked()) return
        val go: () -> Unit = {
            if (tts.speakOffline(lang.locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.setSpeechRate(.85f); tts.setAudioAttributes(Voice.MEDIA)
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word")
            } else android.widget.Toast.makeText(c, t("Il manque la voix en ${lang.prompt}. Installe-la dans les paramètres de synthèse vocale.", "The ${lang.label} voice is missing. Install it in the text-to-speech settings.", "Falta la voz en ${lang.label.lowercase()}. Instálala en los ajustes de síntesis de voz."), android.widget.Toast.LENGTH_LONG).show()
        }
        if (ready) go() else waiting = go
    }

    override fun close() { tts.stop(); tts.shutdown() }
}
