package app.sobremesa

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun noticesAFirstNameEvenMisspelt() {
        assertTrue(Words.mentions("Farouk, ¿quieres más paella?", "Farouk"))
        assertTrue(Words.mentions("oye Faruk ven", "Farouk"))
        assertFalse(Words.mentions("quiero más paella por favor", "Farouk"))
        assertFalse(Words.mentions("hola", ""))
        for (w in listOf("faro", "farol", "fruta", "favor", "fuerte", "farsa", "fácil", "fama", "barco", "Paco", "fuego", "fui")) assertFalse(w, Words.mentions("el $w de mi casa", "Farouk"))
        for (w in listOf("Farouk", "Faruk", "Farruk", "Faruc", "farouk.", "¿Farouk?", "Farouq")) assertTrue(w, Words.mentions("oye $w ven", "Farouk"))
        assertTrue(Words.mentions("Ana, ven", "Ana")); assertFalse(Words.mentions("una casa", "Ana")); assertFalse(Words.mentions("Marta viene", "Mario"))
        assertTrue(Words.mentions("Lou, viens", "Lou") && Words.mentions("Hi Ann!", "Ann") && Words.mentions("José, ven", "Jose")); assertFalse(Words.mentions("está allí", "Ali"))
        assertTrue(Words.mentions("Ana, ven", "Anna") && Words.mentions("Teo, ven", "Théo")); for ((s, n) in listOf("Claro, vamos" to "Clara", "María, ven" to "Marie", "Julio, ven" to "Julie")) assertFalse(s, Words.mentions(s, n))
    }

    @Test fun talkingAboutSomebodyIsNotTalkingToThem() {
        for (s in listOf("Farouk, ¿a ti te gusta el pescado?", "¿Quieres pan, Farouk?", "Oye Farouk, ven.", "Mira. Farouk, prueba esto", "¿Farouk?", "Hallo Farouk, komm.", "Hello Farouk, sit down.", "Bonjour Farouk !", "Ciao Farouk, vieni.", "Venga Farouk, come.", "Mira, Farouk, ven.")) assertTrue(s, Words.calls(s, "Farouk"))
        for (s in listOf("Ayer fui con Farouk al mercado.", "A Farouk le gusta el pescado.", "Dile a Farouk que venga.", "Farouk es muy simpático.", "Viene Carmen y Farouk.", "Ho visto Anna e Farouk.", "Que venga Farouk.", "Kennst du Farouk?", "Vienen Ana, Farouk, Luis y Marta.", "¿Quieres pan, Antonio?")) assertFalse(s, Words.calls(s, "Farouk"))
    }

    @Test fun theWriterOnlyLearnsTheNameWhenItWasSaid() {
        val b = Brief("", Detail.NORMAL, Lang.ES, Lang.FR)
        assertFalse("Pour toi" in Prompt.system(b) || Prompt.examples(b).any { "Pour toi" in it.second })
        val c = b.copy(name = "Farouk")
        assertTrue("Farouk" in Prompt.system(c) && Prompt.examples(c).any { it.second.startsWith("Pour toi :") })
        for (f in Lang.entries) for (to in Lang.entries) Prompt.examples(c.copy(from = f, to = to)).last().let { assertTrue("Farouk" in it.first && "Farouk" in it.second && "Pour toi" !in it.second) }
    }

    @Test fun onlySentencesThatWereReallySaidEnterTheNotebook() {
        val heard = "¡Qué cara más dura! Tú no pagues nada, habla con el seguro. ¿Te pongo un poco más de vino?"
        val raw = "- ¿Te pongo un poco más? | Je te ressers un peu ? | Te pongo | pour resservir quelqu'un\n¡Qué cara más dura! | Quel culot ! | qué cara más dura | quand quelqu'un exagère\nMe encanta la playa de noche | J'adore la plage la nuit | Me encanta | pour dire qu'on adore\nno pagues nada | ne paie rien | pagar | ordre\nRIEN"
        assertEquals(listOf("¿Te pongo un poco más?", "¡Qué cara más dura!"), Prompt.parsePicks(raw, heard).map { it.said })
        assertTrue(Prompt.parsePicks("RIEN", heard).isEmpty())
        assertEquals("La baignoire d'Antonio", Prompt.parseTitle("« La baignoire d'Antonio ».\nVoilà"))
    }

    private fun n(front: String, key: String, step: Int = 0, due: Long = 0, dinner: Long = 1) = Note("p:$front", front, "x", "", Lang.ES, step, due, key, dinner, true)

    @Test fun exercisesGetHarder() {
        val l = listOf(n("¿Te pongo un poco más?", "Te pongo"), n("¡Qué cara más dura!", "qué cara"), n("Me da igual, de verdad.", "Me da igual"))
        fun at(s: Int, all: List<Note> = l) = l[0].copy(step = s).drill(all)
        assertEquals(listOf(Drill.UNDERSTAND, Drill.FILL, Drill.FILL, Drill.SAY), (0..3).map { at(it) })
        assertEquals("nothing to choose from yet", Drill.UNDERSTAND, at(1, l.take(2)))
        assertEquals("¿" to " un poco más?", l[0].around); assertEquals("¡" to " más dura!", l[1].around)
        val many = (1..20).map { n("frase $it", "frase", dinner = it.toLong()) } + (1..20).map { n("vieja $it", "vieja", 3, it.toLong()) } + n("mañana", "mañana", 3, 1_000)
        val s = Carnet.session(many, 100)
        assertEquals(Carnet.SESSION, s.size); assertEquals(5, s.count { it.step == 0 }); assertEquals("frase 20", s.first { it.step == 0 }.front); assertTrue(s.none { it.due > 100 })
    }

    @Test fun everyDinnerIsKept() {
        val dir = java.nio.file.Files.createTempDirectory("dinners").toFile()
        fun card(t: Long, s: String) = Card(t, t, s, false, "dicho $s", Lang.ES, Lang.FR)
        val h = 3_600_000L; val day = 24 * h
        try {
            ListenService.cards.value = emptyList()
            Dinners.init(dir, day); assertTrue(Dinners.all.value.isEmpty())
            Dinners.begin(day); ListenService.cards.value = listOf(card(day + 1, "un"), card(day + h, "deux")); Dinners.save(); Dinners.name(Dinners.now.value.id, "La baignoire")
            // A coffee, then back at the same table.
            Dinners.begin(day + 3 * h); assertEquals(2, ListenService.cards.value.size)
            // The next evening is another dinner, without asking.
            Dinners.begin(2 * day); assertTrue(ListenService.cards.value.isEmpty())
            ListenService.cards.value = listOf(card(2 * day + 1, "trois")); Dinners.save()
            assertEquals(listOf("", "La baignoire"), Dinners.all.value.map { it.title })
            // After a restart everything is still there, and the last dinner goes on if it is recent.
            ListenService.cards.value = emptyList(); Dinners.init(dir, 2 * day + h)
            assertEquals(listOf("trois"), ListenService.cards.value.map { it.text })
            val first = Dinners.all.value.last(); assertEquals(2, first.count)
            assertEquals(listOf(card(day + 1, "un"), card(day + h, "deux")), Dinners.cards(first.id))
            Dinners.fresh(2 * day + 2 * h); assertTrue(ListenService.cards.value.isEmpty()); assertEquals(2, Dinners.all.value.size)
            // Asked for, then the app is killed: still a new dinner.
            Dinners.init(dir, 2 * day + 3 * h); assertTrue(ListenService.cards.value.isEmpty()); Dinners.begin(2 * day + 3 * h); assertTrue(ListenService.cards.value.isEmpty())
            // Going back to an old dinner is a choice: listening goes on with it.
            Dinners.resume(first.id, 5 * day); Dinners.begin(5 * day)
            // The microphone failed, or the app was killed: it is still the dinner that was chosen. The next day, it is another one.
            Dinners.begin(5 * day + 1); ListenService.cards.value = emptyList(); Dinners.init(dir, 5 * day + h); Dinners.begin(5 * day + h); assertEquals(2, ListenService.cards.value.size); assertEquals(first.id, Dinners.now.value.id)
            Dinners.name(Dinners.all.value.first().id, "Plus tard"); assertEquals(listOf("Plus tard", "La baignoire"), Dinners.all.value.map { it.title })
            Dinners.begin(6 * day); assertTrue(ListenService.cards.value.isEmpty())
            // A new dinner asked for, begun a little later, then the app is killed: that dinner comes back.
            Dinners.begin(6 * day + h); ListenService.cards.value = listOf(card(6 * day + h + 1, "quatre")); Dinners.save(); val id = Dinners.now.value.id
            ListenService.cards.value = emptyList(); Dinners.init(dir, 6 * day + 2 * h); assertEquals(listOf("quatre"), ListenService.cards.value.map { it.text }); Dinners.delete(id)
            Dinners.resume(first.id, 7 * day); Dinners.delete(first.id); assertTrue(ListenService.cards.value.isEmpty()); assertEquals(listOf("trois"), Dinners.cards(Dinners.all.value.single().id).map { it.text })
        } finally { dir.deleteRecursively(); ListenService.cards.value = emptyList() }
    }


    @Test fun liveExamplesAreTranslations() {
        val b = Brief("Farouk", Detail.NORMAL, Lang.ES, Lang.FR, direct = true)
        assertEquals(4, Prompt.examples(b).size); assertTrue(Prompt.examples(b).last().second.startsWith("Passe-moi le sel"))
        assertFalse("RIEN" in Prompt.system(b))
    }

    @Test fun parsesModelAnswers() {
        assertEquals(Verdict.Nothing, Prompt.parse(" RIEN.\n"))
        assertEquals(Verdict.Nothing, Prompt.parse(""))
        assertEquals(Verdict.Nothing, Prompt.parse("RIEN (ils parlent seulement du pain, du vin et du dessert)"))
        assertEquals(Verdict.Say("Ça coûte 3.500 euros. Marta part lundi.", false), Prompt.parse("Ça coûte 3.500 euros. Marta part lundi. Il faut apporter les vend"))
        assertTrue(Prompt.parse("Rien de grave pour Papa, il va bien.") is Verdict.Say)
        assertTrue(Prompt.parse("Attendre le bus a pris deux heures à Marta.") is Verdict.Say)
        assertEquals(Verdict.Say("On te demande si tu as faim.", true), Prompt.parse("**Pour toi :** on te demande si tu as faim."))
        assertFalse((Prompt.parse("Quelqu'un demande à Farouk s'il aime le poisson.") as Verdict.Say).forYou)
        // Nobody said the first name: the model imagined it.
        assertEquals(Verdict.Say("On te demande si tu as faim.", false), Prompt.parse("Pour toi : on te demande si tu as faim.", called = false))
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
        assertTrue(dico.sayings(listOf("Vamos a ver a mis abuelos.")).none { it.lemma == "vamos a ver" })
        assertEquals("sentar", dico.read("siéntate").first().word.lemma)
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
            q("${b.from}-${b.to}") + ":{\"system\":" + q(Prompt.system(b)) + ",\"examples\":[" + Prompt.examples(b).joinToString(",") { "[${q(it.first)},${q(it.second)}]" } + "]}"
        })
    }
}
