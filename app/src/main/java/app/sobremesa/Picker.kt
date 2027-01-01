package app.sobremesa

import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Fills the notebook during the dinner: now and then, the writer picks a sentence worth learning in what was said. */
class Picker(private val dinner: Long, private val brain: OnlineBrain = OnlineBrain { ListenService.hostUrl ?: it.url }) : AutoCloseable {
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "picker").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val said = StringBuilder()
    private var langs: Pair<Lang, Lang>? = null

    /** [text] is what people said, without the letters of the voices. */
    @Synchronized fun add(text: String, p: Prefs) {
        if (!p.collect) return
        if (langs != p.from to p.to) { said.clear(); langs = p.from to p.to }
        said.append(text).append('\n')
        if (Words.count(said.toString()) >= ENOUGH) pick(p)
    }

    private fun pick(p: Prefs) {
        val text = said.toString().trim(); said.clear()
        if (Words.count(text) < 20) return
        work.execute {
            try {
                val notes = Carnet.notes.value
                val left = PER_DINNER - notes.count { it.dinner == dinner && it.auto }
                if (left <= 0) return@execute
                val raw = brain.plain(Prompt.pick(text, p.from, p.to, notes.filter { it.lang == p.from && it.key.isNotEmpty() }.takeLast(25).map { it.key }), p)
                val found = Prompt.parsePicks(raw, text).take(minOf(PER_PICK, left)).map { Note("p:${it.said}", it.said, it.meaning, it.why, p.from, key = it.key, dinner = dinner, auto = true) }
                val kept = Carnet.collect(found)
                if (BuildConfig.DEBUG) Log.i(ListenService.TAG, "picked: $kept of ${raw.replace('\n', '/')}")
            } catch (e: Throwable) { Log.w(ListenService.TAG, "picker", e) } // Learning can wait, the dinner cannot.
        }
    }

    /** The dinner is over: look at what is left. Takes some seconds. */
    fun finish(p: Prefs) { synchronized(this) { if (p.collect) pick(p) }; work.shutdown(); work.awaitTermination(40, TimeUnit.SECONDS) }
    override fun close() { brain.close(); work.shutdownNow() }

    companion object {
        private const val ENOUGH = 300 // Words: about two minutes of a lively table.
        private const val PER_PICK = 2
        private const val PER_DINNER = 8
    }
}
