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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

data class Card(val id: Long, val time: Long, val text: String, val forYou: Boolean, val spanish: String)

enum class Phase { OFF, LOADING, ON }

data class Live(
    val phase: Phase = Phase.OFF,
    val loading: String = "",
    val level: Float = 0f,
    val talking: Boolean = false,
    val thinking: Boolean = false,
    val words: Int = 0,
    val heard: String = "",
    val stats: String = "",
    val error: String? = null,
)

class ListenService : Service() {
    private class Chunk(val samples: FloatArray, val start: Double, val end: Double)

    @Volatile private var alive = false
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { alive = false; if (live.value.phase == Phase.OFF) stopSelf(); return START_NOT_STICKY }
        try {
            startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            live.value = Live(error = "Android refuse le micro : ouvre l'application puis réessaie."); stopSelf(); return START_NOT_STICKY
        }
        if (live.value.phase != Phase.OFF) return START_NOT_STICKY
        alive = true
        live.value = Live(Phase.LOADING, "Je prépare l'écoute…")
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sobremesa:listen").apply { acquire(8 * 3600_000L) }
        val wav = if (BuildConfig.DEBUG) intent?.getStringExtra("wav") else null
        thread(name = "sobremesa") {
            var error: String? = null
            try { session(wav) } catch (t: Throwable) {
                Log.e(TAG, "session", t)
                error = if (t is OutOfMemoryError) "Mémoire insuffisante : ferme d'autres applications ou choisis un moteur plus léger."
                else "Arrêt : ${t.message ?: t.javaClass.simpleName}"
            }
            alive = false
            live.value = Live(error = error)
            wake?.let { if (it.isHeld) it.release() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun session(wav: String?) {
        val dir = Models.dir(this)
        val prefs0 = Settings.prefs.value
        val vad = Vad(assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = "silero_vad.onnx", threshold = 0.4f,
            minSilenceDuration = 0.45f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 15f), sampleRate = RATE))
        val ear = OfflineRecognizer(null, OfflineRecognizerConfig(modelConfig = OfflineModelConfig(
            transducer = OfflineTransducerModelConfig(encoder = File(dir, "encoder.int8.onnx").path,
                decoder = File(dir, "decoder.int8.onnx").path, joiner = File(dir, "joiner.int8.onnx").path),
            tokens = File(dir, "tokens.txt").path, modelType = "nemo_transducer", numThreads = 4)))
        var brain: Summarizer? = null
        val voice = Voice(this) { m -> live.update { it.copy(error = m) } }
        val chunks = LinkedBlockingQueue<Chunk>()
        val hearing = AtomicInteger(0)
        var clock = 0.0
        var speaking = false
        val gate = SummaryGate(prefs0.pauseSec.toDouble())
        val gateLock = Any()
        val workers = mutableListOf<Thread>()
        try {
            live.update { it.copy(loading = "Je réveille le traducteur… (jusqu'à une minute la première fois)") }
            val b = Models.brain(prefs0.engine)?.let { GemmaSummarizer(this, it) } ?: GeminiSummarizer()
            brain = b
            if (!alive) return
            live.update { it.copy(phase = Phase.ON, loading = "") }
            Log.i(TAG, "ready engine=${prefs0.engine} on=${b.where}")

            workers += thread(name = "ear") {
                while (alive) {
                    val ch = chunks.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        val t0 = System.nanoTime()
                        val peak = max(ch.samples.maxOf { abs(it) }, 1e-4f)
                        val s = ear.createStream()
                        val text = try {
                            s.acceptWaveform(FloatArray(ch.samples.size) { ch.samples[it] / peak * 0.7f }, RATE)
                            ear.decode(s); ear.getResult(s).text.trim()
                        } finally { s.release() }
                        val ms = (System.nanoTime() - t0) / 1_000_000
                        Log.i(TAG, "heard ${"%.1f".format(ch.end - ch.start)}s in ${ms}ms: $text")
                        val n = synchronized(gateLock) { if (text.isNotEmpty()) gate.onSpeech(text, ch.start, ch.end); gate.words }
                        live.update { it.copy(words = n, heard = text.ifEmpty { it.heard }, stats = "Écoute : ${"%.1f".format(ch.end - ch.start)} s de son en ${"%.1f".format(ms / 1000f)} s") }
                    } catch (t: Throwable) {
                        Log.e(TAG, "ear", t); live.update { it.copy(error = "Écoute : ${t.message}") }
                    } finally { hearing.decrementAndGet() }
                }
            }
            workers += thread(name = "brain") {
                while (alive) {
                    val p = Settings.prefs.value
                    val ask = synchronized(gateLock) {
                        gate.pauseSec = p.pauseSec.toDouble()
                        if (summariseNow) { summariseNow = false; gate.takeNow() } else gate.poll(clock, speaking || hearing.get() > 0)
                    }
                    if (ask == null) { Thread.sleep(100); continue }
                    live.update { it.copy(thinking = true, words = 0) }
                    try {
                        val t0 = System.nanoTime()
                        val raw = b.run(ask, p)
                        val ms = (System.nanoTime() - t0) / 1_000_000
                        Log.i(TAG, "summary forced=${ask.forced} in ${ms}ms: $raw")
                        live.update { it.copy(error = null, stats = "Résumé : ${"%.1f".format(ms / 1000f)} s (${b.where})") }
                        when (val v = Prompt.parse(raw)) {
                            Verdict.Wait -> if (!ask.forced) synchronized(gateLock) { gate.giveBack(ask) }
                            Verdict.Nothing -> {}
                            is Verdict.Say -> {
                                cards.update { (it + Card(System.nanoTime(), System.currentTimeMillis(), v.text, v.forYou, ask.text)).takeLast(300) }
                                if (p.voice) voice.say(if (v.forYou) "Pour toi. ${v.text}" else v.text)
                            }
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "brain", t)
                        // Keep the words: they will go out with the next request.
                        synchronized(gateLock) { if (gate.words < 300) gate.giveBack(ask) }
                        live.update { it.copy(error = t.message ?: t.javaClass.simpleName) }
                        Thread.sleep(1500)
                    }
                    live.update { it.copy(thinking = false, words = synchronized(gateLock) { gate.words }) }
                }
            }

            val source = if (wav != null) WavSource(File(wav)) else MicSource(this)
            source.use { src ->
                var ticks = 0
                var muted = 0L
                var fed = 0L
                val pcm = ShortArray(512)
                while (alive) {
                    if (!src.read(pcm)) break
                    clock += 512.0 / RATE
                    if (voice.leaksIntoMic) { muted += 512; speaking = false; live.update { it.copy(talking = false, level = 0f) }; continue }
                    val f = FloatArray(512) { pcm[it] / 32768f }
                    vad.acceptWaveform(f)
                    fed += 512
                    while (!vad.empty()) {
                        val s = vad.front(); vad.pop()
                        // The voice detector counts only what it was fed; add the time we were muted.
                        val start = (s.start + muted).toDouble() / RATE
                        hearing.incrementAndGet()
                        chunks += Chunk(s.samples, start, start + s.samples.size.toDouble() / RATE)
                    }
                    speaking = vad.isSpeechDetected()
                    if (++ticks % 3 == 0) {
                        val lvl = f.maxOf { abs(it) }
                        live.update { it.copy(level = lvl, talking = speaking) }
                    }
                }
            }
        } finally {
            alive = false
            workers.forEach { it.join(30_000) }
            voice.close()
            if (workers.none { it.isAlive }) { runCatching { brain?.close() }; ear.release(); vad.release() }
        }
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ListenService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle("Sobremesa écoute la table")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build()).build()
    }

    override fun onDestroy() { alive = false; super.onDestroy() }

    companion object {
        const val TAG = "Sobremesa"
        const val STOP = "stop"
        const val RATE = 16000
        val live = MutableStateFlow(Live())
        val cards = MutableStateFlow<List<Card>>(emptyList())
        @Volatile var summariseNow = false
        fun start(c: Context, wav: String? = null) = c.startForegroundService(Intent(c, ListenService::class.java).putExtra("wav", wav))
        fun stop(c: Context) { c.startService(Intent(c, ListenService::class.java).setAction(STOP)) }
    }
}

private interface PcmSource : AutoCloseable { fun read(into: ShortArray): Boolean }

private class MicSource(c: Context) : PcmSource {
    @SuppressLint("MissingPermission")
    private val rec = AudioRecord.Builder()
        .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ListenService.RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
        .setBufferSizeInBytes(ListenService.RATE * 2 * 4).build()

    init {
        // The phone lies on the table: always use its own microphone, never the one of the earbuds.
        c.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.preferredDevice = it }
        rec.startRecording()
        check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "le micro est occupé par une autre application" }
    }

    override fun read(into: ShortArray): Boolean {
        var n = 0
        while (n < into.size) { val r = rec.read(into, n, into.size - n); check(r >= 0) { "le micro s'est coupé ($r)" }; n += r }
        return true
    }
    override fun close() { runCatching { rec.stop() }; rec.release() }
}

/** Debug only: plays a 16 kHz mono WAV at real speed, followed by silence, in place of the microphone. */
private class WavSource(f: File) : PcmSource {
    private val data = f.readBytes()
    private var pos = 44
    private var next = System.nanoTime()
    override fun read(into: ShortArray): Boolean {
        next += 512L * 1_000_000_000 / ListenService.RATE
        val ms = (next - System.nanoTime()) / 1_000_000
        if (ms > 0) Thread.sleep(ms)
        for (i in into.indices) {
            into[i] = if (pos + 1 < data.size) ((data[pos].toInt() and 0xff) or (data[pos + 1].toInt() shl 8)).toShort() else 0
            pos += 2
        }
        return true
    }
    override fun close() {}
}
