package app.sobremesa

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

/** A summary, or in live mode one sentence: [waiting] until its translation arrives, empty if it never does. */
data class Card(val id: Long, val time: Long, val text: String, val forYou: Boolean, val original: String, val from: Lang, val to: Lang, val words: List<Found> = emptyList(),
    val direct: Boolean = false, val waiting: Boolean = false)

enum class Phase { OFF, LOADING, ON, STOPPING }

data class Live(
    val phase: Phase = Phase.OFF,
    val loading: String = "",
    val level: Float = 0f,
    val talking: Boolean = false,
    val thinking: Boolean = false,
    val words: Int = 0,
    val heard: String = "",
    /** Live mode: the sentence being said, still changing. */
    val saying: String = "",
    val stats: String = "",
    val notice: String = "",
    /** Another app has the microphone. */
    val silenced: Boolean = false,
    val error: String? = null,
)

class ListenService : Service() {
    private class Now {
        @Volatile var clock = 0.0
        @Volatile var speaking = false
        @Volatile var micOpen = true
        @Volatile var closed = false
    }
    private class Chunk(val samples: FloatArray, val start: Double, val end: Double)

    /** Turns false when the user stops: the microphone closes, then what was already heard is summarised. */
    @Volatile private var listening = false
    @Volatile private var brain: Summarizer? = null

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            listening = false
            when (live.value.phase) {
                Phase.OFF -> stopSelf(startId)
                Phase.LOADING -> brain?.close()
                Phase.ON -> live.update { it.copy(phase = Phase.STOPPING, talking = false, level = 0f) }
                Phase.STOPPING -> brain?.close() // Second press: do not wait for the last summary.
            }
            return START_NOT_STICKY
        }
        try {
            startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            live.value = Live(error = t("Android refuse le micro. Ouvre l'application puis réessaie.", "Android refuses the microphone. Open the app and try again.", "Android no deja usar el micrófono. Abre la aplicación y vuelve a intentarlo.")); stopSelf(startId); return START_NOT_STICKY
        }
        if (live.value.phase != Phase.OFF) return START_NOT_STICKY
        listening = true
        live.value = Live(Phase.LOADING, t("Je prépare l'écoute", "Getting ready to listen", "Me preparo para escuchar"))
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sobremesa:listen").apply { acquire(8 * 3600_000L) }
        val wav = if (BuildConfig.DEBUG) intent?.getStringExtra("wav") else null
        val stress = if (BuildConfig.DEBUG) intent?.getIntExtra("stress", 0) ?: 0 else 0
        thread(name = "sobremesa") {
            var error: String? = null
            try { if (Settings.prefs.value.engine == Engine.CLOUD && !(BuildConfig.DEBUG && fake)) online(wav) else session(wav, stress) } catch (_: InterruptedException) {
            } catch (t: Throwable) {
                Log.e(TAG, "session", t)
                error = if (t is OutOfMemoryError) t("Il manque de la mémoire. Ferme d'autres applications ou choisis un moteur plus léger.", "Not enough memory. Close other apps or choose a lighter engine.", "Falta memoria. Cierra otras aplicaciones o elige un motor más ligero.")
                else t("L'écoute s'est arrêtée : ${t.message ?: t.javaClass.simpleName}", "Listening stopped: ${t.message ?: t.javaClass.simpleName}", "La escucha se ha parado: ${t.message ?: t.javaClass.simpleName}")
            }
            Handler(Looper.getMainLooper()).post {
                listening = false
                if (wake.isHeld) wake.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                live.value = Live(error = error ?: live.value.error)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun session(wav: String?, stress: Int) {
        Tutor.release()
        val dir = Models.dir(this)
        val prefs0 = Settings.prefs.value
        val vad = Vad(assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = "silero_vad.onnx", threshold = 0.4f,
            minSilenceDuration = 0.45f, minSpeechDuration = 0.25f, windowSize = BLOCK, maxSpeechDuration = LONGEST), sampleRate = RATE))
        val ear = OfflineRecognizer(null, OfflineRecognizerConfig(modelConfig = OfflineModelConfig(
            transducer = OfflineTransducerModelConfig(encoder = File(dir, "encoder.int8.onnx").path,
                decoder = File(dir, "decoder.int8.onnx").path, joiner = File(dir, "joiner.int8.onnx").path),
            tokens = File(dir, "tokens.txt").path, modelType = "nemo_transducer", numThreads = 4)))
        val b = if (BuildConfig.DEBUG && fake) FakeSummarizer() else RemoteGemma(this, Models.file(this, (Models.brain(prefs0.engine) ?: Models.brain(Engine.FAST))!!).path)
        brain = b
        val voice = Voice(this) { m -> live.update { it.copy(error = m) } }

        val chunks = LinkedBlockingQueue<Chunk>()
        val utterances = LinkedBlockingQueue<Utterance>()
        val lines = LinkedBlockingDeque<Card>()
        val hearing = AtomicInteger(0)
        val gate = SummaryGate(prefs0.pace)
        val gateLock = Any()
        val now = Now()
        summariseNow = false

        // Only what the summariser complained about goes away when it works again.
        var complaint: String? = null
        fun calm(l: Live) = if (l.error != null && l.error == complaint) l.copy(error = null) else l

        /** Returns false when the model wants to hear the rest. */
        fun summarise(ask: SummaryGate.Ask, manual: Boolean): Boolean {
            val p = Settings.prefs.value
            val t0 = System.nanoTime()
            val raw = b.run(Prompt.user(ask), p.brief, p)
            val ms = (System.nanoTime() - t0) / 1_000_000
            if (BuildConfig.DEBUG) Log.i(TAG, "summary forced=${ask.forced} words=${SummaryGate.countWords(ask.text)} in ${ms}ms: $raw")
            live.update { calm(it).copy(notice = "", stats = t("Résumé", "Summary", "Resumen") + " : ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            when (val v = Prompt.parse(raw, p.name.trim())) {
                Verdict.Wait -> { if (manual) live.update { it.copy(notice = t("L'histoire n'est pas finie", "The story is not over", "La historia no ha terminado")) }; return false }
                Verdict.Nothing -> if (manual) live.update { it.copy(notice = t("Rien d'important", "Nothing important", "Nada importante")) }
                is Verdict.Say -> {
                    val card = Card(System.nanoTime(), System.currentTimeMillis(), v.text, v.forYou, ask.text, p.from, p.to)
                    cards.update { (it + card).takeLast(KEEP) }
                    if (Settings.prefs.value.voice) voice.say(if (v.forYou) "${p.to.calling} ${v.text}" else v.text)
                    if (Settings.prefs.value.learn) addWords(card.id)
                }
            }
            return true
        }

        /** Live mode: translates what is waiting, a few sentences at once when it falls behind. */
        fun translate() {
            val batch = mutableListOf(lines.poll() ?: return)
            while (true) {
                val next = lines.peek() ?: break
                if (next.from != batch[0].from || next.to != batch[0].to || batch.sumOf { SummaryGate.countWords(it.original) } + SummaryGate.countWords(next.original) > 45) break
                batch += lines.poll() ?: break
            }
            val p = Settings.prefs.value
            val said = batch.joinToString(" ") { it.original }
            val one = batch[0].copy(original = said, forYou = batch.any { it.forYou })
            val rest = batch.drop(1).map { it.id }.toSet()
            if (rest.isNotEmpty()) cards.update { l -> l.filter { it.id !in rest } }
            fun show(text: String, waiting: Boolean) = cards.update { l -> l.map { if (it.id == one.id) one.copy(text = text, waiting = waiting) else it } }
            val t0 = System.nanoTime()
            var first = 0L
            var text = try {
                b.run(said, p.brief.copy(direct = true, from = one.from, to = one.to), p) { if (first == 0L) first = System.nanoTime() - t0; show(it.trim(), true) }.trim()
            } catch (t: Throwable) { show("", true); lines.addFirst(one); throw t }
            // Asked differently, the model translates what it had only copied. If it still does not, it was already in the right language.
            if (Direct.copied(said, text)) {
                val parts = Prompt.sentences(said)
                runCatching { Prompt.parseTranslation(b.plain(Prompt.translate(parts, one.from, one.to), p), parts.size) }.getOrNull()?.let { if (null !in it) text = it.joinToString(" ") }
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            if (BuildConfig.DEBUG) Log.i(TAG, "direct lines=${batch.size} words=${SummaryGate.countWords(said)} in ${ms}ms, first=${first / 1_000_000}ms, waiting=${lines.size}: $said > $text")
            show(text, false)
            live.update { calm(it).copy(stats = t("Traduction", "Translation", "Traducción") + " : ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            if (text.isNotEmpty() && Settings.prefs.value.voice) voice.say(text)
        }

        fun <T> read(samples: FloatArray, use: (com.k2fsa.sherpa.onnx.OfflineRecognizerResult) -> T): T {
            val peak = max(samples.maxOf { abs(it) }, 1e-4f)
            val s = ear.createStream()
            return try {
                s.acceptWaveform(FloatArray(samples.size) { samples[it] / peak * 0.7f }, RATE)
                ear.decode(s); use(ear.getResult(s))
            } finally { s.release() }
        }

        fun line(words: List<Said>) {
            val text = Direct.text(words)
            if (text.none { it.isLetter() }) return
            val p = Settings.prefs.value
            val card = Card(System.nanoTime(), System.currentTimeMillis(), "", SummaryGate.mentions(text, p.name), text, p.from, p.to, direct = true, waiting = !now.closed)
            cards.update { (it + card).takeLast(KEEP) }
            lines += card
            // Far too late to be useful: keep what was said, without its translation.
            while (lines.size > 12) { val old = lines.poll() ?: break; cards.update { l -> l.map { if (it.id == old.id) it.copy(waiting = false) else it } } }
        }

        var open: Utterance? = null
        var before = emptyList<Said>()
        var readAt = 0
        var cost = 0.0
        /** Live mode: reads what is being said once more. Returns false when there is nothing new to read. */
        fun follow(): Boolean {
            val u = open ?: utterances.poll()?.also { open = it; before = emptyList(); readAt = 0 } ?: return false
            val done = u.done || !now.micOpen // Before the samples, so that the end is never missed.
            val length = u.length
            if (!done && (length < Direct.MIN_SECONDS * RATE || length - readAt < Direct.step(cost) * RATE)) return false
            val sound = u.samples()
            val seconds = sound.size.toDouble() / RATE
            readAt = sound.size
            try {
                val t0 = System.nanoTime()
                val words = if (sound.size < BLOCK) emptyList() else read(sound) { Direct.words(it.tokens, it.timestamps) }
                cost = (System.nanoTime() - t0) / 1e9
                if (BuildConfig.DEBUG) Log.i(TAG, "following ${"%.1f".format(seconds)}s in ${(cost * 1000).toInt()}ms${if (done) " (end)" else ""}: ${Direct.text(words)}")
                val n = if (done) words.size else Direct.settled(before, words, seconds, Settings.prefs.value.from)
                if (n > 0) line(words.take(n))
                before = words.drop(n)
                if (n > 0 && !done) {
                    // Cut just before the next word; the times of the words that stay do not matter any more.
                    val cut = ((words[n].start - .1f) * RATE).toInt().coerceIn(0, sound.size)
                    u.drop(cut); readAt -= cut
                }
                live.update { it.copy(notice = "", saying = if (done) "" else Direct.text(before), stats = if (n > 0) it.stats else t("Écoute", "Heard", "Escucha") + " : ${"%.1f".format(seconds)} s > ${"%.1f".format(cost)} s") }
            } finally { if (done) { open = null; hearing.decrementAndGet() } }
            return true
        }

        val earThread = thread(start = false, name = "ear") {
            while (now.micOpen || chunks.isNotEmpty() || utterances.isNotEmpty() || open != null) {
                val ch = chunks.poll()
                if (ch == null) {
                    val more = try { follow() } catch (t: Throwable) {
                        Log.e(TAG, "ear", t); live.update { it.copy(error = t("Un passage n'a pas pu être écouté.", "One passage could not be heard.", "No se ha podido escuchar un fragmento."), saying = "") }; false
                    }
                    if (!more) Thread.sleep(40)
                    continue
                }
                try {
                    val t0 = System.nanoTime()
                    val text = read(ch.samples) { it.text.trim() }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    if (BuildConfig.DEBUG) Log.i(TAG, "heard ${"%.1f".format(ch.end - ch.start)}s in ${ms}ms: $text")
                    val called = SummaryGate.mentions(text, Settings.prefs.value.name)
                    val n = synchronized(gateLock) { if (text.isNotEmpty()) gate.onSpeech(text, ch.start, ch.end, called); gate.words }
                    live.update { it.copy(words = n, notice = "", heard = text.ifEmpty { it.heard }, stats = t("Écoute", "Heard", "Escucha") + " : ${"%.1f".format(ch.end - ch.start)} s > ${"%.1f".format(ms / 1000f)} s") }
                } catch (t: Throwable) {
                    Log.e(TAG, "ear", t); live.update { it.copy(error = t("Un passage n'a pas pu être écouté.", "One passage could not be heard.", "No se ha podido escuchar un fragmento.")) }
                } finally { hearing.decrementAndGet() }
            }
        }
        val brainThread = thread(start = false, name = "brain") {
            var failures = 0
            while (listening) {
                val live0 = lines.isNotEmpty()
                val manual = summariseNow
                val ask = synchronized(gateLock) {
                    gate.pace = Settings.prefs.value.pace
                    if (manual) { summariseNow = false; gate.takeNow() } else if (live0 && Settings.prefs.value.direct) null else gate.poll(now.clock, now.speaking || hearing.get() > 0)
                }
                if (ask == null && !live0) { Thread.sleep(50); continue }
                if (ask != null) live.update { it.copy(thinking = true) }
                try {
                    if (ask == null) translate()
                    else if (!summarise(ask, manual)) synchronized(gateLock) { gate.giveBack(ask) }
                    failures = 0
                } catch (_: InterruptedException) { break
                } catch (t: Throwable) {
                    Log.e(TAG, "brain", t)
                    if (ask != null) synchronized(gateLock) { gate.giveBack(ask, failed = true) }
                    complaint = t.message ?: t.javaClass.simpleName
                    live.update { it.copy(error = complaint, thinking = false) }
                    // Wait longer after each failure; a wrong key is only tried again once the settings change.
                    val before = Settings.prefs.value
                    val until = System.currentTimeMillis() + minOf(60_000L, 2_000L shl minOf(failures++, 5))
                    while (listening && !summariseNow && Settings.prefs.value == before && (t is SettingsError || System.currentTimeMillis() < until)) Thread.sleep(200)
                }
                live.update { it.copy(thinking = false, words = synchronized(gateLock) { gate.words }) }
            }
        }

        try {
            live.update { it.copy(loading = t("Je réveille le traducteur. La première fois, ça peut prendre une minute.", "Waking up the translator. The first time, it can take a minute.", "Estoy despertando al traductor. La primera vez puede tardar un minuto.")) }
            if (!listening) return
            b.prepare()
            shared = b
            if (!listening) return
            if (BuildConfig.DEBUG) Log.i(TAG, "ready engine=${prefs0.engine} on=${b.where}")
            if (stress > 0) { // Debug only: the native engine has known crashes after many requests.
                val text = "El sábado vamos a la playa de Bolonia, salimos a las diez de la mañana y comemos en el chiringuito a las tres. Hay que llevar la sombrilla y la nevera. Yo trabajo hasta las dos y voy después con Carmen. Yo reservo mesa para ocho."
                repeat(stress) { if (listening) { Log.i(TAG, "stress $it"); summarise(SummaryGate.Ask(text, false), false) } }
                return
            }
            val source = if (wav != null) WavSource(File(wav)) else MicSource(this)
            live.update { it.copy(phase = Phase.ON, loading = "") }
            earThread.start(); brainThread.start()

            var speech: Utterance? = null
            var began = 0.0
            var grace = 0
            var asLines = Settings.prefs.value.direct // Decided when someone starts talking, so that the mode can change at any time.
            fun busy() = live.update { it.copy(error = t("Le téléphone est trop chargé, j'ai sauté un passage.", "The phone is too busy, I skipped a passage.", "El móvil va muy cargado, me he saltado un fragmento.")) }
            fun drain() {
                while (!vad.empty()) {
                    val s = vad.front(); vad.pop()
                    if (asLines) continue
                    val start = s.start.toDouble() / RATE
                    hearing.incrementAndGet()
                    chunks += Chunk(s.samples, start, start + s.samples.size.toDouble() / RATE)
                }
                // Transcription cannot keep up (hot phone): skip the oldest so summaries stay current.
                while (chunks.sumOf { it.end - it.start } > 90) {
                    chunks.poll() ?: break
                    hearing.decrementAndGet()
                    busy()
                }
                while (utterances.sumOf { it.length } > 90 * RATE) {
                    val old = utterances.firstOrNull { it.done } ?: break
                    if (utterances.remove(old)) { hearing.decrementAndGet(); busy() }
                }
            }

            source.use { src ->
                var ticks = 0
                val pcm = ShortArray(BLOCK)
                var silenced = false
                val recent = ArrayDeque<FloatArray>() // Speech is only noticed after it began: half a second is kept.
                while (listening) {
                    src.read(pcm)
                    if (src.silenced != silenced) {
                        silenced = src.silenced
                        live.update { it.copy(silenced = silenced, talking = false, level = 0f) }
                        if (silenced) { vad.flush(); drain(); now.speaking = false; speech?.end(); speech = null; recent.clear() }
                    }
                    if (silenced) continue // Time stands still for the gate: this is not a pause at the table.
                    val f = FloatArray(BLOCK) { pcm[it] / 32768f }
                    vad.acceptWaveform(f)
                    drain()
                    val was = now.speaking
                    now.speaking = vad.isSpeechDetected()
                    if (now.speaking && !was) { if (speech == null) asLines = Settings.prefs.value.direct; began = now.clock }
                    // After fifteen seconds the detector stops at the smallest gap: people may well be in the middle of a sentence.
                    if (!now.speaking && was) grace = if (now.clock - began >= LONGEST - 1) 12 else 0
                    recent += f
                    val u = speech
                    when {
                        u != null && (now.speaking || grace-- > 0) -> u.add(f)
                        u != null -> { u.end(); speech = null; recent.clear() }
                        now.speaking && asLines && !was -> { speech = Utterance(recent.toList()).also { hearing.incrementAndGet(); utterances += it }; recent.clear() }
                    }
                    while (recent.size > 16) recent.removeFirst()
                    now.clock += BLOCK.toDouble() / RATE
                    if (++ticks % 3 == 0) {
                        val lvl = f.maxOf { abs(it) }
                        live.update { it.copy(level = lvl, talking = now.speaking) }
                    }
                }
            }

            // The user stopped, maybe right after a good story: finish what was heard.
            live.update { it.copy(phase = Phase.STOPPING, talking = false, level = 0f) }
            vad.flush(); drain()
            speech?.end()
            now.micOpen = false
            earThread.join(20_000)
            brainThread.join(75_000)
            if (!brainThread.isAlive) try { while (lines.isNotEmpty()) translate() } catch (t: Throwable) { Log.e(TAG, "last lines", t) }
            if (!brainThread.isAlive) synchronized(gateLock) { gate.takeNow() }?.let { last ->
                live.update { it.copy(thinking = true) }
                try { summarise(last, false) } catch (t: Throwable) { if (t !is InterruptedException) live.update { it.copy(error = t("Le dernier résumé a échoué : ${t.message}", "The last summary failed: ${t.message}", "El último resumen ha fallado: ${t.message}")) } }
            }
        } finally {
            listening = false
            now.closed = true
            now.micOpen = false
            brain = null
            shared = null
            b.close()
            voice.close()
            listOf(earThread, brainThread).forEach { if (it.isAlive) it.join(20_000) }
            cards.update { l -> if (l.none { it.waiting }) l else l.map { it.copy(waiting = false) } }
            if (!earThread.isAlive) { ear.release(); vad.release() }
        }
    }

    /** Everything on the Internet: the sound leaves without a break, and the summaries are written meanwhile. */
    private fun online(wav: String?) {
        Tutor.release()
        val prefs0 = Settings.prefs.value
        if (prefs0.earKey.isBlank()) throw SettingsError(t("Il manque ta clé AssemblyAI dans les réglages.", "Your AssemblyAI key is missing in the settings.", "Falta tu clave de AssemblyAI en los ajustes."))
        if (Host.entries.none(prefs0::has)) throw SettingsError(t("Il manque une clé pour le résumé dans les réglages.", "A key for the summaries is missing in the settings.", "Falta una clave para los resúmenes en los ajustes."))
        val b = OnlineBrain { hostUrl ?: it.url }
        brain = b
        val voice = Voice(this) { m -> live.update { it.copy(error = m) } }
        val flow = Flow(prefs0.pace) // Also the lock for itself.
        val lines = LinkedBlockingDeque<Card>()
        fun now() = System.nanoTime() / 1e9
        fun debug(s: String) { if (BuildConfig.DEBUG) Log.i(TAG, s) }
        summariseNow = false
        var complaint: String? = null
        fun works(l: Live) = if (l.error != null && l.error == complaint) l.copy(error = null) else l
        fun complain(m: String) { complaint = m; live.update { it.copy(error = m) } }

        fun line(text: String) {
            if (text.none { it.isLetter() }) return
            val p = Settings.prefs.value
            val card = Card(System.nanoTime(), System.currentTimeMillis(), "", SummaryGate.mentions(text, p.name), text, p.from, p.to, direct = true, waiting = true)
            cards.update { (it + card).takeLast(KEEP) }
            lines += card
            while (lines.size > 12) { val old = lines.poll() ?: break; cards.update { l -> l.map { if (it.id == old.id) it.copy(waiting = false) else it } } }
        }

        var dead: String? = null
        val ear = OnlineEar(prefs0.earKey, prefs0.from, prefs0.name, url = earUrl ?: OnlineEar.URL, model = earModel ?: OnlineEar.MODEL, log = ::debug, hear = object : OnlineEar.Listener {
            override fun partial(turn: Int, text: String) {
                val direct = Settings.prefs.value.direct
                val n = synchronized(flow) { flow.partial(turn, text, now()); flow.words }
                live.update { it.copy(words = n, talking = true, notice = "", heard = text, saying = if (direct) text else "") }
            }
            override fun final(turn: Int, text: String) {
                debug("final: $text")
                val p = Settings.prefs.value
                val n = synchronized(flow) {
                    val fresh = flow.final(turn, if (p.direct) "" else text, now(), SummaryGate.mentions(text, p.name))
                    if (fresh && p.direct) line(text)
                    flow.words
                }
                live.update { it.copy(words = n, talking = false, heard = text.ifEmpty { it.heard }, saying = "") }
            }
            override fun trouble(message: String?, fatal: Boolean) {
                debug("ear: $message")
                if (message == null) live.update { works(it) } else complain(message)
                if (fatal) { dead = message; listening = false }
            }
        })

        var seen: String? = null // The last summary, for the next one.
        var seenAt = 0.0
        fun summarise(text: String) {
            val p = Settings.prefs.value
            val id = System.nanoTime()
            val before = seen?.takeIf { now() - seenAt < FORGET }
            fun show(v: Verdict.Say) {
                val card = Card(id, System.currentTimeMillis(), v.text, v.forYou, text, p.from, p.to)
                cards.update { l -> if (l.any { it.id == id }) l.map { if (it.id == id) card.copy(time = it.time) else it } else (l + card).takeLast(KEEP) }
            }
            val t0 = System.nanoTime()
            val raw = try { b.sum(text, before, p.brief, p) { part -> Prompt.shown(part, p.name.trim())?.let(::show) } }
                catch (t: Throwable) { cards.update { l -> l.filter { it.id != id } }; throw t }
            val ms = (System.nanoTime() - t0) / 1_000_000
            debug("summary words=${SummaryGate.countWords(text)} first=${b.first}ms in ${ms}ms (${b.where}) before=${before != null}: $text > $raw")
            live.update { works(it).copy(stats = t("Résumé", "Summary", "Resumen") + " : ${"%.1f".format(b.first / 1000f)} s, ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            val v = Prompt.parse(raw, p.name.trim())
            if (v !is Verdict.Say) { cards.update { l -> l.filter { it.id != id } }; return }
            show(v)
            seen = v.text; seenAt = now()
            if (Settings.prefs.value.voice) voice.say(if (v.forYou) "${p.to.calling} ${v.text}" else v.text)
            if (Settings.prefs.value.learn) addWords(id)
        }

        fun translate() {
            val batch = mutableListOf(lines.poll() ?: return)
            while (batch.sumOf { SummaryGate.countWords(it.original) } < 60) batch += lines.peek()?.takeIf { it.from == batch[0].from && it.to == batch[0].to }?.also { lines.poll() } ?: break
            val p = Settings.prefs.value
            val one = batch[0].copy(original = batch.joinToString(" ") { it.original }, forYou = batch.any { it.forYou })
            val rest = batch.drop(1).map { it.id }.toSet()
            fun show(text: String, waiting: Boolean) = cards.update { l -> l.filter { it.id !in rest }.map { if (it.id == one.id) one.copy(text = text, waiting = waiting) else it } }
            val t0 = System.nanoTime()
            val text = try { b.run(one.original, p.brief.copy(direct = true, from = one.from, to = one.to), p) { show(it.trim(), true) }.trim() }
                catch (t: Throwable) { show("", true); lines.addFirst(one); throw t }
            val ms = (System.nanoTime() - t0) / 1_000_000
            debug("direct lines=${batch.size} first=${b.first}ms in ${ms}ms (${b.where}), waiting=${lines.size}: ${one.original} > $text")
            show(text, false)
            live.update { works(it).copy(stats = t("Traduction", "Translation", "Traducción") + " : ${"%.1f".format(b.first / 1000f)} s, ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            if (text.isNotEmpty() && Settings.prefs.value.voice) voice.say(text)
        }

        /** What to do now: a passage to sum up, or null. */
        fun next(): String? {
            val p = Settings.prefs.value
            val manual = summariseNow
            if (manual) summariseNow = false
            val step = synchronized(flow) {
                flow.pace = p.pace
                when { manual -> flow.takeAll(); p.direct -> flow.pollLine(now()); else -> flow.poll(now()) }
            }
            return when (step) {
                Flow.Step.Nothing -> null
                Flow.Step.Cut -> { ear.cut(); null }
                is Flow.Step.Take -> if (p.direct) { line(step.text); null } else step.text
            }
        }

        val work = thread(start = false, name = "online-brain") {
            var failures = 0
            while (listening) {
                val text = next()
                if (text == null && lines.isEmpty()) { Thread.sleep(40); continue }
                live.update { it.copy(thinking = text != null, words = synchronized(flow) { flow.words }) }
                try {
                    if (text != null) summarise(text) else translate()
                    failures = 0
                } catch (_: InterruptedException) { if (text != null) synchronized(flow) { flow.giveBack(text, now()) }; break
                } catch (t: Throwable) {
                    Log.e(TAG, "online", t)
                    if (text != null) synchronized(flow) { flow.giveBack(text, now()) }
                    complain(t.message ?: t.javaClass.simpleName)
                    val before = Settings.prefs.value
                    val wait = if (t is LimitError) minOf(t.seconds, 30) * 1_000 else minOf(15_000L, 1_000L shl minOf(failures, 4))
                    failures++
                    val until = System.currentTimeMillis() + wait
                    live.update { it.copy(thinking = false) }
                    while (listening && !summariseNow && Settings.prefs.value == before && (t is SettingsError || System.currentTimeMillis() < until)) Thread.sleep(100)
                }
                live.update { it.copy(thinking = false) }
            }
        }

        try {
            shared = b
            val source = if (wav != null) WavSource(File(wav)) else MicSource(this)
            live.update { it.copy(phase = Phase.ON, loading = "") }
            work.start()
            source.use { src ->
                val pcm = ShortArray(BLOCK)
                val gain = Gain(mostGain)
                var silenced = false
                var ticks = 0
                while (listening) {
                    src.read(pcm)
                    if (src.silenced != silenced) {
                        silenced = src.silenced
                        live.update { it.copy(silenced = silenced, talking = false, level = 0f) }
                        if (silenced) ear.pause()
                    }
                    if (silenced) continue
                    gain.apply(pcm)
                    ear.send(pcm)
                    if (++ticks % 3 == 0) { val lvl = pcm.maxOf { abs(it.toInt()) } / 32768f; live.update { it.copy(level = lvl) } }
                }
            }
            // The user stopped, maybe right after a good story: finish what was heard.
            live.update { it.copy(phase = Phase.STOPPING, talking = false, level = 0f) }
            ear.close()
            work.join(20_000)
            dead?.let { throw SettingsError(it) }
            if (!work.isAlive) try {
                val end = synchronized(flow) { flow.takeAll() }
                if (end is Flow.Step.Take) if (Settings.prefs.value.direct) line(end.text) else { live.update { it.copy(thinking = true) }; summarise(end.text) }
                while (lines.isNotEmpty()) translate()
            } catch (_: InterruptedException) {
            } catch (t: Throwable) { Log.e(TAG, "last", t); complain(t("Le dernier résumé a échoué : ${t.message}", "The last summary failed: ${t.message}", "El último resumen ha fallado: ${t.message}")) }
        } finally {
            listening = false
            brain = null
            shared = null
            ear.close()
            b.close()
            voice.close()
            if (work.isAlive) work.join(5_000)
            cards.update { l -> if (l.none { it.waiting }) l else l.map { it.copy(waiting = false) } }
        }
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ListenService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle(t("Sobremesa écoute la table", "Sobremesa is listening to the table", "Sobremesa está escuchando la mesa"))
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, t("Arrêter", "Stop", "Parar"), stop).build()).build()
    }

    override fun onDestroy() { listening = false; super.onDestroy() }

    companion object {
        const val TAG = "Sobremesa"
        const val STOP = "stop"
        const val RATE = 16000
        const val BLOCK = 512
        private const val KEEP = 1000
        private const val LONGEST = 15f
        /** Debug only: listen without Gemma. */
        var fake = false
        /** Debug only: a server on the computer in place of the real ones, or another recogniser. */
        var earUrl: String? = null
        var hostUrl: String? = null
        var earModel: String? = null
        /** 1: the sound leaves as the microphone gives it. Not yet shown to help a recogniser on the Internet. */
        var mostGain = 1f
        /** Seconds after which the previous summary says nothing about what comes next. */
        private const val FORGET = 120.0
        val live = MutableStateFlow(Live())
        val cards = MutableStateFlow<List<Card>>(emptyList())
        @Volatile var summariseNow = false
        @Volatile var shared: Summarizer? = null

        /** Adds the useful words under a summary that is already on screen. */
        fun addWords(id: Long) {
            val d = Dico.ready ?: return
            val card = cards.value.find { it.id == id && it.words.isEmpty() && it.from == Lang.ES && it.to == Lang.FR } ?: return
            val found = d.teach(card.original, Carnet::skip)
            Carnet.offered(found)
            if (BuildConfig.DEBUG) Log.i(TAG, "words: " + found.joinToString { "${it.form} > ${it.word.withArticle} = ${it.word.fr}" })
            cards.update { l -> l.map { if (it.id == id) it.copy(words = found) else it } }
        }
        /** The user knows this word: stop showing it. */
        fun forget(w: Word) = cards.update { l -> l.map { c -> if (c.words.any { it.word.key == w.key }) c.copy(words = c.words.filter { it.word.key != w.key }) else c } }
        fun start(c: Context, wav: String? = null, stress: Int = 0) =
            c.startForegroundService(Intent(c, ListenService::class.java).putExtra("wav", wav).putExtra("stress", stress))
        fun stop(c: Context) { c.startService(Intent(c, ListenService::class.java).setAction(STOP)) }
    }
}

private interface PcmSource : AutoCloseable {
    /** Android gave the microphone to another app (a call, the camera) and only sends zeros. */
    val silenced: Boolean get() = false
    fun read(into: ShortArray)
}

private class MicSource(private val c: Context) : PcmSource {
    private var rec = open()

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord {
        val r = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ListenService.RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(ListenService.RATE * 2 * 4).build()
        // The phone lies on the table: always use its own microphone, never the one of the earbuds.
        c.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { r.preferredDevice = it }
        r.startRecording()
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); error(t("le micro est occupé par une autre application", "another app is using the microphone", "otra aplicación está usando el micrófono")) }
        return r
    }

    private var checks = 0
    override var silenced = false
        private set

    override fun read(into: ShortArray) {
        if (checks++ % 30 == 0) silenced = rec.activeRecordingConfiguration?.isClientSilenced == true
        var n = 0
        var retries = 0
        while (n < into.size) {
            val r = rec.read(into, n, into.size - n)
            if (r >= 0) { n += r; continue }
            // The audio system restarted: reopen the microphone instead of ending the evening.
            check(++retries <= 10) { t("le micro s'est coupé ($r)", "the microphone went silent ($r)", "el micrófono se ha cortado ($r)") }
            runCatching { rec.release() }
            Thread.sleep(500L * retries)
            runCatching { rec = open() }
        }
    }

    override fun close() { runCatching { rec.stop() }; runCatching { rec.release() } }
}

/** Debug only: plays a 16 kHz mono WAV at real speed, followed by silence, in place of the microphone. */
private class WavSource(f: File) : PcmSource {
    private val data = f.readBytes()
    private var pos = 44
    private var next = System.nanoTime()
    override fun read(into: ShortArray) {
        next += 512L * 1_000_000_000 / ListenService.RATE
        val ms = (next - System.nanoTime()) / 1_000_000
        if (ms > 0) Thread.sleep(ms)
        for (i in into.indices) {
            into[i] = if (pos + 1 < data.size) ((data[pos].toInt() and 0xff) or (data[pos + 1].toInt() shl 8)).toShort() else 0
            pos += 2
        }
    }
    override fun close() {}
}
