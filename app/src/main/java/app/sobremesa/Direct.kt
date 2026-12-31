package app.sobremesa

import java.text.Normalizer

/** One recognised word and the second where it starts. */
class Said(val text: String, val start: Float)

/**
 * Live mode: the recogniser reads the open sentence again and again while people talk. This decides when a
 * sentence is really over, so that it is translated once, without waiting for a pause at the table.
 */
object Direct {
    /** Below this, the recogniser guesses, sometimes in another language. */
    const val MIN_SECONDS = 1.5
    private const val STEP = 0.7
    private const val OLD = 3.0
    private const val LONG = 9.0
    private const val TOO_LONG = 13.0

    /** The recogniser gives pieces of words; a leading space starts a new one. */
    fun words(tokens: Array<String>, starts: FloatArray): List<Said> {
        val out = mutableListOf<Said>()
        for (i in 0 until minOf(tokens.size, starts.size)) {
            val t = tokens[i].replace('▁', ' ')
            if (t.isBlank()) { if (t.isNotEmpty()) out += Said("", starts[i]); continue }
            if (t.startsWith(' ') || out.isEmpty()) out += Said(t.trim(), starts[i])
            else out.last().let { out[out.lastIndex] = Said(it.text + t, it.start) }
        }
        return out.filter { it.text.isNotEmpty() }
    }

    fun text(words: List<Said>) = words.joinToString(" ") { it.text }

    /** Seconds of new sound before reading again: a slow or hot phone reads less often instead of falling behind. */
    fun step(lastReadSeconds: Double) = maxOf(STEP, lastReadSeconds * 2.5)

    /**
     * How many words at the start of [now] are settled: a whole sentence, read twice the same way, with at least
     * two more words after it. What was said [OLD] seconds ago will not be heard any better. When nobody ever ends a sentence, a comma is enough, then anything read twice.
     */
    fun settled(before: List<Said>, now: List<Said>, seconds: Double, from: Lang = Lang.ES): Int {
        var same = 0
        while (same < minOf(before.size, now.size) && alike(before[same].text, now[same].text)) same++
        val most = minOf(same, now.size - 2)
        for (i in now.size - 2 downTo 1) if ((i <= most || now[i].start <= seconds - OLD) && ends(now[i - 1].text, from)) return i
        if (seconds >= LONG) for (i in most downTo 4) if (now[i - 1].text.last() in ",;:") return i
        return if (seconds >= TOO_LONG && most >= 6) most else 0
    }

    /** « 3. Februar », « Sr. García », « M. Dupont »: a full stop that ends nothing. */
    private fun ends(w: String, from: Lang) = w.last() in "?!…" || w.last() == '.' && !SHORT.matches(w) && !(from == Lang.DE && w.length <= 3 && w[0].isDigit())
    private val SHORT = Regex("(\\p{L}|Sr|Sra|Srta|Dr|Dra|Don|Mr|Mrs|Ms|St|Hr|Fr|Mme|Mlle|Sig|Dott|Prof|Dhr|Mevr)\\.", RegexOption.IGNORE_CASE)

    /** Capitals, punctuation and « 10 » for « diez » change from one reading to the next: that is still the same word. */
    private fun alike(a: String, b: String) = plain(a) == plain(b) || a.any(Char::isDigit) != b.any(Char::isDigit)

    private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }

    /** The small model sometimes copies the sentence instead of translating it. Short ones may really be alike. */
    fun copied(source: String, translation: String): Boolean {
        val from = source.split(' ').map(::plain).toSet()
        val to = translation.split(' ').map(::plain).filter { it.isNotEmpty() }.distinct()
        return to.size >= 5 && to.count { it in from } > .8 * to.size
    }
}

/** What someone is saying now. The microphone adds to it while the recogniser reads it. */
class Utterance(first: List<FloatArray>) {
    private val parts = ArrayDeque(first)
    private var size = first.sumOf { it.size }
    @Volatile var done = false
        private set

    @Synchronized fun add(block: FloatArray) { parts += block; size += block.size }
    fun end() { done = true }
    val length: Int @Synchronized get() = size
    @Synchronized fun samples(): FloatArray {
        val all = FloatArray(size)
        var at = 0
        parts.forEach { it.copyInto(all, at); at += it.size }
        return all
    }
    /** Forgets the start, once it has been settled. */
    @Synchronized fun drop(samples: Int) {
        val rest = samples().let { it.copyOfRange(samples.coerceIn(0, it.size), it.size) }
        parts.clear(); parts += rest; size = rest.size
    }
}
