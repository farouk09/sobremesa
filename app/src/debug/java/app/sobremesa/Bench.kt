package app.sobremesa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Plays one recording to several settings of the recogniser at the same time and logs what each understood:
 * adb shell am broadcast -n app.sobremesa/.Bench --es wav files/x.wav --es runs "base;exact,mode=max_accuracy;plain,gain=1,keyterms_prompt="
 */
class Bench : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val data = File(c.dataDir, i.getStringExtra("wav") ?: return).readBytes()
        val p = Settings.prefs.value
        val heard = ConcurrentHashMap<String, MutableList<String>>()
        val ears = i.getStringExtra("runs").orEmpty().split(';').map { run ->
            val parts = run.split(',')
            val name = parts[0]
            val opts = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }
            val said = heard.getOrPut(name) { mutableListOf() }
            val ear = OnlineEar(p.earKey, Lang.ES, p.name, extra = (opts - "gain").mapValues { it.value.ifEmpty { null } }, hear = object : OnlineEar.Listener {
                override fun partial(turn: Int, text: String) {}
                override fun final(turn: Int, text: String) { synchronized(said) { said += text } }
                override fun trouble(message: String?, fatal: Boolean) { Log.i("Bench", "$name: trouble $message") }
            })
            Gain((opts["gain"] ?: "8").toFloat()) to ear
        }
        thread {
            var next = System.nanoTime()
            val pcm = ShortArray(512)
            for (at in 44 until data.size - 1023 step 1024) {
                next += 32_000_000
                ((next - System.nanoTime()) / 1_000_000).let { if (it > 0) Thread.sleep(it) }
                ears.forEach { (g, ear) ->
                    for (k in pcm.indices) pcm[k] = ((data[at + 2 * k].toInt() and 0xff) or (data[at + 2 * k + 1].toInt() shl 8)).toShort()
                    g.apply(pcm); ear.send(pcm)
                }
            }
            ears.map { (_, e) -> thread { e.close() } }.forEach { it.join() }
            heard.forEach { (n, l) -> Log.i("Bench", "$n| " + l.joinToString(" ")) }
            Log.i("Bench", "done")
        }
    }
}
