package app.sobremesa

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.LinkedBlockingDeque
import kotlin.concurrent.thread
import kotlin.math.abs

/** A summary, or in live mode one sentence: [waiting] until its translation arrives, empty if it never does. */
data class Card(val id: Long, val time: Long, val text: String, val forYou: Boolean, val original: String, val from: Lang, val to: Lang,
    val direct: Boolean = false, val waiting: Boolean = false)

enum class Phase { OFF, LOADING, ON, STOPPING }

data class Live(
    val phase: Phase = Phase.OFF,
    val loading: String = "",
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
    /** Turns false when the user stops: the microphone closes, then what was already heard is summarised. */
    @Volatile private var listening = false
    @Volatile private var brain: OnlineBrain? = null

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            listening = false
            when (live.value.phase) {
                Phase.OFF -> if (busy.get() == 0) stopSelf(startId)
                Phase.LOADING -> {}
                Phase.ON -> live.update { it.copy(phase = Phase.STOPPING, talking = false) }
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
        busy.incrementAndGet()
        live.value = Live(Phase.LOADING, t("Je prépare l'écoute", "Getting ready to listen", "Me preparo para escuchar"))
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sobremesa:listen").apply { acquire(8 * 3600_000L) }
        val wav = if (BuildConfig.DEBUG) intent?.getStringExtra("wav") else null
        thread(name = "sobremesa") {
            var error: String? = null
            try { session(wav) } catch (_: InterruptedException) {
            } catch (t: Throwable) {
                Log.e(TAG, "session", t)
                error = if (t is SettingsError) t.message else t("L'écoute s'est arrêtée : ${t.message ?: t.javaClass.simpleName}", "Listening stopped: ${t.message ?: t.javaClass.simpleName}", "La escucha se ha parado: ${t.message ?: t.javaClass.simpleName}")
            }
            val last = tidy; tidy = null
            val main = Handler(Looper.getMainLooper())
            main.post {
                listening = false
                live.value = Live(error = error ?: live.value.error)
                level.value = 0f
                if (last != null) getSystemService(NotificationManager::class.java).notify(1, note(tidying = true))
            }
            // The table is free again, but Android must not freeze the app before the title and the last sentences are there.
            last?.join(60_000)
            main.post {
                if (wake.isHeld) wake.release()
                if (busy.decrementAndGet() == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    /** Sessions that still have something to do, and what the last one left to do. */
    private val busy = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var tidy: Thread? = null

    /** The sound leaves without a break, and the summaries are written meanwhile. Nothing is computed on the phone. */
    private fun session(wav: String?) {
        val prefs0 = Settings.prefs.value
        if (prefs0.earKey.isBlank()) throw SettingsError(t("Il manque ta clé AssemblyAI dans les réglages.", "Your AssemblyAI key is missing in the settings.", "Falta tu clave de AssemblyAI en los ajustes."))
        if (Host.entries.none(prefs0::has)) throw SettingsError(t("Il manque une clé pour le résumé dans les réglages.", "A key for the summaries is missing in the settings.", "Falta una clave para los resúmenes en los ajustes."))
        val b = OnlineBrain { hostUrl ?: it.url }
        brain = b
        val voice = Voice(this) { m -> live.update { it.copy(error = m) } }
        val flow = Flow(prefs0.pace) // Also the lock for itself.
        val lines = LinkedBlockingDeque<Card>()
        Dinners.begin()
        val dinner = Dinners.now.value.id
        val picker = Picker(dinner)
        fun now() = System.nanoTime() / 1e9
        fun debug(s: String) { if (BuildConfig.DEBUG) Log.i(TAG, s) }
        summariseNow = false
        var complaint: String? = null
        fun works(l: Live) = if (l.error != null && l.error == complaint) l.copy(error = null) else l
        fun complain(m: String) { complaint = m; live.update { it.copy(error = m) } }

        fun line(text: String) {
            if (text.none { it.isLetter() }) return
            val p = Settings.prefs.value
            val card = Card(System.nanoTime(), System.currentTimeMillis(), "", Words.calls(Voices.plain(text), p.name), Voices.script(text), p.from, p.to, direct = true, waiting = true)
            cards.update { it + card }
            Dinners.saveSoon()
            lines += card
            while (lines.size > 12) { val old = lines.poll() ?: break; cards.update { l -> l.map { if (it.id == old.id) it.copy(waiting = false) else it } } }
        }

        var dead: String? = null
        val ear = OnlineEar(prefs0.earKey, prefs0.from, prefs0.name, url = earUrl ?: OnlineEar.URL, model = earModel ?: OnlineEar.MODEL, apart = prefs0.voices, log = ::debug, hear = object : OnlineEar.Listener {
            override fun partial(turn: Int, text: String) {
                val direct = Settings.prefs.value.direct
                val n = synchronized(flow) { flow.partial(turn, text, now()); flow.words }
                val plain = Voices.plain(text)
                live.update { it.copy(words = n, talking = true, notice = "", heard = plain, saying = if (direct) plain else "") }
            }
            override fun final(turn: Int, text: String) {
                val plain = Voices.plain(text)
                debug("final: ${Voices.script(text)}")
                val p = Settings.prefs.value
                val n = synchronized(flow) {
                    val before = if (p.direct) flow.over() else null // Said before the change of mode: shown first.
                    val fresh = flow.final(turn, text, now(), Words.mentions(plain, p.name))
                    if (p.direct) { before?.let(::line); flow.over(); line(fresh) }
                    flow.words
                }
                live.update { it.copy(words = n, talking = false, heard = plain.ifEmpty { it.heard }, saying = "") }
            }
            override fun trouble(message: String?, fatal: Boolean) {
                debug("ear: $message")
                if (message == null) live.update { works(it) } else complain(message)
                if (fatal) { dead = message; listening = false }
            }
        })

        var seen: String? = null // The last summary, for the next one.
        var seenAt = 0.0
        fun summarise(passage: String) {
            val text = Voices.script(passage)
            val p = Settings.prefs.value
            val id = System.nanoTime()
            // The writer only learns the first name when somebody said it.
            val called = Words.mentions(Voices.plain(text), p.name)
            val before = seen?.takeIf { now() - seenAt < FORGET }
            fun show(v: Verdict.Say) {
                val card = Card(id, System.currentTimeMillis(), v.text, v.forYou, text, p.from, p.to)
                cards.update { l -> if (l.any { it.id == id }) l.map { if (it.id == id) card.copy(time = it.time) else it } else l + card }
            }
            val t0 = System.nanoTime()
            val raw = try { b.sum(text, before, p.brief.copy(name = if (called) p.name else "", voices = prefs0.voices), p) { part -> Prompt.shown(part, called)?.let(::show) } }
                catch (t: Throwable) { cards.update { l -> l.filter { it.id != id } }; throw t }
            val ms = (System.nanoTime() - t0) / 1_000_000
            debug("summary words=${Words.count(text)} first=${b.first}ms in ${ms}ms (${b.where}) before=${before != null}: $text > $raw")
            live.update { works(it).copy(stats = t("Résumé", "Summary", "Resumen") + " : ${"%.1f".format(b.first / 1000f)} s, ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            picker.add(Voices.plain(text), p)
            val v = Prompt.parse(raw, called)
            if (v !is Verdict.Say) { cards.update { l -> l.filter { it.id != id } }; return }
            show(v)
            seen = v.text; seenAt = now()
            Dinners.saveSoon()
            if (Settings.prefs.value.voice) voice.say(if (v.forYou) "${p.to.calling} ${v.text}" else v.text)
        }

        fun translate() {
            val batch = mutableListOf(lines.poll() ?: return)
            while (batch.sumOf { Words.count(it.original) } < 60) batch += lines.peek()?.takeIf { it.from == batch[0].from && it.to == batch[0].to }?.also { lines.poll() } ?: break
            val p = Settings.prefs.value
            val one = batch[0].copy(original = Voices.join(batch.map { it.original }), forYou = batch.any { it.forYou })
            val rest = batch.drop(1).map { it.id }.toSet()
            fun show(text: String, waiting: Boolean) = cards.update { l -> l.filter { it.id !in rest }.map { if (it.id == one.id) one.copy(text = text, waiting = waiting) else it } }
            val t0 = System.nanoTime()
            val text = try { b.translate(one.original, p.brief.copy(direct = true, voices = prefs0.voices, from = one.from, to = one.to), p) { show(Voices.tidy(it.trim()), true) }.let { Voices.tidy(it.trim()) } }
                catch (t: Throwable) { show("", true); lines.addFirst(one); throw t }
            val ms = (System.nanoTime() - t0) / 1_000_000
            debug("direct lines=${batch.size} first=${b.first}ms in ${ms}ms (${b.where}), waiting=${lines.size}: ${one.original} > $text")
            show(text, false)
            Dinners.saveSoon(); picker.add(Voices.plain(one.original), p)
            live.update { works(it).copy(stats = t("Traduction", "Translation", "Traducción") + " : ${"%.1f".format(b.first / 1000f)} s, ${"%.1f".format(ms / 1000f)} s (${b.where})") }
            if (text.isNotEmpty() && Settings.prefs.value.voice) voice.say(Voices.plain(text))
        }

        /** What to do now: a passage to sum up, or null. */
        fun next(): String? {
            val p = Settings.prefs.value
            val manual = summariseNow
            if (manual) summariseNow = false
            val step = synchronized(flow) {
                flow.pace = p.pace
                when { manual -> { if (flow.midSentence) ear.cut(); flow.takeAll() }; p.direct -> flow.pollLine(now()); else -> flow.poll(now()) }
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
                if (text == null && lines.isEmpty()) {
                    val n = synchronized(flow) { flow.words }
                    if (n != live.value.words) live.update { it.copy(words = n) }
                    Thread.sleep(60); continue
                }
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
            val source = if (wav != null) WavSource(File(wav)) else MicSource(this)
            live.update { it.copy(phase = Phase.ON, loading = "") }
            work.start()
            source.use { src ->
                val pcm = ShortArray(BLOCK)
                val gain = Gain(mostGain)
                var silenced = false
                var ticks = 0
                var loudest = 0
                while (listening) {
                    src.read(pcm)
                    if (src.silenced != silenced) {
                        silenced = src.silenced
                        live.update { it.copy(silenced = silenced, talking = false) }
                        if (silenced) ear.pause()
                    }
                    if (silenced) continue
                    gain.apply(pcm)
                    ear.send(pcm)
                    loudest = maxOf(loudest, pcm.maxOf { abs(it.toInt()) })
                    if (++ticks % 6 == 0) { level.value = (loudest / 32768f * 25).toInt() / 25f; loudest = 0 }
                }
            }
            // The user stopped, maybe right after a good story: finish what was heard.
            live.update { it.copy(phase = Phase.STOPPING, talking = false) }
            ear.close()
            work.join(20_000)
            if (!work.isAlive) try {
                val end = synchronized(flow) { flow.takeAll() }
                if (end is Flow.Step.Take) if (Settings.prefs.value.direct) line(end.text) else { live.update { it.copy(thinking = true) }; summarise(end.text) }
                while (lines.isNotEmpty()) translate()
            } catch (_: InterruptedException) {
            } catch (t: Throwable) { Log.e(TAG, "last", t); if (dead == null) complain(t("Le dernier résumé a échoué : ${t.message}", "The last summary failed: ${t.message}", "El último resumen ha fallado: ${t.message}")) }
            dead?.let { throw SettingsError(it) }
        } finally {
            listening = false
            brain = null
            ear.close()
            b.close()
            Dinners.save()
            // The table is free again at once: the notebook and the title come a few seconds later.
            tidy = thread(name = "after-dinner", isDaemon = true) { picker.use { nameDinner(dinner); it.finish(Settings.prefs.value) } }
            voice.close()
            if (work.isAlive) work.join(5_000)
            cards.update { l -> if (l.none { it.waiting }) l else l.map { it.copy(waiting = false) } }
        }
    }

    /** A title to find it again. Nothing depends on it, so a failure stays silent. */
    private fun nameDinner(id: Long) {
        val p = Settings.prefs.value
        val said = Dinners.cards(id).map { Voices.plain(it.text) }.filter { it.isNotEmpty() }
        if (said.size < 2) return
        runCatching { OnlineBrain { hostUrl ?: it.url }.use { b -> Prompt.parseTitle(b.plain(Prompt.title(said, p.to), p)) }.takeIf { it.isNotEmpty() }?.let { Dinners.name(id, it) } }.onFailure { Log.w(TAG, "title", it) }
    }

    private fun note(tidying: Boolean = false): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ListenService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentIntent(open).setOngoing(true)
            .setContentTitle(if (tidying) t("Sobremesa range le dîner", "Sobremesa is putting the dinner away", "Sobremesa está guardando la cena") else t("Sobremesa écoute la table", "Sobremesa is listening to the table", "Sobremesa está escuchando la mesa"))
            .apply { if (!tidying) addAction(Notification.Action.Builder(null, t("Arrêter", "Stop", "Parar"), stop).build()) }.build()
    }

    override fun onDestroy() { listening = false; super.onDestroy() }

    companion object {
        const val TAG = "Sobremesa"
        const val STOP = "stop"
        const val RATE = 16000
        const val BLOCK = 512
        /** Debug only: a server on the computer in place of the real ones, or another recogniser. */
        var earUrl: String? = null
        var hostUrl: String? = null
        var earModel: String? = null
        /** How much a quiet voice is raised. Without it, AssemblyAI lost whole passages of a voice 30 dB lower. */
        var mostGain = 8f
        /** Seconds after which the previous summary says nothing about what comes next. */
        private const val FORGET = 120.0
        val live = MutableStateFlow(Live())
        /** How loud it is now. Apart, because it changes all the time and only the plate shows it. */
        val level = MutableStateFlow(0f)
        val cards = MutableStateFlow<List<Card>>(emptyList())
        @Volatile var summariseNow = false

        fun start(c: Context, wav: String? = null) = c.startForegroundService(Intent(c, ListenService::class.java).putExtra("wav", wav))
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
