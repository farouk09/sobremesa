package app.sobremesa

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class Lesson(val busy: Boolean = false, val lines: List<String?> = emptyList(), val error: String? = null, val cloud: Boolean = false)

/** Translates the sentences of a card when asked. Shares the summariser while listening, else wakes one up for a minute. */
object Tutor {
    val lessons = MutableStateFlow<Map<Long, Lesson>>(emptyMap())
    private val work = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var own: Summarizer? = null
    private var uses = 0

    fun translate(c: Context, card: Card) {
        val before = lessons.value[card.id]
        if (before?.busy == true) return
        fun put(l: Lesson) = lessons.update { (it + (card.id to l)).entries.toList().takeLast(100).associate { e -> e.key to e.value } }
        val said = Prompt.sentences(card.original)
        // Only what is still missing: after a failure, the lines already there stay.
        val lines = MutableList(said.size) { before?.lines?.getOrNull(it) }
        val cloud = Settings.prefs.value.engine == Engine.CLOUD
        put(Lesson(busy = true, lines = lines.toList()))
        work.execute {
            try {
                // A few at a time: a small model loses count in long lists, and the first lines appear sooner.
                said.indices.filter { lines[it] == null }.chunked(8).forEach { part ->
                    val text = part.map { said[it] }
                    val help = if (card.from == Lang.ES && card.to == Lang.FR) Dico.ready?.sayings(text).orEmpty() else emptyList()
                    val raw = ask(c.applicationContext, Prompt.translate(text, card.from, card.to, help))
                    Prompt.parseTranslation(raw, part.size).forEachIndexed { i, t -> if (t != null) lines[part[i]] = t }
                    put(Lesson(busy = true, lines = lines.toList()))
                }
                if (BuildConfig.DEBUG) Log.i(ListenService.TAG, "translated: $lines")
                // A live sentence that had no translation gets it in the list too.
                if (card.direct && null !in lines) ListenService.cards.update { l -> l.map { if (it.id == card.id && it.text.isEmpty()) it.copy(text = lines.joinToString(" "), waiting = false) else it } }
                put(Lesson(lines = lines.toList(), error = if (null in lines) t("Il manque des phrases. Réessaie.", "Some sentences are missing. Try again.", "Faltan frases. Vuelve a intentarlo.") else null, cloud = cloud))
            } catch (e: Throwable) {
                Log.e(ListenService.TAG, "tutor", e)
                put(Lesson(lines = lines.toList(), error = if (e is SettingsError) e.message else t("La traduction n'a pas marché. Réessaie.", "The translation failed. Try again.", "La traducción no ha funcionado. Vuelve a intentarlo.")))
            }
            val turn = ++uses
            work.schedule({ if (turn == uses) { own?.close(); own = null } }, 60, TimeUnit.SECONDS)
        }
    }

    /** Listening may start or stop at any time and take the model away: then ask again with the next one. */
    private fun ask(c: Context, prompt: String): String {
        repeat(4) {
            val p = Settings.prefs.value
            try { return brain(c, p).plain(prompt, p) } catch (_: InterruptedException) { Thread.sleep(300) }
        }
        throw java.io.IOException("interrupted too often")
    }

    private fun brain(c: Context, p: Prefs): Summarizer {
        if (p.engine == Engine.CLOUD) return GeminiSummarizer()
        while (true) {
            when (ListenService.live.value.phase) {
                Phase.ON -> ListenService.shared?.let { return it }
                Phase.OFF -> {
                    val b = own ?: RemoteGemma(c, Models.file(c, Models.brain(p.engine)!!).path).also { own = it }
                    // Listening may have started meanwhile: only one model fits in memory.
                    if (ListenService.live.value.phase == Phase.OFF) return b
                    release()
                }
                else -> {}
            }
            Thread.sleep(200)
        }
    }

    /** Called when listening starts. Never waits: a running request stops by itself and goes on later. */
    fun release() { val b = own; own = null; b?.close() }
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
