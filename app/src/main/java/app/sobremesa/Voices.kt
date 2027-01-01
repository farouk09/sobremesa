package app.sobremesa

import org.json.JSONObject

/**
 * Who said which word. While a passage is being put together, each word carries one invisible character in front
 * of it for its voice: words can then be cut, joined and counted as usual. [script] turns that into « A : … » lines.
 */
class Voices {
    /** AssemblyAI starts again at A after every reconnection: a new connection gets new letters, never somebody else's. */
    private val known = mutableMapOf<String, Int>()

    /** The text of a turn, with its voices if the server gave them. */
    fun mark(session: Int, turn: JSONObject): String {
        val said = turn.optString("transcript").split(' ', '\n').filter { it.isNotEmpty() }
        val whole = turn.optString("speaker_label")
        val words = turn.optJSONArray("words")?.takeIf { it.length() == said.size }
        return said.withIndex().joinToString(" ") { (i, w) -> tag(session, words?.optJSONObject(i)?.optString("speaker")?.ifEmpty { null } ?: whole) + w }
    }

    private fun tag(session: Int, label: String): String = when (label) {
        "" -> ""
        "PENDING" -> "$UNKNOWN"
        else -> "${FIRST + known.getOrPut("$session $label") { known.size } % 26}"
    }

    companion object {
        private const val UNKNOWN = '\uE000'
        private const val FIRST = '\uE001'
        private val TAGS = UNKNOWN..FIRST + 25
        private val LABEL = Regex("(?m)^\\s*[*]*([A-Z?])[*]*[ \u00a0\u202f]?:[*]*[ \u00a0\u202f]+")

        /** One line for each change of voice, « ? » for one that was not recognised; the text alone without any voice. */
        fun script(text: String): String {
            val words = text.split(' ').filter { it.isNotEmpty() }
            if (words.none { it[0] in TAGS }) return plain(text)
            val lines = mutableListOf<Pair<Char, MutableList<String>>>()
            for (w in words) {
                val who = if (w[0] in TAGS && w[0] != UNKNOWN) 'A' + (w[0] - FIRST) else '?'
                if (lines.lastOrNull()?.first != who) {
                    // A doubtful word in the middle of somebody's sentence is theirs.
                    val n = lines.size
                    if (n > 1 && lines[n - 1].first == '?' && lines[n - 2].first == who && lines[n - 2].second.last().last() !in ".!?…") lines[n - 2].second += lines.removeAt(n - 1).second
                    else lines += who to mutableListOf()
                }
                lines.last().second += plain(w)
            }
            return lines.joinToString("\n") { (who, l) -> "$who : " + l.joinToString(" ") }
        }

        /** Several scripts in a row, as one. */
        fun join(scripts: List<String>): String {
            val out = mutableListOf<String>()
            for (l in scripts.flatMap { it.lines() }) {
                val who = LABEL.find(l)?.value
                if (out.isNotEmpty() && who == LABEL.find(out.last())?.value) out[out.size - 1] += " " + l.removePrefix(who.orEmpty()) else out += l
            }
            return out.joinToString("\n")
        }

        /** What the writer answered, with its letters written our way. */
        fun tidy(s: String) = s.replace(LABEL) { "${it.groupValues[1]} : " }

        /** Only what was said. */
        fun plain(s: String) = s.filter { it !in TAGS }.replace(LABEL, "")
    }
}
