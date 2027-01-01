package app.sobremesa

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Services that write the summaries. They all speak the same protocol, so adding one is adding a line. */
enum class Host(val label: String, val site: String, val url: String, val model: String, val extra: Map<String, Any> = emptyMap()) {
    /** The only free quota that lasts a whole meal: 10,000 « neurons » a day, about nine for each summary. */
    CLOUDFLARE("Cloudflare", "dash.cloudflare.com > Workers AI > REST API", "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1/chat/completions", "@cf/google/gemma-4-26b-a4b-it",
        mapOf("chat_template_kwargs" to JSONObject().put("enable_thinking", false))),
    /** Very fast, but 100 free requests a day. */
    GROQ("Groq", "console.groq.com/keys", "https://api.groq.com/openai/v1/chat/completions", "openai/gpt-oss-120b", mapOf("reasoning_effort" to "low", "include_reasoning" to false)),
    /** 500 free requests a day, often slow to start. */
    GEMINI("Gemini", "aistudio.google.com/apikey", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-3.5-flash-lite", mapOf("reasoning_effort" to "minimal")),
}

/** The settings are wrong: trying again would not help until they change. */
class SettingsError(message: String) : IOException(message)

/** The service wants us to slow down, or the free quota is used up. */
class LimitError(message: String, val seconds: Long) : IOException(message)

/** Writes the summaries and the translations. */
class OnlineBrain(private val address: (Host) -> String = { it.url }) : AutoCloseable {
    val where get() = last?.label ?: "Internet"
    @Volatile private var last: Host? = null
    @Volatile private var closed = false
    @Volatile private var running: Call? = null
    /** Time before the first word of the last answer, in milliseconds. */
    @Volatile var first = 0L
        private set
    private class Rest(val until: Long, val why: IOException, val key: String)
    private val resting = mutableMapOf<Host, Rest>()

    private fun msg(role: String, text: String) = JSONObject().put("role", role).put("content", text)

    private fun talk(b: Brief, text: String) = JSONArray().put(msg("system", Prompt.system(b))).also { l ->
        Prompt.examples(b).forEach { (u, a) -> l.put(msg("user", u)).put(msg("assistant", a)) }
    }.put(msg("user", text))

    /** [before] is the last summary the reader saw, if it is recent. [onPart] receives the answer from its beginning each time. */
    fun sum(passage: String, before: String?, b: Brief, p: Prefs, onPart: (String) -> Unit) = ask(talk(b, Prompt.passage(passage, before)), p, 400, onPart)

    /** Live mode. */
    fun translate(text: String, b: Brief, p: Prefs, onPart: (String) -> Unit) = ask(talk(b, text), p, 500, onPart)

    /** A single question, to translate the sentences of a summary on demand. */
    fun plain(prompt: String, p: Prefs) = ask(JSONArray().put(msg("user", prompt)), p, 1_000, null)
        .ifBlank { throw IOException(t("$where n'a rien répondu", "$where did not answer", "$where no ha respondido")) }

    /** The chosen service first. When it is tired, down or refuses its key, the others whose key is known take over at once. */
    private fun ask(talk: JSONArray, p: Prefs, max: Int, onPart: ((String) -> Unit)?): String {
        val hosts = p.hosts
        if (hosts.isEmpty()) throw SettingsError(t("Il manque ta clé ${p.host.label} dans les réglages.", "Your ${p.host.label} key is missing in the settings.", "Falta tu clave de ${p.host.label} en los ajustes."))
        val problems = mutableListOf<IOException>()
        var silent = false
        for (h in hosts) {
            if (closed) throw InterruptedException()
            val key = p.keys.getValue(h)
            val now = System.nanoTime() / 1_000_000_000
            val rest = resting[h]?.takeIf { it.until > now && it.key == key + p.account }
            if (rest != null) { problems += if (rest.why is LimitError) LimitError(rest.why.message!!, rest.until - now) else rest.why; continue }
            try {
                val text = call(h, key, p.account, talk, max, hosts.size > 1, onPart)
                last = h
                if (text.isNotBlank()) return text
                silent = true // Nothing at all is not « RIEN »: somebody else may have an answer.
            } catch (e: IOException) {
                if (closed) throw InterruptedException()
                problems += e
                // Alone, it is asked again soon; otherwise the next summaries do not wait for it.
                val pause = when { e is LimitError -> e.seconds; e is SettingsError -> 86_400; hosts.size > 1 -> 45; else -> 0 }
                if (pause > 0) resting[h] = Rest(now + pause, e, key + p.account)
            }
        }
        if (silent) return ""
        // A refused key only matters when nobody else can answer.
        throw problems.filterNot { it is SettingsError }.let { l -> l.filterIsInstance<LimitError>().minByOrNull { it.seconds }.takeIf { l.all { it is LimitError } } ?: l.firstOrNull { it !is LimitError } } ?: problems.first()
    }

    private fun limit(h: Host) = t("Limite gratuite de ${h.label} atteinte pour le moment.", "Free ${h.label} limit reached for now.", "Límite gratuito de ${h.label} alcanzado por ahora.")

    private fun call(h: Host, key: String, account: String, talk: JSONArray, max: Int, hurry: Boolean, onPart: ((String) -> Unit)?): String {
        val body = JSONObject().put("model", h.model).put("messages", talk).put("stream", true).put("temperature", .2).put("max_completion_tokens", max)
        h.extra.forEach { (k, v) -> body.put(k, v) }
        val t0 = System.nanoTime()
        var heard = false
        val c = (if (hurry) Net.hurried else Net.client).newCall(Request.Builder().url(address(h).replace("{account}", account)).header("Authorization", "Bearer ${Net.key(key)}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build())
        running = c
        if (closed) throw InterruptedException()
        c.execute().use { r ->
            if (r.code != 200) {
                val err = r.body.string()
                if (r.code == 401 || r.code == 403 || h == Host.CLOUDFLARE && r.code == 404 || "API key not valid" in err || "API_KEY_INVALID" in err)
                    throw SettingsError(t("${h.label} refuse ta clé. Vérifie-la dans les réglages.", "${h.label} refused your key. Check it in the settings.", "${h.label} ha rechazado tu clave. Revísala en los ajustes."))
                // Cloudflare says the same number for « a busy moment » and for « nothing left until tomorrow ».
                if (r.code == 429) throw LimitError(limit(h), (r.header("retry-after")?.toDoubleOrNull()?.toLong() ?: if ("daily" in err) 1_800 else 8).coerceIn(2, 3_600))
                throw IOException(t("${h.label} a répondu ${r.code}", "${h.label} answered ${r.code}", "${h.label} ha respondido ${r.code}"))
            }
            val all = StringBuilder()
            val lines = r.body.source()
            while (true) {
                val line = lines.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data == "[DONE]") break
                val m = JSONObject(data)
                if (m.has("error")) throw IOException(t("${h.label} s'est arrêté en route", "${h.label} stopped halfway", "${h.label} se ha parado a medias"))
                val piece = m.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.let { if (it.isNull("content")) null else it.optString("content") }
                if (piece.isNullOrEmpty()) continue
                if (!heard) { heard = true; first = (System.nanoTime() - t0) / 1_000_000 }
                all.append(piece)
                onPart?.invoke(all.toString())
            }
            return all.toString()
        }
    }

    override fun close() { closed = true; running?.cancel() }
}

/** Says whether each key works, and how fast the service answers from here. */
fun checkKeys(p: Prefs): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>()
    if (p.earKey.isNotBlank()) {
        val t0 = System.nanoTime()
        val answer = java.util.concurrent.LinkedBlockingQueue<Pair<Boolean, String>>()
        val ear = OnlineEar(p.earKey, p.from, "", url = ListenService.earUrl ?: OnlineEar.URL, log = { if (it.startsWith("ear ready")) answer += true to "" }, hear = object : OnlineEar.Listener {
            override fun partial(turn: Int, text: String) {}
            override fun final(turn: Int, text: String) {}
            override fun trouble(message: String?, fatal: Boolean) { if (message != null) answer += false to message }
        })
        ear.send(ShortArray(ListenService.BLOCK * 4))
        val a = answer.poll(12, java.util.concurrent.TimeUnit.SECONDS)
        val ms = (System.nanoTime() - t0) / 1_000_000
        ear.close()
        out += if (a?.first == true) true to t("AssemblyAI : ça marche, connecté en $ms ms", "AssemblyAI: it works, connected in $ms ms", "AssemblyAI: funciona, conectado en $ms ms")
            else false to (a?.second ?: t("AssemblyAI ne répond pas.", "AssemblyAI does not answer.", "AssemblyAI no responde."))
    }
    Host.entries.filter(p::has).forEach { h ->
        val b = OnlineBrain { ListenService.hostUrl ?: it.url }
        val one = p.copy(host = h, keys = mapOf(h to p.keys.getValue(h)))
        out += try {
            b.sum(p.from.heard[2], null, p.brief, one) {} // The second time is the real speed: the connection is open.
            b.sum(p.from.heard[4], null, p.brief, one) {}
            true to t("${h.label} : ça marche, premier mot en ${b.first} ms", "${h.label}: it works, first word in ${b.first} ms", "${h.label}: funciona, primera palabra en ${b.first} ms")
        } catch (e: Exception) { false to (e.message ?: t("${h.label} ne répond pas.", "${h.label} does not answer.", "${h.label} no responde.")) }
    }
    return out
}
