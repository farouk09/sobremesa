package app.sobremesa

/**
 * Decides when to sum up when the sound is recognised on the Internet: at a pause, at the end of a sentence,
 * and after [Pace.onlineMax] seconds even if nobody ever stops. Times are in seconds of a clock that never goes back.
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
    /** A sentence already taken before it was final: its end comes too late. */
    private var gone = -1

    val words get() = count(done) + SummaryGate.countWords(open)
    private val empty get() = done.isEmpty() && open.isEmpty()
    private fun count(l: List<String>) = l.sumOf { SummaryGate.countWords(it) }

    /** The sentence being said, still changing. */
    fun partial(turn: Int, text: String, now: Double) {
        if (turn == gone || text.isBlank()) return
        if (empty) since = now
        if (open.isEmpty()) openSince = now
        open = text; this.turn = turn; last = now
    }

    /** Returns false when this sentence was already taken. */
    fun final(turn: Int, text: String, now: Double, called: Boolean = false): Boolean {
        if (turn == gone) return false
        val began = if (open.isEmpty()) now else openSince
        open = ""; cutAt = -1.0
        if (text.isBlank()) return true
        if (done.isEmpty()) since = began
        done += text; last = now
        if (called) this.called = true
        return true
    }

    fun poll(now: Double): Step {
        if (empty) return Step.Nothing
        val n = count(done)
        val age = now - since
        val quiet = now - last
        if (called && done.isNotEmpty()) return takeDone()
        if (n >= MIN && (age >= pace.onlineMax || open.isEmpty() && (quiet >= pace.onlinePause || age >= .7 * pace.onlineMax))) return takeDone()
        if (open.isNotEmpty() && (age >= pace.onlineMax && words >= MIN || quiet >= STUCK)) return cut(now)
        // « Gracias », then nothing: not worth a request.
        if (open.isEmpty() && quiet >= STUCK) done.clear()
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
        if (open.isNotEmpty()) { done += open; gone = turn; open = "" }
        cutAt = -1.0
        return takeDone()
    }

    /** The request failed: keep what was said for the next one. */
    fun giveBack(text: String, now: Double) {
        if (empty) { since = now; last = now }
        val all = (text.split(' ') + done.flatMap { it.split(' ') }).filter { it.isNotEmpty() }
        done.clear()
        done += all.takeLast(SummaryGate.MAX_WORDS).joinToString(" ")
    }

    private companion object {
        const val MIN = 7
        const val LINE = 8.0
        const val STUCK = 8.0
        const val PATIENCE = 1.2
    }
}
