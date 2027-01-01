package app.sobremesa

/**
 * Decides when to sum up: at a pause, at the end of a sentence,
 * and after [Pace.maxSec] seconds even if nobody ever stops. Times are in seconds of a clock that never goes back.
 */
class Flow(var pace: Pace) {
    sealed interface Step {
        data object Nothing : Step
        /** Nobody stops: ask for the final text of the sentence being said. */
        data object Cut : Step
        data class Take(val text: String) : Step
    }

    private val done = mutableListOf<String>()
    private var open = ""
    private var turn = -1
    private var openSince = 0.0
    private var since = 0.0
    private var last = 0.0
    private var cutAt = -1.0
    private var called = false
    /** A sentence taken before its end, and how many of its words: only what comes after them is still new. */
    private var gone = -1
    private var goneWords = 0

    val words get() = count(done) + Words.count(open)
    /** Someone is in the middle of a sentence. */
    val midSentence get() = open.isNotEmpty()
    private val empty get() = done.isEmpty() && open.isEmpty()
    private fun count(l: List<String>) = l.sumOf { Words.count(it) }

    private fun parts(s: String) = s.split(' ').filter { it.isNotEmpty() }
    private fun fresh(turn: Int, text: String) = if (turn == gone) parts(text).drop(goneWords).joinToString(" ") else text

    /** The sentence being said, still changing. */
    fun partial(turn: Int, said: String, now: Double) {
        val text = fresh(turn, said)
        if (text.isBlank()) return
        if (empty) since = now
        if (open.isEmpty()) openSince = now
        open = text; this.turn = turn; last = now
    }

    /** Returns what is new in this sentence. */
    fun final(turn: Int, said: String, now: Double, called: Boolean = false): String {
        val text = fresh(turn, said)
        if (turn == gone) gone = -1
        val began = if (open.isEmpty()) now else openSince
        open = ""; cutAt = -1.0
        if (text.isBlank()) return ""
        if (done.isEmpty()) since = began
        done += text; last = now
        if (called) this.called = true
        return text
    }

    fun poll(now: Double): Step {
        if (empty) return Step.Nothing
        val n = count(done)
        val age = now - since
        val quiet = now - last
        if (called && done.isNotEmpty()) return takeDone()
        if (n >= MIN && (age >= pace.maxSec || open.isEmpty() && (quiet >= pace.pauseSec || age >= .7 * pace.maxSec))) return takeDone()
        if (open.isNotEmpty() && (age >= pace.maxSec && words >= MIN || quiet >= STUCK)) return cut(now)
        // « Gracias », then nothing: not worth a request. « Nos vamos a las nueve » is.
        if (open.isEmpty() && quiet >= STUCK) { if (n >= SHORT) return takeDone(); done.clear() }
        return Step.Nothing
    }

    /** Live mode: sentences are translated as they end, and a very long one is cut. */
    fun pollLine(now: Double): Step = if (done.isNotEmpty()) takeDone() else if (open.isNotEmpty() && (now - openSince >= LINE || now - last >= STUCK)) cut(now) else Step.Nothing

    private fun cut(now: Double): Step {
        if (cutAt < 0) { cutAt = now; return Step.Cut }
        return if (now - cutAt >= PATIENCE) takeAll() else Step.Nothing
    }

    private fun takeDone(): Step {
        val text = done.joinToString(" ")
        done.clear(); called = false
        since = openSince
        return Step.Take(text)
    }

    /** Everything, even the sentence that is not finished. */
    fun takeAll(): Step {
        if (empty) return Step.Nothing
        if (open.isNotEmpty()) {
            val n = parts(open).size
            if (gone == turn) goneWords += n else { gone = turn; goneWords = n }
            done += open; open = ""
        }
        cutAt = -1.0
        return takeDone()
    }

    /** Only the sentences that are over. */
    fun over(): String? = if (done.isEmpty()) null else (takeDone() as Step.Take).text

    /** The request failed: what was said leaves again with the next one, however short it is. */
    fun giveBack(text: String, now: Double) {
        if (empty) { since = now; last = now }
        val all = (text.split(' ') + done.flatMap { it.split(' ') }).filter { it.isNotEmpty() }
        done.clear()
        done += all.takeLast(MAX_WORDS).joinToString(" ")
        called = true
    }

    companion object {
        const val MAX_WORDS = 380
        private const val MIN = 7
        private const val SHORT = 4
        private const val LINE = 8.0
        private const val STUCK = 8.0
        private const val PATIENCE = 1.2
    }
}
