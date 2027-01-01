package app.sobremesa

import kotlin.math.abs

object Words {
    fun count(s: String) = s.split(' ', '\n').count { w -> w.any { it.isLetterOrDigit() } }

    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetter() }

    /** Speech recognition often misspells a foreign first name, so near misses count. */
    fun mentions(text: String, name: String): Boolean {
        val n = plain(name)
        if (n.length < 3) return false
        val slack = when { n.length >= 6 -> 2; n.length >= 4 -> 1; else -> 0 }
        return text.split(' ').any { w -> val p = plain(w); abs(p.length - n.length) <= slack && p.firstOrNull() == n[0] && distance(p, n) <= slack }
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
