package app.sobremesa

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What the list of dinners shows: [id] is when it began. */
data class Dinner(val id: Long, val end: Long = id, val title: String = "", val count: Int = 0)

/**
 * Every dinner is one file on the phone, kept until the user deletes it: a first line with what the list shows, then the cards.
 * The cards of the dinner going on are in [ListenService.cards].
 */
object Dinners {
    private var dir: File? = null
    private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "dinners").apply { isDaemon = true } }
    private val waiting = AtomicBoolean()
    private val flow = MutableStateFlow<List<Dinner>>(emptyList())
    /** The latest first. */
    val all: StateFlow<List<Dinner>> = flow
    private val now_ = MutableStateFlow(Dinner(0))
    val now: StateFlow<Dinner> = now_

    fun init(c: Context) = init(File(c.filesDir, "dinners"))

    @Synchronized fun init(d: File, time: Long = System.currentTimeMillis()) {
        dir = d.apply { mkdirs() }
        flow.value = d.listFiles().orEmpty().filter { it.name.endsWith(EXT) }.mapNotNull { f ->
            runCatching { f.useLines { head(JSONObject(it.first())) } }.onFailure { Log.e(ListenService.TAG, "dinner ${f.name}", it) }.getOrNull()
        }.sortedByDescending { it.id }
        // The app was closed for a moment: the table is still the same, unless the user had just asked for a new dinner.
        val mark = runCatching { File(d, LAST).readText().trim().split(' ').map { it.toLong() } }.getOrNull()
        val last = mark?.firstOrNull()
        val open = if (last == null) flow.value.maxByOrNull { it.end } else flow.value.find { it.id == last }
        chosen = mark?.getOrNull(1) ?: 0
        now_.value = Dinner(if (open == null && last != null && time - last in 0 until GAP) last else time)
        if (open != null && time - maxOf(open.end, chosen) < GAP) show(open, chosen)
    }

    /** When the user went back to this dinner, or 0. However old it is, it stays on the table for some hours from then on. */
    private var chosen = 0L

    private fun show(d: Dinner, at: Long = 0) { val l = if (d.count > 0) cards(d.id) else emptyList(); now_.value = d; ListenService.cards.value = l; mark(at) }
    /** Remembers which dinner is on the table, in case the app is closed. */
    private fun mark(at: Long) { chosen = at; runCatching { File(dir, LAST).writeText("${now_.value.id} $at") } }

    private fun file(id: Long) = File(dir, "$id$EXT")
    private fun head(o: JSONObject) = Dinner(o.getLong("id"), o.getLong("end"), o.optString("title"), o.optInt("count"))

    /** Just before listening: after some hours it is another dinner, even if nobody said so. */
    @Synchronized fun begin(time: Long = System.currentTimeMillis()) {
        val last = ListenService.cards.value.lastOrNull()?.time
        if (last == null) { if (now_.value.count == 0) { now_.value = Dinner(time); mark(0) } } else if (time - maxOf(last, chosen) >= GAP) fresh(time)
    }

    /** An empty table. The dinner before it stays in the list. */
    @Synchronized fun fresh(time: Long = System.currentTimeMillis()) {
        save()
        show(Dinner(maxOf(time, now_.value.id + 1)))
    }

    /** Goes on with an earlier dinner. */
    @Synchronized fun resume(id: Long, time: Long = System.currentTimeMillis()) {
        save()
        val d = flow.value.find { it.id == id } ?: return
        if (id != now_.value.id) show(d, time) else mark(time)
    }

    @Synchronized fun cards(id: Long): List<Card> = if (id == now_.value.id && ListenService.cards.value.isNotEmpty()) ListenService.cards.value else try {
        val a = JSONArray(file(id).readText().substringAfter('\n'))
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            fun lang(k: String) = Lang.entries.find { it.name == o.optString(k) } ?: Lang.ES
            Card(o.getLong("id"), o.getLong("time"), o.optString("text"), o.optBoolean("you"), o.optString("said"), lang("from"), lang("to"), direct = o.optBoolean("direct"))
        }
    } catch (e: Exception) { Log.e(ListenService.TAG, "dinner $id", e); emptyList() }

    /** Writes at most every few seconds, and never makes the table wait. */
    fun saveSoon() { if (waiting.compareAndSet(false, true)) clock.schedule({ waiting.set(false); save() }, 5, TimeUnit.SECONDS) }

    @Synchronized fun save() {
        if (dir == null) return
        val cards = ListenService.cards.value.filter { it.text.isNotEmpty() || it.original.isNotEmpty() }
        if (cards.isEmpty()) return
        val d = now_.value.copy(end = cards.last().time, count = cards.size)
        if (write(d, cards)) now_.value = d
    }

    private fun write(d: Dinner, cards: List<Card>): Boolean {
        val o = JSONObject().put("id", d.id).put("end", d.end).put("title", d.title).put("count", d.count)
        val list = JSONArray(cards.map { JSONObject().put("id", it.id).put("time", it.time).put("text", it.text).put("you", it.forYou).put("said", it.original).put("from", it.from.name).put("to", it.to.name).put("direct", it.direct) })
        // Written apart, then put in place at once: a dead battery never leaves half a dinner.
        try { File(dir, "${d.id}.new").let { it.writeText("$o\n$list"); Files.move(it.toPath(), file(d.id).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) } }
        catch (e: Exception) { Log.e(ListenService.TAG, "dinner", e); return false }
        flow.update { l -> (l.filter { it.id != d.id } + d).sortedByDescending { it.id } }
        return true
    }

    @Synchronized fun name(id: Long, title: String) {
        if (id == now_.value.id) { now_.update { it.copy(title = title) }; save() }
        else flow.value.find { it.id == id }?.let { d -> cards(id).takeIf { it.isNotEmpty() }?.let { write(d.copy(title = title), it) } }
    }

    @Synchronized fun delete(id: Long) {
        file(id).delete()
        flow.update { l -> l.filter { it.id != id } }
        if (id == now_.value.id) show(Dinner(maxOf(System.currentTimeMillis(), id + 1)))
    }

    /** Four hours without a word: the next one belongs to another dinner. */
    const val GAP = 4 * 3_600_000L
    private const val LAST = "last"
    private const val EXT = ".jsonl"
}
