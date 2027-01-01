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

/** Everything that changes the instructions given to the model. [name] only when somebody said it in the passage: a small model that knows the name sees it everywhere. */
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

« Déjà lu » est ton résumé précédent, que $name a sous les yeux. « Nouveau passage » est une transcription automatique, faite de loin et dans le bruit : des mots sont faux ou manquent, et plusieurs personnes parlent parfois en même temps. Quand deux conversations se croisent, suis celle qui raconte quelque chose et ne colle pas ensemble des morceaux des deux.${if (b.voices) voices(name) else ""}

Devine d'abord, sans l'écrire, ce que les gens ont vraiment dit : un mot absurde en cache souvent un autre qui sonne pareil en $from et qui va avec le sujet. Résume ce sens-là. Si une phrase reste absurde, n'en parle pas. Un nom, un lieu ou un chiffre douteux : laisse-le de côté ou écris « peut-être » en $to. N'invente rien.

- ${rule(b.detail, b.to)} : les faits nouveaux, la chute, les dates, heures, lieux et montants.
- Même histoire que « Déjà lu » : raconte la suite, sans répéter. Autre sujet : oublie « Déjà lu ».
- Histoire pas finie : dis ce qu'on sait déjà, sans signaler qu'il manque la fin.
- Ceux qui parlent ne sont pas $name : donne leur prénom s'il est cité, sinon « quelqu'un », en $to.
- Ne confonds pas qui raconte (« je ») et de qui on parle (« il », « elle ») : dans « il dit que c'est à moi de payer », c'est la personne qui raconte qui devrait payer. Si tu hésites, dis le fait sans dire qui.
${if (b.name.isBlank()) "- Un « tu » ou un « vous » s'adresse à quelqu'un d'autre de la table, pas à l'invité." else "- Commence par « Pour toi : » seulement si quelqu'un parle directement à $name : une question, une demande ou une invitation avec son prénom. Si on raconte seulement quelque chose sur $name, écris-le sans ce code."}
- Écris seulement RIEN si le passage est une banalité de table, incompréhensible, ou déjà lu.
Aucun commentaire. Tout est en $to, sauf ${if (b.name.isBlank()) "le code RIEN" else "les codes RIEN et « Pour toi : »"}.
""".trim()
    }

    private fun voices(name: String) = " Une lettre au début d'une ligne (« A : », « B : ») dit quelle voix parle, « ? » une voix inconnue ; c'est parfois faux. Sers-t'en pour savoir qui a fait quoi : quand A dit « je », c'est arrivé à A, pas à la personne dont A parle. $name ne voit pas ces lettres : ne les écris jamais."

    fun passage(text: String, before: String?) = (if (before.isNullOrBlank()) "" else "Déjà lu :\n$before\n\n") + "Nouveau passage :\n$text"

    /** What may be shown while the answer is being written: null as long as it could still be a code word. */
    fun shown(raw: String, called: Boolean = true): Verdict.Say? {
        val t = raw.trimStart(' ', '\n', '"', '«', '*')
        if (t.length < 5 || t.startsWith("RIEN") || t.length < 13 && "pour toi : ".startsWith(t.lowercase().replace('\u00a0', ' ').take(11))) return null
        val v = parse("$t…", called) as? Verdict.Say ?: return null
        return v.copy(text = v.text.removeSuffix("…").trimEnd()).takeIf { it.text.any(Char::isLetter) }
    }

    /** Few and short: the free quota is counted in words. */
    fun examples(b: Brief): List<Pair<String, String>> {
        if (b.direct && b.voices) return listOf(b.from.heard[0] to b.to.heard[0], "A : ${b.from.heard[1]}\nB : ${b.from.heard[3]}" to "A : ${b.to.heard[1]}\nB : ${b.to.heard[3]}", "C : ${b.from.heard[5]}" to "C : ${b.to.heard[5]}")
        if (b.direct) return listOf(0, 3, 1, 5).map { b.from.heard[it] to b.to.heard[it] }
        val h = b.from.heard; val t = b.to.told
        val name = b.name.trim()
        // Two people, and an answer without their letters.
        val car = if (b.voices) sentences(h[2]).withIndex().joinToString("\n") { (i, s) -> "${"AB"[i % 2]} : $s" } else h[2]
        return listOf(car to if (b.detail == Detail.SHORT) t.carShort else t.car, h[5] to "RIEN").plus(
            if (name.isEmpty()) emptyList() else listOf("$name, ${h[3]}" to "Pour toi : ${t.you}", b.from.about.heard.format(name) to b.to.about.told.format(name))).map { passage(it.first, null) to it.second }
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

    class Pick(val said: String, val meaning: String, val key: String, val why: String)

    /** Chooses what goes in the notebook by itself. */
    fun pick(text: String, from: Lang, to: Lang, have: List<String>) = """
Tu es professeur de ${from.prompt}. Voici ce que des gens ont dit à table. C'est une transcription automatique : des mots sont faux, et des phrases sont coupées ou mélangées.

Choisis au maximum 2 phrases qu'un débutant pourra redire lui-même dans une autre conversation : une façon courante de demander, de répondre, de réagir ou de raconter. Le mieux est une expression qu'on ne devine pas mot à mot.

- Reprends leurs mots. Corrige seulement un mot visiblement mal entendu, et raccourcis : 3 à 12 mots, une phrase complète et naturelle en ${from.prompt}.
- Pas de phrase qui parle d'une personne par son nom, de santé, d'argent ou de disputes : seulement ce qui sert à tout le monde.
- Rien de grossier, rien de douteux. Si aucune phrase ne convient, réponds seulement RIEN.
${if (have.isEmpty()) "" else "- Déjà dans le carnet, n'y reviens pas : ${have.joinToString(" ; ")}.\n"}
Une ligne par phrase, avec quatre parties séparées par | :
la phrase en ${from.prompt} | sa traduction naturelle en ${to.prompt} | les 1 à 4 mots à retenir, copiés de la phrase | en ${to.prompt}, 12 mots au maximum : quand on le dit
""".trim() + "\n\nCe qu'ils ont dit :\n$text"

    /** Only what has the right shape and was really said: a sentence made up by the model is not a memory of the dinner. */
    fun parsePicks(raw: String, text: String): List<Pick> {
        fun words(s: String) = Regex("[\\p{L}\\d]+").findAll(s.lowercase()).map { it.value }.toList()
        val heard = words(text).toSet()
        return raw.lines().mapNotNull { l ->
            val p = l.trim().trim('|').trimStart('-', '*', ' ').split('|').map { it.trim().trim('*', '«', '»', '"', ' ') }
            if (p.size != 4 || p.any { it.isEmpty() }) return@mapNotNull null
            val said = words(p[0]); val key = p[2].trimEnd('.', ',', '!', '?', '…').trimStart('¿', '¡')
            Pick(p[0], p[1], key, p[3]).takeIf { said.size in 2..14 && key.isNotBlank() && p[0].contains(key, ignoreCase = true) && said.count { it in heard } >= .7 * said.size }
        }.distinctBy { it.said }
    }

    /** A few words to find the dinner again in the list. */
    fun title(summaries: List<String>, to: Lang): String {
        val step = maxOf(1, summaries.size / 30)
        return "Voici ce qu'on s'est dit pendant un repas, dans l'ordre. Donne-lui un titre de 2 à 6 mots en ${to.prompt}, avec ce qui l'a rendu différent des autres repas. Réponds seulement avec le titre, sans guillemets ni point.\n\n" + summaries.filterIndexed { i, _ -> i % step == 0 }.joinToString("\n") { it.take(300) }
    }
    fun parseTitle(raw: String) = raw.trim().lineSequence().first().trim('*', '#', '"', '«', '»', '.', ' ', '\u00a0').take(60).replaceFirstChar { it.uppercase() }

    /** [called]: the first name was really said in the passage. Without it, « Pour toi » can only be a mistake. */
    fun parse(raw: String, called: Boolean = true): Verdict {
        val t = raw.replace(Regex("[*_#`]"), "").trim().trim('"', '«', '»', ' ', '\n')
        if (t.none { it.isLetter() } || NOTHING.matches(t)) return Verdict.Nothing
        val m = Regex("^pour toi\\s*:\\s*", RegexOption.IGNORE_CASE).find(t)
        val body = whole(if (m != null) t.substring(m.range.last + 1) else t)
        val forYou = called && m != null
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
