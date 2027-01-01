package app.sobremesa

enum class Detail(private val name_: () -> String, val rule: String, val maxTokens: Int) {
    SHORT({ t("Très court", "Very short", "Muy corto") }, "Écris en français correct une seule phrase, 20 mots maximum", 130),
    NORMAL({ "Normal" }, "Écris 1 ou 2 phrases courtes en français correct", 260),
    LONG({ t("Détaillé", "Detailed", "Detallado") }, "Écris 3 ou 4 phrases courtes en français correct", 320);

    val label get() = name_()
}

sealed interface Verdict {
    data object Nothing : Verdict
    data object Wait : Verdict
    data class Say(val text: String, val forYou: Boolean) : Verdict
}

/** Everything that changes the instructions given to the model. */
data class Brief(val name: String, val detail: Detail, val from: Lang, val to: Lang, val direct: Boolean = false) {
    val maxTokens get() = if (direct) 220 else detail.maxTokens
}

object Prompt {
    /** Without a first name the prompt still needs a word for the listener. */
    private fun who(name: String) = name.trim().ifEmpty { "l'invité" }

    private fun rule(d: Detail, to: Lang) = d.rule.replace("en français correct", "en ${to.prompt} correct")

    /** Live mode. The answers of the examples are the same table talk, already written in every language. */
    private fun live(b: Brief) = "Tu traduis en ${b.to.prompt}, au fur et à mesure, une conversation à table en ${b.from.prompt}. Tu reçois une transcription automatique : un mot peut être mal entendu, choisis alors le sens le plus probable. Traduis tout, au plus près du texte : même personne, même temps, mêmes chiffres et mêmes heures. Les expressions toutes faites deviennent des expressions naturelles. Une phrase coupée reste coupée. Écris seulement la traduction en ${b.to.prompt}, sans commentaire."

    fun system(b: Brief): String {
        if (b.direct) return live(b)
        val name = who(b.name)
        val away = if (b.from == Lang.ES) " en Espagne" else ""
        val quotes = if (b.to == Lang.FR) "écris « quelqu'un », « il », « elle » ou « on »" else "écris « quelqu'un », « il » ou « elle » en ${b.to.prompt}"
        val only = if (b.to == Lang.FR) "" else "\nTout le résumé est en ${b.to.prompt}, sans aucun mot français ; seuls les codes RIEN, ATTENDRE et « Pour toi : » restent tels quels."
        return """
Tu résumes en ${b.to.prompt} une conversation de famille$away pour un invité, $name, qui ne parle pas ${b.from.prompt}. Tu reçois une transcription automatique : plusieurs personnes parlent, sans indication de qui dit quoi, et des mots sont mal entendus. Corrige-les d'après le contexte ou ignore-les.

${rule(b.detail, b.to)} : l'essentiel, la chute de l'histoire, les dates, heures, lieux et montants. Reste exact : ne change ni les chiffres ni le sens, n'invente rien.
Celui qui dit « ${ME[b.from]} » n'est jamais $name : $quotes. Garde les prénoms cités.
N'écris « Pour toi : » que si on s'adresse directement à $name ou si on parle de lui.
Si ce ne sont que des banalités de table (pain, vin, santé) ou du texte incompréhensible, écris seulement RIEN.
Si une histoire vient de commencer et que la fin manque, écris seulement ATTENDRE.$only
""".trim()
    }

    /** The large models on the Internet follow instructions, where the small one of the phone needs examples. */
    fun online(b: Brief): String {
        val name = who(b.name)
        val from = b.from.prompt; val to = b.to.prompt
        return """
Tu aides $name, invité à une table où l'on parle $from, une langue qu'il ou elle ne comprend pas. Toutes les dix ou quinze secondes, tu reçois la suite de la conversation et tu écris en $to ce qu'il faut savoir pour suivre.

Ce que tu reçois :
- « Déjà lu » : ton résumé précédent, que $name a déjà sous les yeux. Il peut manquer.
- « Nouveau passage » : ce qui vient d'être dit. C'est une transcription automatique, faite de loin et dans le bruit : des mots sont faux, d'autres manquent, et plusieurs personnes se mélangent sans qu'on sache qui parle.

Devine d'abord, sans l'écrire, ce que les gens ont vraiment dit : un mot absurde en cache souvent un autre qui sonne pareil en $from et qui va avec le sujet. Résume ce sens-là, jamais la transcription mot à mot. Si un nom, un lieu ou un chiffre reste douteux, ne l'affirme pas : laisse-le de côté ou écris « peut-être » en $to. N'invente rien.

Ce que tu écris :
- ${rule(b.detail, b.to)} : les faits nouveaux, la chute de l'histoire, les dates, heures, lieux et montants.
- Si c'est la suite de la même histoire, raconte la suite sans répéter ce qui est déjà lu, et sers-toi du contexte pour dire de qui ou de quoi on parle.
- Si le sujet a changé, oublie « Déjà lu » et commence par le nouveau sujet.
- Si l'histoire n'est pas finie, dis ce qu'on sait déjà. N'attends jamais la fin et ne signale pas que le passage est coupé.
- Les gens qui parlent ne sont pas $name : nomme-les par leur prénom s'il est cité, sinon par un mot comme « quelqu'un », en $to.
- Commence par « Pour toi : » seulement si on s'adresse directement à $name ou si on parle de lui ou d'elle.
- Écris seulement RIEN si le passage n'apporte rien : banalités de table, bouts de phrases impossibles à comprendre, ou répétition de ce qui est déjà lu.
Aucun commentaire, aucun titre. Tout est en $to, sauf les codes RIEN et « Pour toi : ».
""".trim()
    }

    fun passage(text: String, before: String?) = (if (before.isNullOrBlank()) "" else "Déjà lu :\n$before\n\n") + "Nouveau passage :\n$text"

    /** The same examples as on the phone, without the one that teaches to wait. */
    fun onlineExamples(b: Brief) = examples(b.copy(direct = false)).filter { it.second != "ATTENDRE" }.map { passage(it.first, null) to it.second }

    /** What may be shown while the answer is being written: null as long as it could still be a code word. */
    fun shown(raw: String, name: String = ""): Verdict.Say? {
        val t = raw.trimStart(' ', '\n', '"', '«', '*')
        if (t.length < 5 || t.startsWith("RIEN") || t.length < 13 && "pour toi : ".startsWith(t.lowercase().replace('\u00a0', ' ').take(11))) return null
        val v = parse("$t…", name) as? Verdict.Say ?: return null
        return v.copy(text = v.text.removeSuffix("…").trimEnd()).takeIf { it.text.any(Char::isLetter) }
    }

    private val ME = mapOf(Lang.ES to "yo", Lang.EN to "I", Lang.FR to "je", Lang.DE to "ich", Lang.IT to "io", Lang.PT to "eu", Lang.NL to "ik")

    fun examples(b: Brief): List<Pair<String, String>> {
        if (b.direct) return listOf(0, 3, 1, 5).map { b.from.heard[it] to b.to.heard[it] }
        val h = b.from.heard; val t = b.to.told
        val short = b.detail == Detail.SHORT
        val call = b.name.trim().takeIf { it.isNotEmpty() }?.plus(",") ?: b.from.friend
        return listOf(
            h[0] to "RIEN",
            h[1] to "ATTENDRE",
            h[2] to if (short) t.carShort else t.car,
            "$call ${h[3]}" to "Pour toi : ${t.you}",
            h[4] to if (short) t.jobShort else t.job,
            h[5] to "RIEN",
        )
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

    fun sentences(text: String): List<String> = Regex("[^.!?…]+(?:[.!?…]+(?=\\s|$)|[.](?=\\d)[^.!?…]*)*[.!?…]*").findAll(text)
        .map { it.value.trim() }.filter { s -> s.any(Char::isLetter) }.toList()

    fun user(ask: SummaryGate.Ask) =
        ask.text + if (ask.forced) "\n[Fin de l'extrait : résume maintenant, sans ATTENDRE.]" else ""

    fun parse(raw: String, name: String = ""): Verdict {
        val t = raw.replace(Regex("[*_#`]"), "").trim().trim('"', '«', '»', ' ', '\n')
        if (t.none { it.isLetter() } || NOTHING.matches(t)) return Verdict.Nothing
        if (WAIT.matches(t)) return Verdict.Wait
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
    private val WAIT = Regex("ATTENDRE\\s*([.!:(,;\\n-].*)?", RegexOption.DOT_MATCHES_ALL)
}
