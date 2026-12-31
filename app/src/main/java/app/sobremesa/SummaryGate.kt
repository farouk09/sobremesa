package app.sobremesa

/** Decides *when* to summarise, so that people get to finish their story. Times are in seconds of audio heard. */
class SummaryGate(var pace: Pace = Pace.PATIENT) {
    data class Ask(val text: String, val forced: Boolean, val start: Double = 0.0)

    private val buffer = mutableListOf<String>()
    private var bufferStart = 0.0
    private var lastSpeechEnd = 0.0
    private var fresh = false
    private var urgent = false
    private var lastChance = false

    val words: Int get() = buffer.sumOf { countWords(it) }

    /** The fast pace never lets the model ask for the rest of the story. */
    private val hurried get() = pace == Pace.FAST
    private val maxWords get() = maxOf(45.0, 140 * pace.maxSec / 65)

    /** [urgent]: the listener's name was heard, so the answer is needed right after this sentence. */
    fun onSpeech(text: String, start: Double, end: Double, urgent: Boolean = false) {
        if (buffer.isEmpty()) bufferStart = start
        buffer += text
        lastSpeechEnd = maxOf(lastSpeechEnd, end)
        fresh = true
        if (urgent) this.urgent = true
    }

    /** [speaking] is true while someone talks or a segment is still being transcribed. */
    fun poll(now: Double, speaking: Boolean): Ask? {
        if (buffer.isEmpty()) return null
        val silence = if (speaking) 0.0 else now - lastSpeechEnd
        val idle = silence >= if (hurried) IDLE / 2 else IDLE
        // The model asked to wait but nobody said anything more: one last request, forced.
        if (!fresh) return if (lastChance && idle) take(true) else null
        val age = now - bufferStart
        val full = words >= maxWords || age >= pace.maxSec
        // Nobody pauses: ask anyway, but the model may still answer "wait, the story is not over".
        val long = words >= .57 * maxWords || age >= .6 * pace.maxSec
        val pause = silence >= pace.pauseSec && words >= if (hurried) 8 else 12
        val called = urgent && silence >= 0.8
        return if (full || idle || pause || called || long && !hurried) take(full || idle || hurried) else null
    }

    fun takeNow(): Ask? = if (buffer.isEmpty()) null else take(true)

    /** The story is not finished, or the request failed: keep what was said, up to [MAX_WORDS]. */
    fun giveBack(ask: Ask, failed: Boolean = false) {
        val more = buffer.isNotEmpty()
        val all = (listOf(ask.text) + buffer).joinToString(" ").split(' ').filter { it.isNotEmpty() }
        buffer.clear()
        buffer += all.takeLast(MAX_WORDS).joinToString(" ")
        bufferStart = ask.start
        fresh = more || failed // A failed request must be tried again even if nobody speaks.
        lastChance = !ask.forced
    }

    private fun take(forced: Boolean): Ask {
        val ask = Ask(buffer.joinToString(" "), forced, bufferStart)
        buffer.clear()
        fresh = false; urgent = false; lastChance = false
        return ask
    }

    companion object {
        private const val IDLE = 6.0
        const val MAX_WORDS = 380
        fun countWords(s: String) = s.split(' ', '\n').count { w -> w.any { it.isLetterOrDigit() } }

        private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetter() }

        /** Speech recognition often misspells a foreign first name, so near misses count. */
        fun mentions(text: String, name: String): Boolean {
            val n = plain(name)
            if (n.length < 3) return false
            val slack = when { n.length >= 6 -> 2; n.length >= 4 -> 1; else -> 0 }
            return text.split(' ').any { w -> val p = plain(w); kotlin.math.abs(p.length - n.length) <= slack && p.firstOrNull() == n[0] && distance(p, n) <= slack }
        }

        fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val next = IntArray(b.length + 1); next[0] = i
                for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                row = next
            }
            return row[b.length]
        }
    }
}
