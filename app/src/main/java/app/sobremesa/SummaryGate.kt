package app.sobremesa

/** Decides *when* to summarise, so that people get to finish their story. Times are in seconds of audio. */
class SummaryGate(
    var pauseSec: Double = 1.8,
    private val minWords: Int = 12,
    private val softWords: Int = 80,
    private val softAgeSec: Double = 40.0,
    private val hardWords: Int = 140,
    private val hardAgeSec: Double = 65.0,
    private val idleSec: Double = 6.0,
) {
    data class Ask(val text: String, val forced: Boolean, val start: Double = 0.0)

    private val buffer = mutableListOf<String>()
    private var bufferStart = 0.0
    private var lastSpeechEnd = 0.0
    private var freshSinceAsk = false

    val words: Int get() = buffer.sumOf { countWords(it) }

    fun onSpeech(text: String, start: Double, end: Double) {
        if (buffer.isEmpty()) bufferStart = start
        buffer += text
        lastSpeechEnd = maxOf(lastSpeechEnd, end)
        freshSinceAsk = true
    }

    /** [speaking] is true while someone talks or a segment is still being transcribed. */
    fun poll(now: Double, speaking: Boolean): Ask? {
        if (buffer.isEmpty() || !freshSinceAsk) return null
        val silence = if (speaking) 0.0 else now - lastSpeechEnd
        val age = lastSpeechEnd - bufferStart
        val full = words >= hardWords || age >= hardAgeSec
        // Nobody pauses: ask anyway, but the model may still answer "wait, the story is not over".
        val long = words >= softWords || age >= softAgeSec
        val idle = silence >= idleSec
        val pause = silence >= pauseSec && words >= minWords
        return if (full || idle || pause || long) take(full || idle) else null
    }

    fun takeNow(): Ask? = if (buffer.isEmpty()) null else take(true)

    /** The model judged that the story is not finished: keep what was said and wait for more. */
    fun giveBack(ask: Ask) {
        val hadNewSpeech = buffer.isNotEmpty()
        buffer.add(0, ask.text)
        bufferStart = ask.start
        freshSinceAsk = hadNewSpeech
    }

    fun clear() { buffer.clear(); freshSinceAsk = false }

    private fun take(forced: Boolean): Ask {
        val ask = Ask(buffer.joinToString(" "), forced, bufferStart)
        buffer.clear()
        freshSinceAsk = false
        return ask
    }

    companion object {
        fun countWords(s: String) = s.split(' ', '\n').count { w -> w.any { it.isLetterOrDigit() } }
    }
}
