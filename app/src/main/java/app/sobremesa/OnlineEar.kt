package app.sobremesa

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One connection pool for everything: a connection that is already open answers sooner. */
object Net {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    }
    /** When somebody else can answer, a service that stays silent is not waited for. */
    val hurried: OkHttpClient by lazy { client.newBuilder().readTimeout(5, TimeUnit.SECONDS).build() }
    /** What a key may contain; anything else would be refused, or worse, shown in an error. */
    fun key(s: String) = s.filter { it in '!'..'~' }
}

/**
 * Sends the sound to AssemblyAI without ever stopping, and receives the text while people talk.
 * After a cut it connects again by itself, and sends again what had not been understood yet.
 */
class OnlineEar(
    private val key: String, private val from: Lang, private val name: String,
    private val url: String = URL, private val model: String = MODEL, private val quietest: Double = .1,
    /** Also tell the voices apart: see [Voices]. AssemblyAI charges a little more for it. */
    private val apart: Boolean = false,
    /** Debug only: other parameters, to compare them. Null removes one. */
    private val extra: Map<String, String?> = emptyMap(),
    private val log: (String) -> Unit = {}, private val hear: Listener,
) : AutoCloseable {
    interface Listener {
        fun partial(turn: Int, text: String)
        fun final(turn: Int, text: String)
        /** Null once everything works again. [fatal]: trying again would not help. */
        fun trouble(message: String?, fatal: Boolean)
    }

    private enum class State { IDLE, CONNECTING, READY, CLOSING, DEAD }

    private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "online-ear").apply { isDaemon = true } }
    private val client = Net.client.newBuilder().pingInterval(8, TimeUnit.SECONDS).build()
    private var state = State.IDLE
    private var socket: WebSocket? = null
    private var session = 0
    private var failures = 0
    private val frame = ByteArray(FRAME)
    private var filled = 0
    private val kept = ArrayDeque<ByteArray>()
    /** Sent, but not yet answered with words: [first] is the number of the first of these frames in this session. */
    private val sent = ArrayDeque<ByteArray>()
    private var first = 0
    /** The sentence being said, for each session: an old one may still be ending while the next has begun. */
    private val open = mutableMapOf<Int, Pair<Int, String>>()
    private var leaving = 0
    private val voices = Voices()
    private val ended = CountDownLatch(1)

    private fun request(): Request {
        val u = url.replaceFirst("ws", "http").toHttpUrl().newBuilder()
            .addQueryParameter("speech_model", model).addQueryParameter("sample_rate", "${ListenService.RATE}").addQueryParameter("encoding", "pcm_s16le")
            .addQueryParameter("mode", "max_accuracy").addQueryParameter("vad_threshold", "$quietest")
            .addQueryParameter("language_codes", JSONArray().put(from.locale.language).toString())
            .addQueryParameter("prompt", "Casual family dinner conversation in ${from.locale.getDisplayLanguage(java.util.Locale.ENGLISH)}. Several people around a table, some of them far from the microphone.")
            .addQueryParameter("inactivity_timeout", "30") // The session is paid for as long as it is open.
        if (apart) u.addQueryParameter("speaker_labels", "true")
        if (name.isNotBlank()) u.addQueryParameter("keyterms_prompt", JSONArray().put(name.trim().take(50)).toString())
        extra.forEach { (k, v) -> u.removeAllQueryParameters(k); if (v != null) u.addQueryParameter(k, v) }
        return Request.Builder().url(u.build()).header("Authorization", Net.key(key)).build()
    }

    /** 16 kHz mono samples. Connects at the first call, and again after [pause]. */
    @Synchronized fun send(pcm: ShortArray) {
        if (state == State.DEAD || state == State.CLOSING) return
        for (s in pcm) {
            frame[filled++] = s.toInt().toByte(); frame[filled++] = (s.toInt() shr 8).toByte()
            if (filled == FRAME) { kept += frame.copyOf(); filled = 0 }
        }
        // The server hardly catches up: keeping more would only make everything late.
        while (kept.size > KEEP) kept.removeFirst()
        if (state == State.IDLE) connect()
        drain()
    }

    private fun drain() {
        val s = socket ?: return
        if (state != State.READY) return
        while (kept.isNotEmpty() && s.queueSize() < 64_000) {
            val f = kept.removeFirst()
            if (!s.send(f.toByteString())) { kept.addFirst(f); return }
            sent += f
            while (sent.size > AGAIN) { sent.removeFirst(); first++ }
        }
    }

    private fun connect() {
        state = State.CONNECTING
        val mine = ++session
        sent.clear(); first = 0
        val req = try { request() } catch (e: IllegalArgumentException) { state = State.DEAD; return hear.trouble(refused, true) }
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = message(mine, JSONObject(text))
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); lost(mine, code, reason) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(mine, response?.code ?: 0, t.message.orEmpty())
        })
        later(12_000) { if (mine == session && state == State.CONNECTING) socket?.cancel() }
    }

    private fun later(ms: Long, what: () -> Unit) { runCatching { clock.schedule({ synchronized(this) { what() } }, ms, TimeUnit.MILLISECONDS) } }

    /** Everything up to the last word is understood; the rest would have to be said again after a cut. */
    private fun understood(m: JSONObject) {
        val words = m.optJSONArray("words")
        val end = words?.optJSONObject(words.length() - 1)?.optInt("end", -1) ?: -1
        if (end < 0) { first += sent.size; sent.clear(); return }
        while (sent.isNotEmpty() && (first + 1) * FRAME_MS <= end) { sent.removeFirst(); first++ }
    }

    private fun message(mine: Int, m: JSONObject) {
        // The listener is called without the lock: it may take its own.
        val say: (() -> Unit)? = synchronized(this) {
            if (mine != session && mine != leaving) return
            when (m.optString("type")) {
                "Begin" -> {
                    log("ear ready: ${m.optJSONObject("configuration")}")
                    val again = failures > 0
                    failures = 0
                    if (mine == session && state == State.CONNECTING) state = State.READY
                    drain()
                    if (again) ({ hear.trouble(null, false) }) else null
                }
                "Turn" -> {
                    val id = mine * 100_000 + m.optInt("turn_order")
                    val text = voices.mark(mine, m)
                    if (mine == session && text.isNotEmpty()) understood(m)
                    if (m.optBoolean("end_of_turn")) { open.remove(mine); ({ hear.final(id, text) }) }
                    else if (text.isNotEmpty()) { open[mine] = id to text; ({ hear.partial(id, text) }) } else null
                }
                "Error" -> { problem = m.optString("error"); null }
                "Termination" -> { if (mine == session) ended.countDown(); null }
                else -> null
            }
        }
        say?.invoke()
    }

    private var problem = ""
    private val refused get() = t("AssemblyAI refuse ta clé. Vérifie-la dans les réglages.", "AssemblyAI refused your key. Check it in the settings.", "AssemblyAI ha rechazado tu clave. Revísala en los ajustes.")

    private fun lost(mine: Int, code: Int, reason: String) {
        val calls = mutableListOf<() -> Unit>()
        synchronized(this) {
            if (mine == leaving) { leaving = 0; return@synchronized open.remove(mine)?.let { (id, text) -> calls += { hear.final(id, text) } } }
            if (mine != session) return
            session++ // Anything more from this connection is ignored.
            val why = problem.ifEmpty { reason }; problem = ""
            log("ear lost: $code $why")
            socket = null
            // What was being said would be lost: keep it as it is.
            open.remove(mine)?.let { (id, text) -> calls += { hear.final(id, text) } }
            sent.reversed().forEach { kept.addFirst(it) }; sent.clear()
            if (state == State.CLOSING || state == State.DEAD) { ended.countDown() }
            else {
                val broke = "nsufficient funds" in why
                if (code == 401 || code == 403 || broke || code == 1008 && "oo many" !in why) {
                    state = State.DEAD
                    val text = if (broke) t("Ton crédit AssemblyAI est épuisé.", "Your AssemblyAI credit is used up.", "Se ha agotado tu crédito de AssemblyAI.") else refused
                    calls += { hear.trouble(text, true) }
                } else {
                    state = State.CONNECTING
                    val wait = if (code == 1008) 20_000L else minOf(8_000L, 400L shl minOf(failures, 5))
                    if (++failures > 1) calls += { hear.trouble(t("Pas de connexion. Je réessaie.", "No connection. Trying again.", "Sin conexión. Lo intento otra vez."), false) }
                    val at = session
                    later(wait) { if (at == session && state == State.CONNECTING) connect() }
                }
            }
        }
        calls.forEach { it() }
    }

    /** Ends the sentence being said at once. */
    @Synchronized fun cut() { if (state == State.READY) socket?.send("""{"type":"ForceEndpoint"}""") }

    /** Another app took the microphone: an open session would be paid for nothing. The last sentence still arrives. */
    @Synchronized fun pause() {
        if (state != State.READY && state != State.CONNECTING) return
        if (state == State.READY) drain()
        val s = socket
        if (state == State.READY && s != null) { leaving = session; s.send(END); later(4_000) { s.cancel() } } else s?.cancel()
        session++
        socket = null; state = State.IDLE; filled = 0; kept.clear(); sent.clear()
    }

    /** Waits a little for the end of the last sentence. */
    override fun close() {
        val s = synchronized(this) {
            val was = state
            if (was == State.READY) drain()
            state = State.CLOSING
            socket.takeIf { was == State.READY }?.also { it.send(END) }
        }
        val polite = s != null && ended.await(3, TimeUnit.SECONDS)
        synchronized(this) { state = State.DEAD; session++; socket?.let { if (!polite || !it.close(1000, null)) it.cancel() }; socket = null }
        val rest = synchronized(this) { open.values.toList().also { open.clear() } }
        rest.forEach { hear.final(it.first, it.second) }
        clock.shutdownNow()
    }

    companion object {
        /** The European servers of AssemblyAI. */
        const val URL = "wss://streaming.eu.assemblyai.com/v3/ws"
        const val MODEL = "assemblyai-stt-3-7-realtime"
        private const val END = """{"type":"Terminate"}"""
        private const val FRAME = 3_072 // 96 ms; the server accepts 20 to 1,000.
        private const val FRAME_MS = 96
        private const val KEEP = 156 // Fifteen seconds.
        private const val AGAIN = 62 // Six seconds: catching up takes four times longer than what is sent again.
    }
}
