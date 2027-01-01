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
import java.io.File
import java.io.IOException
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
