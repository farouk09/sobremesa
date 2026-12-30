package app.sobremesa

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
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
    fun run(ask: SummaryGate.Ask, p: Prefs): String
}

class GemmaSummarizer(c: Context, model: ModelFile) : Summarizer {
    private val engine: LlmEngine
    override val where: String

    init {
        val path = Models.file(c, model).path
        fun open(b: Backend) = LlmEngine(EngineConfig(modelPath = path, backend = b, maxNumTokens = 2048, cacheDir = c.cacheDir.path))
            .also { e -> try { e.initialize() } catch (t: Throwable) { runCatching { e.close() }; throw t } }
        var name = "GPU"
        engine = try {
            if (isEmulator()) throw IllegalStateException("émulateur") else open(Backend.GPU())
        } catch (_: Throwable) { name = "CPU"; open(Backend.CPU()) }
        where = name
    }

    private fun isEmulator() = android.os.Build.HARDWARE in setOf("ranchu", "goldfish")

    override fun run(ask: SummaryGate.Ask, p: Prefs): String {
        val cfg = ConversationConfig(
            systemInstruction = Contents.of(Prompt.system(p.name, p.detail)),
            initialMessages = Prompt.examples(p.name, p.detail).flatMap { (u, a) -> listOf(Message.user(u), Message.model(a)) },
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
            maxOutputToken = p.detail.maxTokens,
        )
        return engine.createConversation(cfg).use { it.sendMessage(Prompt.user(ask)).toString() }
    }

    override fun close() = engine.close()
}

class GeminiSummarizer : Summarizer {
    override val where = "Internet"

    override fun run(ask: SummaryGate.Ask, p: Prefs): String {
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
                throw IOException(when {
                    "API_KEY_INVALID" in err || code == 403 -> "La clé Gemini est refusée. Vérifie-la dans les réglages."
                    code == 429 -> "Limite gratuite de Gemini atteinte. Repasse sur un moteur du téléphone."
                    else -> "Gemini a répondu $code"
                })
            }
            val parts = JSONObject(con.inputStream.bufferedReader().readText()).optJSONArray("candidates")
                ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
            return (0 until parts.length()).map { parts.getJSONObject(it) }.filterNot { it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }
        } finally { con.disconnect() }
    }

    override fun close() {}
}
