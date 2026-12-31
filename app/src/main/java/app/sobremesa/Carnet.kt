package app.sobremesa

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A word or a sentence the user chose to keep. */
data class Note(val id: String, val front: String, val back: String, val detail: String, val lang: Lang, val step: Int = 0, val due: Long = 0) {
    /** The interval grows each time the answer was known, and starts again when it was not. */
    fun answered(known: Boolean, now: Long): Note =
        if (known && step > 0 && now < due) this // Reviewed early: that proves nothing yet.
        else if (known) copy(step = step + 1, due = now + DAYS[minOf(step, DAYS.size - 1)] * DAY) else copy(step = 0, due = now + 10 * 60_000L)
    companion object { const val DAY = 86_400_000L; val DAYS = listOf(1, 3, 7, 16, 35, 90) }
}

/** What stays on the phone between two evenings: the kept notes, and which dictionary words were already shown. Never the conversations. */
object Carnet {
    private lateinit var file: AtomicFile
    private val flow = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = flow
    private val known = mutableSetOf<String>()
    private val shown = mutableMapOf<String, Int>()

    @Synchronized fun init(c: Context) {
        file = AtomicFile(File(c.filesDir, "carnet.json"))
        if (!file.baseFile.exists()) return
        try {
            val o = JSONObject(String(file.readFully()))
            flow.value = o.getJSONArray("notes").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map {
                Note(it.getString("id"), it.getString("front"), it.getString("back"), it.optString("detail"), Lang.entries.find { l -> l.name == it.optString("lang") } ?: Lang.ES, it.optInt("step"), it.optLong("due"))
            }
            o.getJSONArray("known").let { a -> repeat(a.length()) { known += a.getString(it) } }
            o.getJSONObject("shown").let { s -> s.keys().forEach { shown[it] = s.getInt(it) } }
        } catch (e: Exception) {
            // Keep the unreadable file aside rather than overwriting somebody's notes.
            Log.e(ListenService.TAG, "carnet", e); file.baseFile.copyTo(File(c.filesDir, "carnet-illisible.json"), overwrite = true)
        }
    }

    private fun save() {
        val o = JSONObject()
            .put("notes", JSONArray(flow.value.map { JSONObject().put("id", it.id).put("front", it.front).put("back", it.back).put("detail", it.detail).put("lang", it.lang.name).put("step", it.step).put("due", it.due) }))
            .put("known", JSONArray(known.toList())).put("shown", JSONObject(shown as Map<*, *>))
        val out = file.startWrite()
        try { out.write(o.toString().toByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); Log.e(ListenService.TAG, "carnet", e) }
    }

    @Synchronized fun toggle(n: Note) { flow.value = if (flow.value.any { it.id == n.id }) flow.value.filter { it.id != n.id } else flow.value + n; save() }
    @Synchronized fun answer(id: String, ok: Boolean) { flow.value = flow.value.map { if (it.id == id) it.answered(ok, System.currentTimeMillis()) else it }; save() }
    @Synchronized fun knows(w: Word) { known += w.key; flow.value = flow.value.filter { it.id != w.key }; save() }
    /** A word is offered twice at most, unless the user keeps it. */
    @Synchronized fun skip(w: Word) = w.key in known || (shown[w.key] ?: 0) >= 2 || flow.value.any { it.id == w.key }
    @Synchronized fun offered(l: List<Found>) { if (l.isEmpty()) return; l.forEach { shown.merge(it.word.key, 1, Int::plus) }; save() }

    fun of(w: Word) = Note(w.key, w.withArticle, w.fr, w.nature, Lang.ES)
    fun of(sentence: String, meaning: String, from: Lang) = Note("p:$sentence", sentence, meaning, "", from)
}
