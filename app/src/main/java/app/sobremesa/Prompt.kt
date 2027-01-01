package app.sobremesa

enum class Detail(private val name_: () -> String, val rule: String, val maxTokens: Int) {
    SHORT({ t("Très court", "Very short", "Muy corto") }, "Écris en français correct une seule phrase, 20 mots maximum", 130),
    NORMAL({ "Normal" }, "Écris 1 ou 2 phrases courtes en français correct", 260),
    LONG({ t("Détaillé", "Detailed", "Detallado") }, "Écris 3 ou 4 phrases courtes en français correct", 320);

    val label get() = name_()
}

sealed interface Verdict {
    data object Nothing : Verdict
    data class Say(val text: String, val forYou: Boolean) : Verdict
}

/** Everything that changes the instructions given to the model. */
data class Brief(val name: String, val detail: Detail, val from: Lang, val to: Lang, val direct: Boolean = false, val voices: Boolean = false) {
    val maxTokens get() = if (direct) 220 else detail.maxTokens
}

object Prompt {
    /** Without a first name the prompt still needs a word for the listener. */
    private fun who(name: String) = name.trim().ifEmpty { "l'invité" }

    private fun rule(d: Detail, to: Lang) = d.rule.replace("en français correct", "en ${to.prompt} correct")

    /** Live mode. The answers of the examples are the same table talk, already written in every language. */
    private fun live(b: Brief) = "Tu traduis en ${b.to.prompt}, au fur et à mesure, une conversation à table en ${b.from.prompt}. Tu reçois une transcription automatique : un mot peut être mal entendu, choisis alors le sens le plus probable. Traduis tout, au plus près du texte : même personne, même temps, mêmes chiffres et mêmes heures. Les expressions toutes faites deviennent des expressions naturelles. Une phrase coupée reste coupée. ${if (b.voices) "Une lettre au début d'une ligne (« A : », « B : », « ? : ») dit quelle voix parle : garde les mêmes lignes et les mêmes lettres. " else ""}Écris seulement la traduction en ${b.to.prompt}, sans commentaire."

    fun system(b: Brief): String {
        if (b.direct) return live(b)
        val name = who(b.name)
        val from = b.from.prompt; val to = b.to.prompt
        return """
$name est invité à une table où l'on parle $from, sans comprendre cette langue. Toutes les 15 secondes environ, tu reçois la suite de la conversation et tu écris en $to ce qu'il faut savoir pour suivre.

« Déjà lu » est ton résumé précédent, que $name a sous les yeux. « Nouveau passage » est une transcription automatique, faite de loin et dans le bruit : des mots sont faux ou manquent, et les voix se mélangent.${if (b.voices) voices(name) else ""}

Devine d'abord, sans l'écrire, ce que les gens ont vraiment dit : un mot absurde en cache souvent un autre qui sonne pareil en $from et qui va avec le sujet. Résume ce sens-là. Si une phrase reste absurde, n'en parle pas. Un nom, un lieu ou un chiffre douteux : laisse-le de côté ou écris « peut-être » en $to. N'invente rien.

- ${rule(b.detail, b.to)} : les faits nouveaux, la chute, les dates, heures, lieux et montants.
- Même histoire que « Déjà lu » : raconte la suite, sans répéter. Autre sujet : oublie « Déjà lu ».
- Histoire pas finie : dis ce qu'on sait déjà, sans signaler qu'il manque la fin.
- Ceux qui parlent ne sont pas $name : donne leur prénom s'il est cité, sinon « quelqu'un », en $to.
- Ne confonds pas qui raconte (« je ») et de qui on parle (« il », « elle ») : dans « il dit que c'est à moi de payer », c'est la personne qui raconte qui devrait payer. Si tu hésites, dis le fait sans dire qui.
- Commence par « Pour toi : » seulement si on s'adresse à $name ou si on parle de lui ou d'elle.
- Écris seulement RIEN si le passage est une banalité de table, incompréhensible, ou déjà lu.
Aucun commentaire. Tout est en $to, sauf les codes RIEN et « Pour toi : ».
""".trim()
    }

    private fun voices(name: String) = " Une lettre au début d'une ligne (« A : », « B : ») dit quelle voix parle, « ? » une voix inconnue ; c'est parfois faux. Sers-t'en pour savoir qui a fait quoi : quand A dit « je », c'est arrivé à A, pas à la personne dont A parle. $name ne voit pas ces lettres : ne les écris jamais."

    fun passage(text: String, before: String?) = (if (before.isNullOrBlank()) "" else "Déjà lu :\n$before\n\n") + "Nouveau passage :\n$text"

    /** What may be shown while the answer is being written: null as long as it could still be a code word. */
    fun shown(raw: String, name: String = ""): Verdict.Say? {
        val t = raw.trimStart(' ', '\n', '"', '«', '*')
        if (t.length < 5 || t.startsWith("RIEN") || t.length < 13 && "pour toi : ".startsWith(t.lowercase().replace('\u00a0', ' ').take(11))) return null
        val v = parse("$t…", name) as? Verdict.Say ?: return null
        return v.copy(text = v.text.removeSuffix("…").trimEnd()).takeIf { it.text.any(Char::isLetter) }
    }

    /** Few and short: the free quota is counted in words. */
    fun examples(b: Brief): List<Pair<String, String>> {
        if (b.direct && b.voices) return listOf(b.from.heard[0] to b.to.heard[0], "A : ${b.from.heard[1]}\nB : ${b.from.heard[3]}" to "A : ${b.to.heard[1]}\nB : ${b.to.heard[3]}", "C : ${b.from.heard[5]}" to "C : ${b.to.heard[5]}")
        if (b.direct) return listOf(0, 3, 1, 5).map { b.from.heard[it] to b.to.heard[it] }
        val h = b.from.heard; val t = b.to.told
        val call = b.name.trim().takeIf { it.isNotEmpty() }?.plus(",") ?: b.from.friend
        // Two people, and an answer without their letters.
        val car = if (b.voices) sentences(h[2]).withIndex().joinToString("\n") { (i, s) -> "${"AB"[i % 2]} : $s" } else h[2]
        return listOf(car to if (b.detail == Detail.SHORT) t.carShort else t.car, h[5] to "RIEN", "$call ${h[3]}" to "Pour toi : ${t.you}").map { passage(it.first, null) to it.second }
    }

    /** Sentence by sentence, for someone who wants to learn from what was said. */
    fun translate(sentences: List<String>, from: Lang, to: Lang, help: List<Word> = emptyList()) = """
Tu es professeur de langue. Tu traduis du ${from.prompt} vers le ${to.prompt}, phrase par phrase, au plus près du texte : même personne, même temps, mêmes chiffres et mêmes heures. Les expressions toutes faites deviennent des expressions naturelles. C'est une transcription automatique d'une conversation : un mot peut être mal entendu.

""".trimStart() + (if (help.isEmpty()) "" else help.joinToString(" ; ", "Aide : ", ".\n\n") { "« ${it.lemma} » = « ${it.fr} »" }) +
        "Réponds seulement avec les mêmes numéros, une ligne par phrase.\n\n" + sentences.withIndex().joinToString("\n") { (i, s) -> "${i + 1}. $s" }

    /** Null where the model skipped a line, so that a translation never sits under the wrong sentence. */
    fun parseTranslation(raw: String, n: Int): List<String?> {
        val found = Regex("(?m)^\\s*[*]*(\\d+)[.)][*]*\\s*(.+)$").findAll(raw).associate { it.groupValues[1].toInt() to it.groupValues[2].trim().trim('*') }
        if (found.isEmpty() && n == 1 && raw.isNotBlank()) return listOf(raw.trim())
        return List(n) { found[it + 1]?.takeIf(String::isNotBlank) }
    }

    /** Another voice is always another sentence. */
    fun sentences(text: String): List<String> = Voices.plain(text).lineSequence().flatMap { Regex("[^.!?…]+(?:[.!?…]+(?=\\s|$)|[.](?=\\d)[^.!?…]*)*[.!?…]*").findAll(it) }
        .map { it.value.trim() }.filter { s -> s.any(Char::isLetter) }.toList()

    fun parse(raw: String, name: String = ""): Verdict {
        val t = raw.replace(Regex("[*_#`]"), "").trim().trim('"', '«', '»', ' ', '\n')
        if (t.none { it.isLetter() } || NOTHING.matches(t)) return Verdict.Nothing
        val m = Regex("^pour toi\\s*:\\s*", RegexOption.IGNORE_CASE).find(t)
        val body = whole(if (m != null) t.substring(m.range.last + 1) else t)
        val forYou = m != null || t.contains("pour toi :", ignoreCase = true) || name.length >= 3 && Regex("\\b${Regex.escape(name)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
        return Verdict.Say(body.replaceFirstChar { it.uppercase() }, forYou)
    }

    /** The model may hit its length limit in the middle of a sentence: keep only what is complete. */
    private fun whole(s: String): String {
        if (s.last() in ".!?…)»") return s
        val end = Regex("[.!?…](?=\\s)").findAll(s).lastOrNull() ?: return "$s…"
        return s.substring(0, end.range.last + 1)
    }

    // Only the exact code words count: « Rien de grave pour Papa » is a real summary.
    private val NOTHING = Regex("RIEN\\s*([.!:(,;\\n-].*)?", RegexOption.DOT_MATCHES_ALL)
}
