package app.sobremesa

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val INIT = 1
private const val RUN = 2
private const val READY = 3
private const val RESULT = 4
private const val FAILED = 5
private const val PLAIN = 6
private const val PART = 7

/**
 * Hosts Gemma in its own process. The native engine can crash or freeze during a long evening;
 * then only this process dies, while the main one keeps listening and starts a new one.
 */
class BrainService : Service() {
    private val worker = HandlerThread("gemma").apply { start() }
    private var gemma: Gemma? = null

    private val inbox by lazy {
        Messenger(Handler(worker.looper) { m ->
            val reply = m.replyTo
            val d = m.data
            val out = try {
                if (m.what == INIT) {
                    if (gemma == null) gemma = Gemma(this, d.getString("path")!!)
                    Message.obtain(null, READY, m.arg1, Process.myPid()).apply { data = Bundle().apply { putString("where", gemma!!.where) } }
                } else {
                    var last = 0L
                    val part = if (!d.getBoolean("direct")) null else { s: String ->
                        if (System.nanoTime() - last > 80_000_000) { last = System.nanoTime(); reply.send(Message.obtain(null, PART, m.arg1, 0).apply { data = Bundle().apply { putString("text", s) } }) }
                    }
                    val text = if (m.what == PLAIN) gemma!!.plain(d.getString("text")!!) else gemma!!.run(d.getString("text")!!,
                        Brief(d.getString("name")!!, Detail.valueOf(d.getString("detail")!!), Lang.valueOf(d.getString("from")!!), Lang.valueOf(d.getString("to")!!), d.getBoolean("direct")), part)
                    Message.obtain(null, RESULT, m.arg1, 0).apply { data = Bundle().apply { putString("text", text) } }
                }
            } catch (t: Throwable) {
                Log.e(ListenService.TAG, "gemma", t)
                Message.obtain(null, FAILED, m.arg1, 0).apply { data = Bundle().apply { putString("text", t.message ?: t.javaClass.simpleName) } }
            }
            runCatching { reply.send(out) }
            true
        })
    }

    override fun onBind(i: Intent?): IBinder = inbox.binder

    override fun onDestroy() {
        super.onDestroy()
        // Stopped on purpose while loading: that says nothing about the GPU.
        if (gemma == null) Gemma.gpuMark(this).delete()
        // Gives all the memory back at once, and never waits for a frozen native call.
        Process.killProcess(Process.myPid())
    }
}

/** Main-process side: one request at a time, with a deadline, and one retry in a fresh process. */
class RemoteGemma(private val c: Context, private val path: String) : Summarizer {
    override var where = ""
        private set
    @Volatile private var closed = false
    private var link: Link? = null
    private var ticket = 0

    private inner class Link : ServiceConnection {
        val answers = LinkedBlockingQueue<Message>()
        @Volatile var service: Messenger? = null
        @Volatile var dead = false
        @Volatile var pid = 0
        private val back = HandlerThread("brain-replies").apply { start() }
        private val inbox = Messenger(Handler(back.looper) { answers += Message.obtain(it); true })

        override fun onServiceConnected(n: ComponentName?, b: IBinder) { service = Messenger(b) }
        override fun onServiceDisconnected(n: ComponentName?) { dead = true }
        override fun onBindingDied(n: ComponentName?) { dead = true }

        fun ask(what: Int, data: Bundle, seconds: Int, onPart: ((String) -> Unit)? = null): Message {
            val end = System.nanoTime() + seconds * 1_000_000_000L
            val id = ++ticket
            var sent = false
            while (System.nanoTime() < end) {
                if (closed) throw InterruptedException()
                if (dead) throw IOException(t("Le résumeur s'est arrêté", "The summariser stopped", "El resumidor se ha parado"))
                if (!sent) {
                    val s = service
                    if (s == null) { Thread.sleep(30); continue }
                    s.send(Message.obtain(null, what, id, 0).apply { this.data = data; replyTo = inbox })
                    sent = true
                }
                val a = answers.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (a.arg1 != id) continue
                if (a.what == PART) { onPart?.invoke(a.data.getString("text").orEmpty()); continue }
                if (a.what == FAILED) throw IOException(a.data.getString("text"))
                return a
            }
            throw IOException(t("Le résumeur ne répond plus", "The summariser is not responding", "El resumidor no responde"))
        }

        fun drop() {
            runCatching { c.unbindService(this) }
            if (pid != 0) Process.killProcess(pid)
            back.quitSafely()
        }
    }

    private fun connect(): Link = link ?: Link().also { l ->
        if (closed) throw InterruptedException()
        link = l
        if (!c.bindService(Intent(c, BrainService::class.java), l, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) throw IOException(t("Le résumeur ne démarre pas", "The summariser does not start", "El resumidor no arranca"))
        val a = l.ask(INIT, Bundle().apply { putString("path", path) }, 180)
        l.pid = a.arg2
        where = a.data.getString("where").orEmpty()
    }

    private fun <T> twice(block: () -> T): T = try { block() } catch (e: InterruptedException) { reset(); throw e } catch (e: Exception) {
        Log.w(ListenService.TAG, "restarting summariser: ${e.message}")
        reset(); Thread.sleep(500)
        try { block() } catch (e2: Exception) { reset(); throw e2 }
    }

    private fun reset() { link?.drop(); link = null }

    @Synchronized override fun prepare() { try { twice { connect() } } catch (t: Throwable) { reset(); throw t } }

    // The listening thread and a tap on « Traduire » may ask at the same time: one waits for the other.
    @Synchronized override fun run(text: String, b: Brief, p: Prefs, onPart: ((String) -> Unit)?): String = twice {
        connect().ask(RUN, Bundle().apply {
            putString("text", text); putString("name", b.name); putString("detail", b.detail.name)
            putString("from", b.from.name); putString("to", b.to.name); putBoolean("direct", b.direct)
        }, 60, onPart).data.getString("text").orEmpty()
    }

    @Synchronized override fun plain(prompt: String, p: Prefs): String = twice {
        connect().ask(PLAIN, Bundle().apply { putString("text", prompt) }, 60).data.getString("text").orEmpty()
    }

    override fun close() { closed = true; reset(); Gemma.gpuMark(c).delete() }
}
