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
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import com.google.ai.edge.litertlm.Engine as LlmEngine

interface Summarizer : AutoCloseable {
    val where: String
    /** Loads the model. Slow, and must return quickly once [close] is called. */
    fun prepare() {}
    fun run(ask: SummaryGate.Ask, p: Prefs): String
}

/** The settings are wrong: trying again would not help until they change. */
class SettingsError(message: String) : IOException(message)

class Gemma(c: Context, path: String) : AutoCloseable {
    private val engine: LlmEngine
    val where: String
    private var base: Conversation? = null
    private var baseKey = ""

    init {
        fun open(b: Backend) = LlmEngine(EngineConfig(modelPath = path, backend = b, maxNumTokens = 2048, cacheDir = c.cacheDir.path))
            .also { e -> try { e.initialize() } catch (t: Throwable) { runCatching { e.close() }; throw t } }
        var name = "GPU"
        engine = try { open(Backend.GPU()) } catch (t: Throwable) {
            Log.w(ListenService.TAG, "no GPU: ${t.message}")
            name = "CPU"; open(Backend.CPU(threadCount = 4))
        }
        where = name
    }

    /** The instructions and examples are read once; each request then starts from a copy, which is much faster. */
    fun run(text: String, name: String, detail: Detail): String {
        val key = "$name/$detail"
        val from = base?.takeIf { baseKey == key } ?: run {
            base?.close(); base = null
            engine.createConversation(ConversationConfig(
                systemInstruction = Contents.of(Prompt.system(name, detail)),
                initialMessages = Prompt.examples(name, detail).flatMap { (u, a) -> listOf(Message.user(u), Message.model(a)) },
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                prefillPrefaceOnInit = true,
                maxOutputToken = detail.maxTokens,
            )).also { base = it; baseKey = key }
        }
        return from.clone().use { it.sendMessage(text).toString() }
    }

    override fun close() { runCatching { base?.close() }; engine.close() }
}

class GeminiSummarizer : Summarizer {
    override val where = "Internet"

    override fun run(ask: SummaryGate.Ask, p: Prefs): String {
        if (p.apiKey.isBlank()) throw SettingsError("Il manque ta clé Gemini dans les réglages.")
        fun part(t: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t)))
        val contents = JSONArray()
        Prompt.examples(p.name, p.detail).forEach { (u, a) -> contents.put(part(u).put("role", "user")).put(part(a).put("role", "model")) }
        contents.put(part(Prompt.user(ask)).put("role", "user"))
        val body = JSONObject().put("systemInstruction", part(Prompt.system(p.name, p.detail))).put("contents", contents)
            .put("generationConfig", JSONObject().put("maxOutputTokens", 600)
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
                if ("API_KEY_INVALID" in err || code == 401 || code == 403) throw SettingsError("La clé Gemini est refusée. Vérifie-la dans les réglages.")
                throw IOException(when {
                    code == 429 -> "Limite gratuite de Gemini atteinte. Repasse sur un moteur du téléphone."
                    else -> "Gemini a répondu $code"
                })
            }
            val parts = JSONObject(con.inputStream.bufferedReader().readText()).optJSONArray("candidates")
                ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: throw IOException("Gemini n'a rien répondu")
            return (0 until parts.length()).map { parts.getJSONObject(it) }.filterNot { it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }
        } finally { con.disconnect() }
    }

    override fun close() {}
}
