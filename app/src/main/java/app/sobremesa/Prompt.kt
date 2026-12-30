package app.sobremesa

enum class Detail(val label: String, val rule: String, val maxTokens: Int) {
    SHORT("Très court", "Écris en français correct une seule phrase, 20 mots maximum", 70),
    NORMAL("Normal", "Écris 1 ou 2 phrases courtes en français correct", 130),
    LONG("Détaillé", "Écris 3 ou 4 phrases courtes en français correct", 240),
}

sealed interface Verdict {
    data object Nothing : Verdict
    data object Wait : Verdict
    data class Say(val text: String, val forYou: Boolean) : Verdict
}

object Prompt {
    /** Without a first name the prompt still needs a word for the listener. */
    private fun who(name: String) = name.trim().ifEmpty { "l'invité" }

    fun system(firstName: String, detail: Detail): String {
        val name = who(firstName)
        return """
Tu résumes en français une conversation de famille en Espagne pour un invité, $name, qui ne parle pas espagnol. Tu reçois une transcription automatique : plusieurs personnes parlent, sans indication de qui dit quoi, et des mots sont mal entendus. Corrige-les d'après le contexte ou ignore-les.

${detail.rule} : l'essentiel, la chute de l'histoire, les dates, heures, lieux et montants. Reste exact : ne change ni les chiffres ni le sens, n'invente rien.
Celui qui dit « yo » n'est jamais $name : écris « quelqu'un », « il », « elle » ou « on ». Garde les prénoms cités.
N'écris « Pour toi : » que si on s'adresse directement à $name ou si on parle de lui.
Si ce ne sont que des banalités de table (pain, vin, santé) ou du texte incompréhensible, écris seulement RIEN.
Si une histoire vient de commencer et que la fin manque, écris seulement ATTENDRE.
""".trim()
    }

    fun examples(name: String, detail: Detail) = listOf(
        "Tráeme un vaso, porfa. Voy. ¿Más ensalada? No, gracias, estoy llena." to "RIEN",
        "No sabéis lo que me pasó en el aeropuerto. Llego al control, abro la maleta y entonces el guardia me mira y" to "ATTENDRE",
        "Ayer se me rompió el coche en la autopista. ¿Otra vez? Sí, tuve que esperar dos horas a la gruga, y al final la reparación son cuatrocientos euros. Vende ya ese coche, hombre." to
            if (detail == Detail.SHORT) "Quelqu'un est tombé en panne sur l'autoroute hier : 400 € de réparation."
            else "Quelqu'un est tombé en panne sur l'autoroute hier : deux heures d'attente et 400 € de réparation. On lui conseille de vendre la voiture.",
        "${who(name).takeIf { it != "l'invité" }?.plus(",") ?: "Oye, amigo,"} ¿has dormido bien? ¿Quieres venir mañana al mercado con nosotros a las nueve?" to
            "Pour toi : on te demande si tu as bien dormi, et si tu veux venir au marché demain à 9 h.",
        "A mi hermana Marta la han cogido en el hospital de Cádiz, empieza el tres de febrero. ¡Qué bien! ¿Y la casa? La vende ella, yo le pago la mudanza. Pide doscientos mil." to
            if (detail == Detail.SHORT) "Marta commence à l'hôpital de Cadix le 3 février et vend sa maison 200 000 €."
            else "Marta, la sœur de quelqu'un, est embauchée à l'hôpital de Cadix et commence le 3 février. Elle vend sa maison 200 000 €, et on lui paie le déménagement.",
        "Pásame la sal. Qué bueno está el vino este. ¿Quién quiere postre? Yo un poco." to "RIEN",
    )

    fun user(ask: SummaryGate.Ask) =
        ask.text + if (ask.forced) "\n[Fin de l'extrait : résume maintenant, sans ATTENDRE.]" else ""

    fun parse(raw: String): Verdict {
        val t = raw.trim().trim('"', '«', '»', ' ', '\n')
        val head = t.uppercase().trimStart('*', '-', ' ')
        if (t.none { it.isLetter() } || Regex("^RIEN\\b").containsMatchIn(head) && t.length < 40) return Verdict.Nothing
        if (Regex("^ATTENDRE\\b").containsMatchIn(head)) return Verdict.Wait
        val m = Regex("^pour toi\\s*:\\s*", RegexOption.IGNORE_CASE).find(t)
        val body = if (m != null) t.substring(m.range.last + 1) else t
        return Verdict.Say(body.replaceFirstChar { it.uppercase() }, m != null)
    }
}
