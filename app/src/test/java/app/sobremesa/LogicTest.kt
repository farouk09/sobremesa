package app.sobremesa

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private fun words(n: Int) = List(n) { "palabra" }.joinToString(" ")

    @Test fun waitsWhileSomeoneSpeaks() {
        val g = SummaryGate(); g.onSpeech(words(30), 0.0, 10.0)
        assertNull(g.poll(15.0, speaking = true))
        assertNull(g.poll(11.0, speaking = false))
        val ask = g.poll(11.9, speaking = false)
        assertNotNull(ask); assertFalse(ask!!.forced); assertEquals(0, g.words)
    }

    @Test fun shortRemarkWaitsForLongSilence() {
        val g = SummaryGate(); g.onSpeech("Pásame el pan", 0.0, 1.0)
        assertNull(g.poll(4.0, false))
        assertTrue(g.poll(7.1, false)!!.forced)
    }

    @Test fun nonStopTalkIsCapped() {
        val g = SummaryGate(); g.onSpeech(words(79), 0.0, 20.0)
        assertNull(g.poll(20.0, true))
        g.onSpeech("más", 20.0, 21.0)
        val soft = g.poll(21.0, true)!!
        assertFalse(soft.forced)
        g.giveBack(soft)
        assertNull(g.poll(22.0, true))
        g.onSpeech(words(60), 22.0, 45.0)
        assertTrue(g.poll(45.0, true)!!.forced)
        g.onSpeech(words(20), 50.0, 116.0)
        assertTrue(g.poll(116.0, true)!!.forced)
    }

    @Test fun unfinishedStoryGetsOneLastForcedRequestIfTheTableGoesQuiet() {
        val g = SummaryGate(); g.onSpeech(words(15), 0.0, 5.0)
        g.giveBack(g.poll(7.0, false)!!)
        assertNull(g.poll(9.0, false))
        val last = g.poll(11.1, false)!!
        assertTrue(last.forced)
        g.giveBack(last)
        assertNull(g.poll(60.0, false))
        g.onSpeech("y se cayó", 61.0, 62.0)
        assertEquals(18, SummaryGate.countWords(g.poll(64.0, false)!!.text))
    }

    @Test fun beingCalledByNameIsAnsweredFast() {
        val g = SummaryGate(); g.onSpeech("Farouk, ¿quieres más paella?", 0.0, 2.0, SummaryGate.mentions("Farouk, ¿quieres más paella?", "Farouk"))
        assertNotNull(g.poll(2.9, false))
        assertTrue(SummaryGate.mentions("oye Faruk ven", "Farouk"))
        assertFalse(SummaryGate.mentions("quiero más paella por favor", "Farouk"))
        assertFalse(SummaryGate.mentions("hola", ""))
    }

    @Test fun theFastPaceNeverWaitsForTheEnd() {
        val g = SummaryGate(Pace.FAST); g.onSpeech(words(9), 0.0, 4.0)
        assertNull(g.poll(4.5, false))
        assertTrue(g.poll(4.9, false)!!.forced)
        g.onSpeech(words(20), 10.0, 19.0); assertNull(g.poll(19.0, true))
        g.onSpeech(words(9), 19.0, 25.0); assertTrue(g.poll(25.0, true)!!.forced)
        g.onSpeech("Pásame el pan", 30.0, 31.0); assertNull(g.poll(33.0, false)); assertNotNull(g.poll(34.1, false))
    }

    @Test fun thePaceCanChangeWhileListening() {
        val g = SummaryGate(Pace.PATIENT); g.onSpeech(words(30), 0.0, 36.0)
        assertNull(g.poll(36.0, true))
        g.pace = Pace.BALANCED
        assertTrue(g.poll(36.0, true)!!.forced)
    }

    private fun said(s: String) = s.split(' ').mapIndexed { i, w -> Said(w, i * .4f) }

    @Test fun joinsThePiecesOfWords() {
        val w = Direct.words(arrayOf(" L", "la", "mé", " a", " los", " bom", "beros", "."), FloatArray(8) { it * .1f })
        assertEquals("Llamé a los bomberos.", Direct.text(w)); assertEquals(.5f, w[3].start, .001f)
        assertEquals("Hola Ana", Direct.text(Direct.words(arrayOf("▁Ho", "la", "▁", "Ana"), FloatArray(4))))
    }

    @Test fun aSentenceIsSettledOnceReadTwiceAndFollowed() {
        val a = said("Salimos a las diez de la mañana."); val b = said("Salimos a las 10 de la mañana. Hay que llevar")
        assertEquals("nothing follows yet", 0, Direct.settled(a, a, 4.0))
        assertEquals(7, Direct.settled(a, b, 5.0))
        assertEquals("first reading", 0, Direct.settled(emptyList(), b, 5.0))
        assertEquals("too old to change", 4, Direct.settled(said("Tiene para"), said("¿Quién paga la cuenta? Pues él dice que la tengo que pagar"), 5.0))
        assertEquals("still changing", 0, Direct.settled(said("Salimos a las once"), said("Salimos a las diez y media. Hay que llevar"), 5.0))
    }

    @Test fun aFullStopDoesNotAlwaysEndASentence() {
        for (x in listOf("Wir fahren am 3. Februar nach Cádiz mit", "Ayer vi al Sr. García en la plaza", "J'ai vu M. Dupont au marché ce matin")) assertEquals(x, 0, Direct.settled(said(x), said(x), 5.0, Lang.DE))
        val y = said("Trabajo hasta las 2. Voy después en coche"); assertEquals(4, Direct.settled(y, y, 5.0))
        val z = said("Son 600. Vale, muy bien"); assertEquals(2, Direct.settled(z, z, 5.0))
    }

    @Test fun nonStopTalkIsCutAnyway() {
        val s = said("y entonces llego a casa cargada con la compra, y veo que hay agua por toda la escalera y subo")
        assertEquals(0, Direct.settled(s, s, 8.0))
        assertEquals(9, Direct.settled(s, s, 9.5))
        val t = said("y entonces llego a casa cargada con la compra y veo que hay agua")
        assertEquals(0, Direct.settled(t, t, 9.5)); assertEquals(t.size - 2, Direct.settled(t, t, 13.5))
    }

    @Test fun noticesASentenceThatWasOnlyCopied() {
        val es = "Bueno, no os he contado lo que me pasó el martes con el vecino del tercero."
        assertTrue(Direct.copied(es, "Eh bien, no os he contado lo que me pasó el martes con el vecino del tercero."))
        assertFalse(Direct.copied(es, "Bon, je ne vous ai pas raconté ce qui m'est arrivé mardi avec le voisin du troisième."))
        assertFalse(Direct.copied("No, no, no, no, no.", "No, no, no, no, no."))
        assertFalse(Direct.copied("Son 600 euros.", "C'est 600 euros."))
        assertFalse(Direct.copied("Eu reservo mesa para oito pessoas", "Yo reservo mesa para ocho personas"))
    }

    @Test fun anUtteranceForgetsWhatIsSettled() {
        val u = Utterance(listOf(FloatArray(3) { it.toFloat() })); u.add(FloatArray(2) { 3f + it }); u.drop(2)
        assertArrayEquals(floatArrayOf(2f, 3f, 4f), u.samples(), 0f)
        u.drop(99); u.add(floatArrayOf(7f)); assertArrayEquals(floatArrayOf(7f), u.samples(), 0f)
    }

    @Test fun liveExamplesAreTranslations() {
        val b = Brief("Farouk", Detail.NORMAL, Lang.ES, Lang.FR, direct = true)
        assertEquals(4, Prompt.examples(b).size); assertTrue(Prompt.examples(b).last().second.startsWith("Passe-moi le sel"))
        assertFalse("RIEN" in Prompt.system(b) || "ATTENDRE" in Prompt.system(b))
    }

    @Test fun repeatedFailuresDoNotGrowForever() {
        val g = SummaryGate()
        repeat(20) { i -> g.onSpeech(words(100), i * 50.0, i * 50.0 + 40); g.giveBack(g.takeNow()!!) }
        assertEquals(SummaryGate.MAX_WORDS, g.words)
    }

    @Test fun speechArrivingDuringTheRequestIsNotLost() {
        val g = SummaryGate(); g.onSpeech(words(15), 0.0, 5.0)
        val ask = g.poll(7.0, false)!!
        g.onSpeech("final", 7.0, 8.0)
        g.giveBack(ask)
        assertTrue(g.poll(10.0, false)!!.text.endsWith("final"))
    }

    @Test fun parsesModelAnswers() {
        assertEquals(Verdict.Nothing, Prompt.parse(" RIEN.\n"))
        assertEquals(Verdict.Nothing, Prompt.parse(""))
        assertEquals(Verdict.Nothing, Prompt.parse("RIEN (ils parlent seulement du pain, du vin et du dessert)"))
        assertEquals(Verdict.Wait, Prompt.parse("ATTENDRE"))
        assertEquals(Verdict.Say("Ça coûte 3.500 euros. Marta part lundi.", false), Prompt.parse("Ça coûte 3.500 euros. Marta part lundi. Il faut apporter les vend"))
        assertTrue(Prompt.parse("Rien de grave pour Papa, il va bien.") is Verdict.Say)
        assertTrue(Prompt.parse("Attendre le bus a pris deux heures à Marta.") is Verdict.Say)
        assertEquals(Verdict.Say("On te demande si tu as faim.", true), Prompt.parse("**Pour toi :** on te demande si tu as faim."))
        assertTrue((Prompt.parse("Quelqu'un demande à Farouk s'il aime le poisson.", "Farouk") as Verdict.Say).forYou)
        assertEquals(Verdict.Say("On te demande si tu as faim.", true), Prompt.parse("Pour toi : on te demande si tu as faim."))
        assertEquals(Verdict.Say("Rien ne va plus au travail de Marta, elle démissionne en mars.", false),
            Prompt.parse("Rien ne va plus au travail de Marta, elle démissionne en mars."))
    }

    @Test fun splitsAndAlignsSentences() {
        assertEquals(listOf("¿Con Antonio?", "¡Qué va!", "Son 3.500 euros.", "Vale"), Prompt.sentences("¿Con Antonio? ¡Qué va! Son 3.500 euros. Vale"))
        assertEquals(listOf("Avec Antonio ?", null, "Ça fait 3 500 €."), Prompt.parseTranslation("1. Avec Antonio ?\n3) Ça fait 3 500 €.", 3))
    }

    private fun f(n: String) = java.io.File("src/main/assets/$n").readLines().asSequence()
    private val dico by lazy { Dico(f("dico.tsv"), f("formes.tsv"), f("verbes.tsv"), f("expressions.tsv")) }
    private fun first(form: String) = dico.read(form).first().let { "${it.word.lemma} ${it.word.fr} | ${it.grammar}" }

    @Test fun commonWordsHaveTheRightMeaning() {
        mapOf("para" to "para", "una" to "una", "nada" to "nada", "así" to "así", "tengo" to "tener", "quiero" to "querer", "es" to "ser",
            "debería" to "deber", "quisiera" to "querer", "hay" to "hay", "casa" to "casa", "compra" to "comprar", "vamos" to "ir").forEach { (f, l) -> assertEquals(f, l, dico.read(f).first().word.lemma) }
        assertTrue(dico.read("vino").any { it.word.fr == "vin" })
        assertEquals("salir sortir, partir | nous, présent ; nous, passé simple", first("salimos"))
        assertEquals(listOf("quel culot"), dico.sayings(listOf("¡Qué cara más dura!")).map { it.fr })
        assertTrue(dico.read("bronya").isEmpty()); assertTrue(dico.read("chirendito").isEmpty())
    }

    @Test fun understandsGluedPronouns() {
        assertEquals("dar donner | un ordre, avec me et lo", first("dámelo"))
        assertEquals("ayudar", dico.read("ayudarla").first().word.lemma)
        assertEquals("ir", dico.read("vámonos").first().word.lemma)
        assertEquals("preguntar", dico.read("Pregúntale").first().word.lemma)
    }

    @Test fun conjugatesIrregularVerbs() {
        assertEquals(listOf("tengo", "tienes", "tiene", "tenemos", "tenéis", "tienen"), dico.conjugation("tener")!!["p"])
        assertEquals(listOf("fui", "fuiste", "fue", "fuimos", "fuisteis", "fueron"), dico.conjugation("ir")!!["s"])
        assertEquals("subjonctif présent", Reading.TENSES[dico.conjugation("salir")!!.entries.first { it.value[0] == "salga" }.key])
    }

    @Test fun aFailedRequestIsTriedAgainInSilence() {
        val g = SummaryGate()
        g.onSpeech("el sábado vamos a la playa de Bolonia y salimos a las diez de la mañana", 0.0, 5.0)
        val ask = g.poll(12.0, false)!!
        g.giveBack(ask); assertNull(g.poll(30.0, false))
        g.giveBack(ask, failed = true); assertNotNull(g.poll(31.0, false))
    }

    @Test fun setPhrasesNeedTheirContext() {
        fun say(s: String) = dico.sayings(listOf(s)).map { it.lemma }
        assertEquals(listOf("qué va"), say("¡Qué va! No me gusta."))
        assertTrue(say("¿Qué va a hacer Antonio?").isEmpty())
        assertEquals(listOf("ya está"), say("Bueno, ya está."))
        assertTrue(say("Antonio ya está en Cádiz.").isEmpty())
        assertEquals(listOf("cada vez más"), say("Está cada vez más caro."))
        assertEquals(listOf("en casa de"), say("Cenamos en casa de Carmen."))
        assertTrue(say("No me enteré de nada.").isEmpty())
    }

    @Test fun familyAndPoliteOrders() {
        for (w in listOf("hermana", "hija", "cuñada", "vecina", "tía")) assertEquals(w, dico.read(w).first().word.lemma)
        for ((f, l) in listOf("abuelos" to "abuelo", "suegros" to "suegro", "novios" to "novio")) assertEquals(l, dico.read(f).first().word.lemma)
        assertEquals("sentar", dico.read("siéntese").first().word.lemma)
        assertEquals("sentar", dico.read("sentaos").first().word.lemma)
        assertEquals("decir", dico.read("dígame").first().word.lemma)
        assertEquals("ir", dico.read("vete").first().word.lemma)
        val rude = dico.teach("Eres un cabrón, te lo dije en la playa.", { false }, 9).map { it.word.lemma }
        assertFalse("cabrón" in rude)
        assertEquals("mañana.d", dico.teach("Nos vamos mañana.", { false }, 9).first { it.form == "mañana" }.word.key)
        assertEquals("mañana.n", dico.teach("Nos vemos por la mañana.", { false }, 9).first { it.form == "mañana" }.word.key)
        assertTrue(dico.sayings(listOf("Vamos a ver a mis abuelos.")).none { it.lemma == "vamos a ver" })
        assertEquals("sentar", dico.read("siéntate").first().word.lemma)
    }

    @Test fun teachesOnlyRealUsefulWords() {
        val w = dico.teach("Oye, el sábado vamos a la playa de Bolonia. Hay que llevar la sombrilla y la nevera, y comemos en el chirendito con Carmen.", { false }, 9).map { it.word.lemma }
        println("TEACH $w")
        assertTrue("nevera" in w && "sombrilla" in w && "llevar" in w); assertEquals("hay que", w[0]); assertFalse("chirendito" in w || "carmen" in w || "ser" in w || "que" in w)
    }

    @Test fun prefersTheWordsOfTheStory() {
        val w = dico.teach("Subo corriendo, llamo a su puerta, no contesta nadie, y el agua salía por la escalera. Llamé a los bomberos y rompieron la puerta.", { false }).map { it.word.lemma }
        println("TEACH $w"); assertTrue("$w", w.none { it in setOf("ir", "hacer", "llamar", "salir") })
        assertFalse(dico.teach("Los bomberos rompieron la puerta.", { it.lemma == "puerta" }).any { it.word.lemma == "puerta" })
    }

    @Test fun reviewIntervalsGrow() {
        var n = Note("a", "la nevera", "frigo", "", Lang.ES)
        n = n.answered(true, 0); assertEquals(Note.DAY, n.due)
        assertEquals("early answers do not count", n, n.answered(true, 5))
        n = n.answered(true, n.due); assertEquals(4 * Note.DAY, n.due)
        n = n.answered(false, 0); assertEquals(0, n.step); assertEquals(600_000L, n.due)
        assertEquals("failed then known the same evening", 1, n.answered(true, 60_000).step)
        repeat(20) { n = n.answered(true, n.due) }
        val last = n.due; assertEquals(last + 90 * Note.DAY, n.answered(true, last).due)
    }

    @Test fun oneSentenceNeedsNoNumber() = assertEquals(listOf("Avec Antonio ?"), Prompt.parseTranslation("Avec Antonio ?", 1))

    /** Writes the exact prompts for the bench in tools/, when asked to. */
    @Test fun exportPrompts() {
        val out = System.getenv("PROMPTS_OUT") ?: return
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
        java.io.File(out).writeText(Lang.entries.flatMap { f -> Lang.entries.map { t -> Brief("Farouk", Detail.NORMAL, f, t, System.getenv("PROMPTS_DIRECT") != null) } }.joinToString(",\n", "{", "}") { b ->
            q("${b.from}-${b.to}") + ":{\"system\":" + q(Prompt.system(b)) + ",\"online\":" + q(Prompt.online(b)) + ",\"examples\":[" + Prompt.examples(b).joinToString(",") { "[${q(it.first)},${q(it.second)}]" } + "]}"
        })
    }
}
