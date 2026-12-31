package app.sobremesa

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class Lesson(val busy: Boolean = false, val lines: List<String?> = emptyList(), val error: String? = null)

/** Translates the sentences of a card when asked. Shares the summariser while listening, else wakes one up for a minute. */
object Tutor {
    val lessons = MutableStateFlow<Map<Long, Lesson>>(emptyMap())
    private val work = Executors.newSingleThreadScheduledExecutor()
    private var own: Summarizer? = null
    private var uses = 0

    fun translate(c: Context, card: Card) {
        if (lessons.value[card.id]?.busy == true) return
        fun put(l: Lesson) = lessons.update { (it + (card.id to l)).entries.toList().takeLast(100).associate { e -> e.key to e.value } }
        put(Lesson(busy = true))
        work.execute {
            val said = Prompt.sentences(card.original)
            val p = Settings.prefs.value
            val done = mutableListOf<String?>()
            try {
                val b = brain(c.applicationContext, p)
                val t0 = System.nanoTime()
                // A few at a time: a small model loses count in long lists, and the first lines appear sooner.
                said.chunked(8).forEach { part ->
                    done += Prompt.parseTranslation(b.plain(Prompt.translate(part, card.from, card.to, if (card.from == Lang.ES && card.to == Lang.FR) Dico.ready?.sayings(part).orEmpty() else emptyList()), p), part.size)
                    put(Lesson(busy = done.size < said.size, lines = done.toList()))
                }
                if (BuildConfig.DEBUG) Log.i(ListenService.TAG, "translated ${said.size} sentences in ${(System.nanoTime() - t0) / 1_000_000}ms: $done")
            } catch (t: Throwable) {
                Log.e(ListenService.TAG, "tutor", t)
                put(Lesson(lines = done.toList(), error = if (t is SettingsError) t.message else t("La traduction n'a pas marché. Réessaie.", "The translation failed. Try again.")))
            }
            val turn = ++uses
            work.schedule({ if (turn == uses) free() }, 60, TimeUnit.SECONDS)
        }
    }

    private fun brain(c: Context, p: Prefs): Summarizer {
        if (p.engine == Engine.CLOUD) return GeminiSummarizer()
        // Listening is starting: it owns the model, so wait for it instead of loading a second one.
        while (ListenService.live.value.phase == Phase.LOADING) Thread.sleep(200)
        if (ListenService.live.value.phase != Phase.OFF) ListenService.shared?.let { return it }
        return own ?: RemoteGemma(c, Models.file(c, Models.brain(p.engine)!!).path).also { it.prepare(); own = it }
    }

    /** Called before listening starts, so that only one model is ever in memory. */
    fun free() { own?.close(); own = null }
    fun freeAndWait() { work.submit { free() }.get(90, TimeUnit.SECONDS) }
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
            if (tts.setLanguage(lang.locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.setSpeechRate(.85f); tts.setAudioAttributes(Voice.MEDIA)
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word")
            } else android.widget.Toast.makeText(c, t("Il manque la voix en ${lang.prompt}. Installe-la dans les paramètres de synthèse vocale.", "The ${lang.label} voice is missing. Install it in the text-to-speech settings."), android.widget.Toast.LENGTH_LONG).show()
        }
        if (ready) go() else waiting = go
    }

    override fun close() { tts.stop(); tts.shutdown() }
}
