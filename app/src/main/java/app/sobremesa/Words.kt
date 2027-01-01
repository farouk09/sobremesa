package app.sobremesa

import kotlin.math.abs

object Words {
    fun count(s: String) = s.split(' ', '\n').count { w -> w.any { it.isLetterOrDigit() } }

    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetter() }

    /** As it sounds rather than as it is written: Farouk, Faruk, Farrouk and Faruc are the same. */
    private fun sound(s: String) = plain(s)
        .replace("ou", "u").replace("oo", "u").replace("ph", "f").replace("qu", "k").replace(Regex("[cq]"), "k").replace('y', 'i').replace("h", "").replace(Regex("(.)\\1+"), "$1")

    private fun same(w: String, name: String): Boolean {
        // A short name is close to too many words (Ali, allí): only another way to write it counts (Anna, Ana).
        if (name.length < 5) return plain(w).let { it == name || it.length >= 3 && short(it) == short(name) }
        val a = sound(w); val n = sound(name)
        // Another last vowel is another word: Clara, claro; Julie, Julio.
        if (a.length == n.length && a != n && a.dropLast(1) == n.dropLast(1) && a.last() in VOWELS && n.last() in VOWELS) return false
        return a == n || n.length >= 5 && abs(a.length - n.length) <= 1 && a.firstOrNull() == n[0] && distance(a, n) <= 1
    }

    private fun short(s: String) = s.replace("nn", "n").replace("mm", "m").replace("th", "t").replace("ck", "k").replace('c', 'k')
    private const val VOWELS = "aeiou"

    /** Speech recognition often misspells a foreign first name, so near misses count. */
    fun mentions(text: String, name: String) = places(text, name).isNotEmpty()

    private fun places(text: String, name: String): List<Int> {
        val n = plain(name.trim().substringBefore(' '))
        return if (n.length < 3) emptyList() else text.split(' ', '\n').withIndex().filter { same(it.value, n) }.map { it.index }
    }

    /** « Farouk, ¿quieres pan? » talks to him, « fui con Farouk al mercado » does not: a name somebody calls stands alone. */
    fun calls(text: String, name: String): Boolean {
        val l = text.split(' ', '\n')
        return places(text, name).any { i ->
            val before = l.getOrNull(i - 1)
            val opens = i < 2 || l[i - 2].lastOrNull() in STOPS // « Venga Farouk » calls him, « que venga Farouk » does not.
            val list = !opens && before?.firstOrNull()?.isUpperCase() == true && l.getOrNull(i + 1)?.firstOrNull()?.isUpperCase() == true && l[i].last() == ',' // « Vienen Ana, Farouk, Luis… »
            !list && (before == null || before.lastOrNull() in STOPS || opens && plain(before) in HEY) && (i == l.lastIndex || l[i].last() in STOPS || l[i + 1].firstOrNull() in STOPS)
        }
    }
    private val STOPS: Set<Char?> = ",.;:!?…".toSet()
    private val HEY = setOf("oye", "eh", "ey", "hey", "hola", "venga", "hi", "hello", "dis", "he", "salut", "bonjour", "du", "hallo", "ehi", "ciao", "senti", "olha", "ola", "hoi", "zeg")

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
