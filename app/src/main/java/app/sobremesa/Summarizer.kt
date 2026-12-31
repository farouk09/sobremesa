package app.sobremesa

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import com.google.ai.edge.litertlm.Engine as LlmEngine

interface Summarizer : AutoCloseable {
    val where: String
    /** Loads the model. Slow, and must return quickly once [close] is called. */
    fun prepare() {}
    /** [onPart] receives the answer while it is being written, from its beginning each time. */
    fun run(text: String, b: Brief, p: Prefs, onPart: ((String) -> Unit)? = null): String
    /** A single question without examples, used to translate sentences on demand. */
    fun plain(prompt: String, p: Prefs): String
}

/** The settings are wrong: trying again would not help until they change. */
class SettingsError(message: String) : IOException(message)

class Gemma(c: Context, path: String) : AutoCloseable {
    private val trying = gpuMark(c)
    private val engine: LlmEngine
    val where: String
    private var base: Conversation? = null
    private var baseKey = ""

    init {
        fun open(b: Backend) = LlmEngine(EngineConfig(modelPath = path, backend = b, maxNumTokens = 2048, cacheDir = c.cacheDir.path))
            .also { e -> try { e.initialize() } catch (t: Throwable) { runCatching { e.close() }; throw t } }
        var name = "GPU"
        // On some phones the GPU driver crashes or fails on the first request. The mark is still there then: use the processor this time.
        val failed = trying.delete()
        engine = try { if (failed) throw IOException("failed last time"); trying.createNewFile(); open(Backend.GPU()) } catch (t: Throwable) {
            Log.w(ListenService.TAG, "no GPU: ${t.message}")
            trying.delete(); name = "CPU"; open(Backend.CPU(threadCount = 4))
        }
        where = name
    }

    private val greedy = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0)

    /** The instructions and examples are read once; each request then starts from a copy, which is much faster. */
    fun run(text: String, b: Brief, onPart: ((String) -> Unit)? = null): String {
        val key = b.toString()
        val from = base?.takeIf { baseKey == key } ?: run {
            base?.close(); base = null
            engine.createConversation(ConversationConfig(
                systemInstruction = Contents.of(Prompt.system(b)),
                initialMessages = Prompt.examples(b).flatMap { (u, a) -> listOf(Message.user(u), Message.model(a)) },
                samplerConfig = greedy,
                prefillPrefaceOnInit = true,
                maxOutputToken = b.maxTokens,
            )).also { base = it; baseKey = key }
        }
        return from.clone().use { talk ->
            if (onPart == null) talk.sendMessage(text).toString()
            else StringBuilder().also { all -> runBlocking { talk.sendMessageAsync(text).collect { all.append(it.toString()); onPart(all.toString()) } } }.toString()
        }.also { trying.delete() }
    }

    fun plain(prompt: String): String =
        engine.createConversation(ConversationConfig(samplerConfig = greedy, maxOutputToken = 600)).use { it.sendMessage(prompt).toString() }.also { trying.delete() }

    override fun close() { runCatching { base?.close() }; engine.close() }

    companion object { fun gpuMark(c: Context) = File(c.cacheDir, "gpu-try") }
}

class GeminiSummarizer : Summarizer {
    override val where = "Internet"
    @Volatile private var closed = false

    private fun part(t: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t)))

    override fun run(text: String, b: Brief, p: Prefs, onPart: ((String) -> Unit)?): String {
        val contents = JSONArray()
        Prompt.examples(b).forEach { (u, a) -> contents.put(part(u).put("role", "user")).put(part(a).put("role", "model")) }
        contents.put(part(text).put("role", "user"))
        return call(JSONObject().put("systemInstruction", part(Prompt.system(b))).put("contents", contents), p)
            // Refused or empty: asking the same thing again would not help.
            ?: if (b.direct) "" else t("Gemini n'a rien voulu dire de ce passage.", "Gemini would not say anything about this passage.", "Gemini no ha querido decir nada de este fragmento.")
    }

    override fun plain(prompt: String, p: Prefs) = call(JSONObject().put("contents", JSONArray().put(part(prompt).put("role", "user"))), p) ?: throw IOException(t("Gemini n'a rien répondu", "Gemini did not answer", "Gemini no ha respondido"))

    private fun call(body: JSONObject, p: Prefs): String? {
        if (closed) throw InterruptedException()
        if (p.apiKey.isBlank()) throw SettingsError(t("Il manque ta clé Gemini dans les réglages.", "Your Gemini key is missing in the settings.", "Falta tu clave de Gemini en los ajustes."))
        body.put("generationConfig", JSONObject().put("maxOutputTokens", 900)
            .put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal")))
        val con = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            .openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 8_000
            con.readTimeout = 20_000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("x-goog-api-key", p.apiKey.trim())
            con.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = con.responseCode
            if (code != 200) {
                val err = con.errorStream?.bufferedReader()?.readText().orEmpty()
                if ("API_KEY_INVALID" in err || code == 401 || code == 403) throw SettingsError(t("La clé Gemini est refusée. Vérifie-la dans les réglages.", "The Gemini key was refused. Check it in the settings.", "Google ha rechazado la clave de Gemini. Revísala en los ajustes."))
                throw IOException(when {
                    code == 429 -> t("Limite gratuite de Gemini atteinte. Repasse sur un moteur du téléphone.", "Free Gemini limit reached. Switch back to an engine on the phone.", "Límite gratuito de Gemini alcanzado. Vuelve a un motor del móvil.")
                    else -> t("Gemini a répondu $code", "Gemini answered $code", "Gemini ha respondido $code")
                })
            }
            val parts = JSONObject(con.inputStream.bufferedReader().readText()).optJSONArray("candidates")
                ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return null
            return (0 until parts.length()).map { parts.getJSONObject(it) }.filterNot { it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }.ifBlank { null }
        } finally { con.disconnect() }
    }

    override fun close() { closed = true }
}

/** Debug only: stands in for Gemma in the emulator, which cannot run it. */
class FakeSummarizer : Summarizer {
    override val where = "essai"
    override fun run(text: String, b: Brief, p: Prefs, onPart: ((String) -> Unit)?): String {
        val out = text.split(' ').map { it.reversed() }
        out.indices.forEach { Thread.sleep(1200L / out.size); onPart?.invoke(out.take(it + 1).joinToString(" ")) }
        return out.joinToString(" ")
    }
    override fun plain(prompt: String, p: Prefs) = run(prompt, p.brief, p)
    override fun close() {}
}
