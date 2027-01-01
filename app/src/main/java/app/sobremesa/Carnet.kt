package app.sobremesa

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Three ways to meet a card again, from the easiest to the one that counts: saying it oneself. */
enum class Drill { UNDERSTAND, FILL, SAY }

/**
 * A word or a sentence to learn. [key] is the part of the sentence worth remembering; [dinner] says where it was heard;
 * [auto] when the app chose it.
 */
data class Note(val id: String, val front: String, val back: String, val detail: String, val lang: Lang, val step: Int = 0, val due: Long = 0,
    val key: String = "", val dinner: Long = 0, val auto: Boolean = false) {
    /** What to do with this card now. [others]: the notebook, where the wrong answers come from. */
    fun drill(others: List<Note>) = when {
        step == 0 -> Drill.UNDERSTAND
        step <= 2 && wrong(others).size >= 2 -> Drill.FILL
        step == 1 -> Drill.UNDERSTAND
        else -> Drill.SAY
    }
    /** Expressions of other sentences, that could not be mistaken for the right one. */
    fun wrong(others: List<Note>) = if (key.isEmpty()) emptyList() else
        others.filter { it.lang == lang && it.key.isNotEmpty() && !it.key.equals(key, true) && !front.contains(it.key, true) }.map { it.key }.distinctBy { it.lowercase() }
    /** The sentence around the part to find. */
    val around get() = front.indexOf(key, ignoreCase = true).let { if (key.isEmpty() || it < 0) null else front.substring(0, it) to front.substring(it + key.length) }

    /** The interval grows each time the answer was known, and starts again when it was not. */
    fun answered(known: Boolean, now: Long): Note =
        if (known && step > 0 && now < due) this // Reviewed early: that proves nothing yet.
        else if (known) copy(step = step + 1, due = now + DAYS[minOf(step, DAYS.size - 1)] * DAY) else copy(step = 0, due = now + 10 * 60_000L)
    companion object { const val DAY = 86_400_000L; val DAYS = listOf(1, 3, 7, 16, 35, 90) }
}

/** The notebook. The app fills it during the dinners, and the user adds or removes what they like. */
object Carnet {
    private lateinit var file: AtomicFile
    private val flow = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = flow
    private val known = mutableSetOf<String>()

    @Synchronized fun init(c: Context) {
        file = AtomicFile(File(c.filesDir, "carnet.json"))
        if (!file.baseFile.exists()) return
        try {
            val o = JSONObject(String(file.readFully()))
            flow.value = o.getJSONArray("notes").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map {
                Note(it.getString("id"), it.getString("front"), it.getString("back"), it.optString("detail"), Lang.entries.find { l -> l.name == it.optString("lang") } ?: Lang.ES, it.optInt("step"), it.optLong("due"), it.optString("key"), it.optLong("dinner"), it.optBoolean("auto"))
            }
            o.getJSONArray("known").let { a -> repeat(a.length()) { known += a.getString(it).let { k -> if (k.startsWith("#")) k else trace(k) } } }
        } catch (e: Exception) {
            // Keep the unreadable file aside rather than overwriting somebody's notes.
            Log.e(ListenService.TAG, "carnet", e); file.baseFile.copyTo(File(c.filesDir, "carnet-illisible.json"), overwrite = true)
        }
    }

    private fun save() {
        val o = JSONObject()
            .put("notes", JSONArray(flow.value.map { JSONObject().put("id", it.id).put("front", it.front).put("back", it.back).put("detail", it.detail).put("lang", it.lang.name).put("step", it.step).put("due", it.due).put("key", it.key).put("dinner", it.dinner).put("auto", it.auto) }))
            .put("known", JSONArray(known.toList()))
        val out = file.startWrite()
        try { out.write(o.toString().toByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); Log.e(ListenService.TAG, "carnet", e) }
    }

    @Synchronized fun toggle(n: Note) { flow.value = if (flow.value.any { it.id == n.id }) flow.value.filter { it.id != n.id } else flow.value + n; save() }
    @Synchronized fun answer(id: String, ok: Boolean) { flow.value = flow.value.map { if (it.id == id) it.answered(ok, System.currentTimeMillis()) else it }; save() }
    @Synchronized fun knows(w: Word) { known += trace(w.key); flow.value = flow.value.filter { it.id != w.key }; save() }
    /** Adds what the app chose, except what is already there or was once refused. Returns how many are new. */
    @Synchronized fun collect(l: List<Note>): Int {
        val new = l.filter { n -> trace(n.id) !in known && refused(n) !in known && flow.value.none { it.id == n.id || it.key.isNotEmpty() && it.lang == n.lang && it.key.equals(n.key, true) } }
        if (new.isNotEmpty()) { flow.value += new; save() }
        return new.size
    }
    /** Gone for good: the app will not choose it again. */
    @Synchronized fun refuse(n: Note) { known += trace(n.id); if (n.key.isNotEmpty()) known += refused(n); flow.value = flow.value.filter { it.id != n.id }; save() }
    private fun refused(n: Note) = trace("k:${n.lang}:${n.key.lowercase()}")
    /** Enough to recognise a sentence that was removed, without keeping what somebody said. */
    private fun trace(s: String) = "#" + java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** What to review now: first what would be forgotten, then a few new ones. Never a pile that discourages. */
    fun session(notes: List<Note>, now: Long): List<Note> {
        val (new, old) = notes.filter { it.due <= now }.partition { it.step == 0 && it.due == 0L }
        return (old.sortedBy { it.due }.take(SESSION - minOf(NEW, new.size)) + new.sortedByDescending { it.dinner }.take(NEW))
    }
    const val SESSION = 12
    private const val NEW = 5

    fun of(w: Word) = Note(w.key, w.withArticle, w.fr, w.nature, Lang.ES)
    fun of(sentence: String, meaning: String, from: Lang) = Note("p:$sentence", sentence, meaning, "", from)
}
