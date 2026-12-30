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

    @Test fun patienceStretchesTheLimits() {
        val g = SummaryGate(4.5); g.onSpeech(words(150), 0.0, 60.0)
        assertNull(g.poll(60.0, true))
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
}
