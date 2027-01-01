package app.sobremesa

import kotlin.math.abs

object Words {
    fun count(s: String) = s.split(' ', '\n').count { w -> w.any { it.isLetterOrDigit() } }

    /** As it sounds rather than as it is written: Farouk, Faruk, Farrouk and Faruc are the same. */
    private fun sound(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetter() }
        .replace("ou", "u").replace("oo", "u").replace("ph", "f").replace("qu", "k").replace(Regex("[cq]"), "k").replace('y', 'i').replace("h", "").replace(Regex("(.)\\1+"), "$1")

    private fun same(w: String, name: String): Boolean {
        val a = sound(w)
        return a == name || name.length >= 5 && abs(a.length - name.length) <= 1 && a.firstOrNull() == name[0] && distance(a, name) <= 1
    }

    /** Speech recognition often misspells a foreign first name, so near misses count. */
    fun mentions(text: String, name: String) = places(text, name).isNotEmpty()

    private fun places(text: String, name: String): List<Int> {
        val n = sound(name.trim().substringBefore(' '))
        return if (n.length < 3) emptyList() else text.split(' ', '\n').withIndex().filter { same(it.value, n) }.map { it.index }
    }

    /** « Farouk, ¿quieres pan? » talks to him, « fui con Farouk al mercado » does not: a name somebody calls stands alone. */
    fun calls(text: String, name: String): Boolean {
        val l = text.split(' ', '\n')
        return places(text, name).any { i ->
            val before = l.getOrNull(i - 1)
            (before == null || before.last() in STOPS || sound(before) in HEY) && (i == l.lastIndex || l[i].last() in STOPS)
        }
    }
    private const val STOPS = ",.;:!?…"
    private val HEY = setOf("oie", "ei", "ola", "eh", "e", "i", "dis", "salut", "hola", "ciao", "du", "ola", "ei")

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
