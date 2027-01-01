package app.sobremesa

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class OnlineTest {
    private fun words(n: Int) = List(n) { "palabra" }.joinToString(" ")
    private fun taken(s: Flow.Step) = (s as Flow.Step.Take).text

    @Test fun aPauseBringsTheSummary() {
        val f = Flow(Pace.BALANCED)
        f.partial(0, words(5), 1.0); f.final(0, words(12), 4.0)
        assertEquals(Flow.Step.Nothing, f.poll(4.5))
        assertEquals(12, Words.count(taken(f.poll(5.1))))
        assertEquals(Flow.Step.Nothing, f.poll(60.0))
    }

    @Test fun nobodyStopsButTheSummaryComesAtTheEndOfASentence() {
        val f = Flow(Pace.BALANCED)
        f.partial(0, "uno", 0.0); f.final(0, words(20), 8.0)
        f.partial(1, "y entonces", 8.3)
        assertEquals(Flow.Step.Nothing, f.poll(14.0))
        assertEquals(words(20), taken(f.poll(15.1)))
        // What was being said goes on, and counts from its own beginning.
        assertEquals(2, f.words)
        f.final(1, "$F fin", 16.0)
        assertEquals("$F fin", taken(f.poll(19.0)))
    }

    @Test fun anEndlessSentenceIsCut() {
        val f = Flow(Pace.BALANCED)
        for (s in 0..14) f.partial(0, words(2 * s + 2), s.toDouble())
        assertEquals(Flow.Step.Nothing, f.poll(14.5))
        assertEquals(Flow.Step.Cut, f.poll(15.0))
        assertEquals(Flow.Step.Nothing, f.poll(15.5))
        f.final(0, words(31), 15.6)
        assertEquals(31, Words.count(taken(f.poll(15.7))))
    }

    @Test fun withoutAnAnswerTheUnfinishedTextIsUsedOnce() {
        val f = Flow(Pace.FAST)
        f.partial(0, words(20), 0.0); f.partial(0, words(25), 9.5)
        assertEquals(Flow.Step.Cut, f.poll(10.0))
        assertEquals(words(25), taken(f.poll(11.3)))
        // The end of the sentence comes late: only what is new in it counts.
        f.partial(0, words(25) + " y se", 11.4)
        assertEquals("y se fue", f.final(0, words(25) + " y se fue", 11.5))
        assertEquals(3, f.words)
        f.final(1, words(8), 13.0)
        assertEquals(11, f.words)
    }

    @Test fun smallTalkIsNotWorthARequestButACallIs() {
        val f = Flow(Pace.BALANCED)
        f.final(0, "Sí, gracias.", 0.0)
        for (s in 1..30) assertEquals(Flow.Step.Nothing, f.poll(s.toDouble()))
        assertEquals(0, f.words)
        f.final(1, "Farouk, ¿quieres pan?", 40.0, called = true)
        val call = taken(f.poll(40.0)); assertEquals("Farouk, ¿quieres pan?", call)
        f.giveBack(call, 41.0) // The network was down: the question is not forgotten.
        assertEquals(call, taken(f.poll(41.1)))
        f.final(2, "Nos vamos mañana a las nueve.", 50.0)
        assertEquals(Flow.Step.Nothing, f.poll(57.0)); assertEquals("Nos vamos mañana a las nueve.", taken(f.poll(58.1)))
    }

    @Test fun aFailedPassageIsSentAgainWithTheRest() {
        val f = Flow(Pace.BALANCED)
        f.final(0, words(10), 0.0)
        val t = taken(f.poll(2.0))
        f.partial(1, "y luego", 2.5)
        f.giveBack(t, 3.0)
        f.final(1, "y luego se fue", 4.0)
        assertEquals("$t y luego se fue", taken(f.poll(5.1)))
        repeat(20) { f.giveBack(words(100), it.toDouble()) }
        assertEquals(Flow.MAX_WORDS, f.words)
    }

    @Test fun liveModeCutsLongSentences() {
        val f = Flow(Pace.PATIENT)
        f.partial(0, "uno dos", 0.0); f.partial(0, words(20), 7.0)
        assertEquals(Flow.Step.Nothing, f.pollLine(7.9))
        assertEquals(Flow.Step.Cut, f.pollLine(8.1))
        f.final(0, "", 8.5)
        assertEquals(Flow.Step.Nothing, f.pollLine(30.0))
    }

    @Test fun codeWordsNeverShowWhileTheyAreWritten() {
        for (s in listOf("", "R", "RIEN", "RIEN.", "P", "Pour", "Pour toi", "Pour toi :", "« Pour toi :", "Pour toi : ")) assertNull(s, Prompt.shown(s))
        assertEquals(Verdict.Say("On te demande", true), Prompt.shown("Pour toi : on te demande"))
        assertEquals(Verdict.Say("Pour tous, c'est", false), Prompt.shown("Pour tous, c'est"))
        assertEquals("Antonio dort. Il y a de", Prompt.shown("Antonio dort. Il y a de")!!.text)
    }

    @Test fun thePromptCarriesOnlyTheLastSummary() {
        val b = Brief("Farouk", Detail.NORMAL, Lang.ES, Lang.FR)
        assertFalse(Prompt.examples(b).any { "Déjà lu" in it.first })
        assertTrue(Prompt.passage("hola", "Antonio dort.").startsWith("Déjà lu :\nAntonio dort."))
        assertFalse("Déjà lu" in Prompt.passage("hola", null))
    }

    // ---- The recogniser, against a server on this computer.

    private class Heard : OnlineEar.Listener {
        val finals = CopyOnWriteArrayList<String>(); val partials = CopyOnWriteArrayList<String>(); val troubles = CopyOnWriteArrayList<Pair<String?, Boolean>>()
        override fun partial(turn: Int, text: String) { partials += text }
        override fun final(turn: Int, text: String) { finals += text }
        override fun trouble(message: String?, fatal: Boolean) { troubles += message to fatal }
    }
    private fun until(what: String, test: () -> Boolean) { repeat(400) { if (test()) return; Thread.sleep(20) }; fail("never: $what") }
    private fun turn(order: Int, text: String, end: Boolean) = JSONObject().put("type", "Turn").put("turn_order", order).put("transcript", text).put("end_of_turn", end).toString()

    private fun server(answer: (Int, RecordedRequest) -> MockResponse) = MockWebServer().apply {
        val n = AtomicInteger()
        dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(n.getAndIncrement(), request) }
        start()
    }

    @Test fun theEarKeepsListeningAfterACut() {
        val bytes = AtomicInteger(); val sent = CopyOnWriteArrayList<String>(); val urls = CopyOnWriteArrayList<String>(); val auth = CopyOnWriteArrayList<String?>()
        server { n, r ->
            urls += r.url.toString(); auth += r.headers["Authorization"]
            MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"Begin","configuration":{"model":"m"}}""") }
                override fun onMessage(webSocket: WebSocket, bytes2: ByteString) {
                    assertEquals(3072, bytes2.size)
                    val frames = bytes.addAndGet(bytes2.size) / 3072
                    if (n == 0 && frames == 1) webSocket.send(turn(0, "hola qué", false))
                    if (n == 0 && frames == 6) webSocket.cancel() // Later: a message still on its way would be lost with the connection.
                }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    sent += text
                    if ("Force" in text) webSocket.send(turn(0, "Hola otra vez.", true))
                    if ("Terminate" in text) { webSocket.send(turn(1, "Adiós.", true)); webSocket.send("""{"type":"Termination"}"""); webSocket.close(1000, null) }
                }
            }).build()
        }.use { s ->
            val h = Heard()
            val ear = OnlineEar("secret", Lang.ES, "Farouk", url = s.url("/v3/ws").toString().replaceFirst("http", "ws"), hear = h)
            val block = ShortArray(512) { 7 }
            until("first sentence kept") { ear.send(block); h.finals.contains("hola qué") }
            val before = bytes.get()
            until("sound again") { ear.send(block); bytes.get() > before + 3072 }
            ear.cut(); until("cut") { h.finals.contains("Hola otra vez.") }
            ear.close()
            assertEquals(listOf("hola qué", "Hola otra vez.", "Adiós."), h.finals.toList())
            assertEquals(2, urls.size); assertEquals("secret", auth[0])
            assertTrue(urls[0], "speech_model=assemblyai-stt-3-7-realtime" in urls[0] && "Farouk" in urls[0] && "secret" !in urls[0])
            assertTrue(h.troubles.none { it.second })
        }
    }

    @Test fun aWrongKeyIsNotTriedAgain() {
        val calls = AtomicInteger()
        server { _, _ -> calls.incrementAndGet(); MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"Error","error_code":1008,"error":"Unauthorized Connection: Invalid API key"}"""); webSocket.close(1008, "See Error message for details") }
        }).build() }.use { s ->
            val h = Heard()
            OnlineEar("bad", Lang.ES, "", url = s.url("/").toString().replaceFirst("http", "ws"), hear = h).use { ear ->
                ear.send(ShortArray(4096)); until("refused") { h.troubles.any { it.second } }
                repeat(40) { ear.send(ShortArray(512)); Thread.sleep(25) }
                assertEquals(1, calls.get())
            }
        }
    }

    @Test fun anotherAppTakesTheMicrophone() {
        val sent = CopyOnWriteArrayList<String>(); val calls = AtomicInteger()
        server { _, _ -> calls.incrementAndGet(); MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"Begin"}"""); webSocket.send(turn(0, "estaba diciendo", false)) }
            override fun onMessage(webSocket: WebSocket, text: String) { sent += text; webSocket.close(1000, null) }
        }).build() }.use { s ->
            val h = Heard()
            OnlineEar("k", Lang.ES, "", url = s.url("/").toString().replaceFirst("http", "ws"), hear = h).use { ear ->
                ear.send(ShortArray(4096)); until("partial") { h.partials.isNotEmpty() }
                ear.pause(); until("ended") { sent.any { "Terminate" in it } }
                until("last words") { h.finals.toList() == listOf("estaba diciendo") }
                Thread.sleep(600); assertEquals(1, calls.get())
                ear.send(ShortArray(4096)); until("back") { calls.get() == 2 }
            }
        }
    }

    // ---- The writer.

    private fun sse(vararg parts: String) = MockResponse.Builder().addHeader("Content-Type", "text/event-stream")
        .body(parts.joinToString("") { "data: " + JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("content", it)))) + "\n\n" } + "data: {\"choices\":[]}\n\ndata: [DONE]\n\n").build()
    private val p = Prefs(name = "Farouk", from = Lang.ES, to = Lang.FR, host = Host.entries[0], keys = mapOf(Host.entries[0] to "a", Host.entries[1] to "b"), account = "x")

    @Test fun theAnswerIsShownWhileItIsWritten() {
        var body = ""
        server { _, r -> body = r.body!!.utf8(); assertEquals("Bearer a", r.headers["Authorization"]); sse("Antonio ", "dort ", "sur le canapé.") }.use { s ->
            val seen = mutableListOf<String>()
            val out = OnlineBrain { s.url("/").toString() }.sum("Antonio dormido en el sofá", "Il y a de l'eau.", p.brief, p) { seen += it }
            assertEquals("Antonio dort sur le canapé.", out)
            assertEquals(listOf("Antonio ", "Antonio dort ", "Antonio dort sur le canapé."), seen)
            val m = JSONObject(body).getJSONArray("messages")
            assertEquals("Déjà lu :\nIl y a de l'eau.\n\nNouveau passage :\nAntonio dormido en el sofá", m.getJSONObject(m.length() - 1).getString("content"))
            assertTrue(JSONObject(body).getBoolean("stream"))
        }
    }

    @Test fun anotherServiceTakesOverWhenTheFreeLimitIsReached() {
        val who = CopyOnWriteArrayList<String?>()
        server { _, r -> who += r.headers["Authorization"]; if (who.last() == "Bearer a") MockResponse.Builder().code(429).addHeader("retry-after", "60").build() else sse("Oui.") }.use { s ->
            val b = OnlineBrain { s.url("/").toString() }
            repeat(2) { assertEquals("Oui.", b.sum("hola", null, p.brief, p) {}) }
            assertEquals(listOf("Bearer a", "Bearer b", "Bearer b"), who.toList())
            val gemini = p.copy(host = Host.entries[1], keys = mapOf(Host.entries[1] to "b"))
            assertEquals(listOf(Host.entries[1]), gemini.hosts)
            val alone = p.copy(keys = mapOf(Host.entries[0] to "a"))
            val e = assertThrows(LimitError::class.java) { b.sum("hola", null, p.brief, alone) {} }
            assertTrue(e.seconds in 50..60)
        }
    }

    @Test fun aRefusedKeyIsSaidClearly() {
        server { _, _ -> MockResponse.Builder().code(401).body("no").build() }.use { s ->
            assertThrows(SettingsError::class.java) { OnlineBrain { s.url("/").toString() }.sum("hola", null, p.brief, p) {} }
        }
        // One bad key and one service that is only down: trying again later does help.
        server { _, r -> MockResponse.Builder().code(if (r.headers["Authorization"] == "Bearer a") 401 else 503).build() }.use { s ->
            val e = assertThrows(java.io.IOException::class.java) { OnlineBrain { s.url("/").toString() }.sum("hola", null, p.brief, p) {} }
            assertFalse(e is SettingsError)
        }
    }

    @Test fun anEmptyAnswerIsAskedToSomebodyElse() {
        server { _, r -> if (r.headers["Authorization"] == "Bearer a") sse() else sse("Oui.") }.use { s ->
            assertEquals("Oui.", OnlineBrain { s.url("/").toString() }.sum("hola", null, p.brief, p) {})
        }
    }

    @Test fun whatWasNotUnderstoodIsSentAgainAfterACut() {
        val frames = CopyOnWriteArrayList<Pair<Int, Byte>>()
        server { n, _ -> MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"Begin"}""") }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                frames += n to bytes[0]
                if (n == 0 && frames.size == 10) webSocket.send(JSONObject(turn(0, "hasta aquí", true)).put("words", org.json.JSONArray().put(JSONObject().put("end", 4 * 96))).toString())
                if (n == 0 && frames.size == 16) webSocket.cancel()
            }
        }).build() }.use { s ->
            val h = Heard()
            OnlineEar("k", Lang.ES, "", url = s.url("/").toString().replaceFirst("http", "ws"), hear = h).use { ear ->
                var i = 0; until("again") { ear.send(ShortArray(1536) { i.toShort() }); i++; Thread.sleep(25); frames.any { it.first == 1 } }
                assertEquals("the first four were understood", 4, frames.first { it.first == 1 }.second.toInt())
                assertEquals(listOf("hasta aquí"), h.finals.toList())
            }
        }
    }

    @Test fun everyVoiceKeepsItsLetter() {
        fun said(vararg w: Pair<String, String?>) = JSONObject().put("transcript", w.joinToString(" ") { it.first }).put("speaker_label", "B")
            .put("words", org.json.JSONArray().apply { w.forEach { (t, who) -> put(JSONObject().put("text", t).apply { if (who != null) put("speaker", who) }) } })
        val v = Voices()
        val one = v.mark(1, said("Llego" to "B", "tarde." to "B", "Sí." to "PENDING", "¿Otra" to "A", "vez?" to null))
        assertEquals("A : Llego tarde.\n? : Sí.\nB : ¿Otra\nA : vez?", Voices.script(one))
        assertEquals("Llego tarde. Sí. ¿Otra vez?", Voices.plain(one))
        assertEquals(5, Words.count(one))
        assertEquals("? : Sí.", Voices.script(v.mark(1, said("Sí." to "PENDING"))))
        assertEquals("A : Vi a Rosa ayer.", Voices.script(v.mark(1, said("Vi" to "B", "a" to "B", "Rosa" to "PENDING", "ayer." to "B"))))
        assertEquals("A : Late.\nB : Again?", Voices.tidy("**A:** Late.\nB\u00a0: Again?")); assertEquals("Late. Again?", Voices.plain("A: Late. Again?"))
        // After a reconnection, A may be anybody.
        assertEquals("C : Hola.", Voices.script(v.mark(2, said("Hola." to "A"))))
        assertEquals("Hola a todos", Voices.script(v.mark(3, JSONObject().put("transcript", "Hola a todos"))))
        assertEquals("A : uno dos\nB : tres", Voices.join(listOf("A : uno", "A : dos\nB : tres")))
        assertEquals("uno dos", Voices.join(listOf("uno", "dos")))
        assertEquals(listOf("Llego tarde", "¿Otra vez?"), Prompt.sentences("A : Llego tarde\nB : ¿Otra vez?"))

        // Cut in the middle, the rest still has its voice; given back, nothing is lost.
        val f = Flow(Pace.BALANCED)
        f.partial(0, v.mark(1, JSONObject().put("transcript", "Llego tarde.")), 0.0); val first = taken(f.takeAll())
        f.final(0, one, 1.0); f.giveBack(first, 1.5)
        assertEquals("? : Llego tarde. Sí.\nB : ¿Otra\nA : vez?", Voices.script(taken(f.takeAll())))
    }

    @Test fun theVoicesAreAskedForOnlyWhenWanted() {
        val urls = CopyOnWriteArrayList<String>()
        server { _, r -> urls += r.url.toString(); MockResponse.Builder().code(503).build() }.use { s ->
            for (on in listOf(false, true)) OnlineEar("k", Lang.ES, "", url = s.url("/").toString().replaceFirst("http", "ws"), apart = on, hear = Heard()).use { ear -> ear.send(ShortArray(2048)); until("call") { urls.any { ("speaker_labels" in it) == on } } }
        }
        val b = Brief("Farouk", Detail.NORMAL, Lang.ES, Lang.FR)
        for (l in Lang.entries) assertEquals(4, Prompt.examples(b.copy(from = l, voices = true))[0].first.removePrefix("Nouveau passage :\n").lines().size)
        for (d in listOf(false, true)) { assertFalse("« A : »" in Prompt.system(b.copy(direct = d))); assertTrue("« A : »" in Prompt.system(b.copy(direct = d, voices = true))) }
    }

    @Test fun aQuietVoiceIsRaisedAndALoudOneIsNotCrushed() {
        fun tone(level: Int) = ShortArray(512) { (level * kotlin.math.sin(it * .2)).toInt().toShort() }
        fun peak(a: ShortArray) = a.maxOf { kotlin.math.abs(it.toInt()) }
        val g = Gain(8f)
        // No burst at the start: in a noisy room, it made the service lose the voices that followed.
        val start = Gain(8f); repeat(30) { val o = tone(1_500); start.apply(o); assertTrue("${peak(o)}", peak(o) <= 1_600) }
        var out = tone(200); repeat(2_000) { out = tone(200); g.apply(out) }
        assertTrue("${peak(out)}", peak(out) in 1_400..1_650)
        out = tone(20_000); g.apply(out); assertTrue("${peak(out)}", peak(out) in 20_000..32_767)
        repeat(10) { out = tone(20_000); g.apply(out) }; assertTrue("${peak(out)}", peak(out) in 19_900..20_100)
        out = tone(200); Gain(1f).apply(out); assertArrayEquals(tone(200), out)
    }

    private companion object { const val F = "y entonces se fue a casa de su hermana" }
}
