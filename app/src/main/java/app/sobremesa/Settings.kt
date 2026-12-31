package app.sobremesa

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Engine(val label: String, val hint: String) {
    FAST("Rapide, sur le téléphone", "Gemma E2B. Hors ligne, gratuit, sans limite."),
    PRECISE("Précis, sur le téléphone", "Gemma E4B. Plus juste, plus lent. Conseillé avec 12 Go de mémoire."),
    CLOUD("Internet (clé Gemini)", "Le texte entendu et ton prénom partent chez Google, jamais le son."),
}

data class Prefs(
    val name: String = "",
    val engine: Engine = Engine.FAST,
    val detail: Detail = Detail.NORMAL,
    val pauseSec: Float = 1.8f,
    val voice: Boolean = false,
    val showSpanish: Boolean = false,
    val apiKey: String = "",
    val from: Lang = Lang.ES,
    val to: Lang = Lang.FR,
    val learn: Boolean = false,
) {
    val brief get() = Brief(name, detail, from, to)
    /** The dictionary only exists for this pair; the others still get sentence translations. */
    val hasWords get() = from == Lang.ES && to == Lang.FR
}

object Settings {
    private lateinit var sp: SharedPreferences
    private val flow = MutableStateFlow(Prefs())
    val prefs: StateFlow<Prefs> = flow

    fun init(c: Context) {
        sp = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val d = Prefs()
        flow.value = Prefs(
            name = sp.getString("name", d.name)!!,
            engine = Engine.entries.find { it.name == sp.getString("engine", "") } ?: d.engine,
            detail = Detail.entries.find { it.name == sp.getString("detail", "") } ?: d.detail,
            pauseSec = sp.getFloat("pause", d.pauseSec),
            voice = sp.getBoolean("voice", d.voice),
            showSpanish = sp.getBoolean("spanish", d.showSpanish),
            apiKey = sp.getString("key", "")!!,
            from = Lang.entries.find { it.name == sp.getString("from", "") } ?: d.from,
            to = Lang.entries.find { it.name == sp.getString("to", "") } ?: d.to,
            learn = sp.getBoolean("learn", d.learn),
        )
    }

    fun update(f: (Prefs) -> Prefs) {
        val p = f(flow.value)
        flow.value = p
        sp.edit().putString("name", p.name).putString("engine", p.engine.name).putString("detail", p.detail.name)
            .putFloat("pause", p.pauseSec).putBoolean("voice", p.voice).putBoolean("spanish", p.showSpanish)
            .putString("key", p.apiKey).putString("from", p.from.name).putString("to", p.to.name).putBoolean("learn", p.learn).apply()
    }
}
