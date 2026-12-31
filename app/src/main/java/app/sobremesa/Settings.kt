package app.sobremesa

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Interface texts: French on a French phone, English elsewhere. */
fun t(fr: String, en: String) = if (java.util.Locale.getDefault().language == "fr") fr else en

enum class Engine(private val names: () -> Pair<String, String>) {
    FAST({ t("Rapide, sur le téléphone", "Fast, on the phone") to t("Gemma E2B. Hors ligne, gratuit, sans limite.", "Gemma E2B. Offline, free, no limit.") }),
    PRECISE({ t("Précis, sur le téléphone", "Precise, on the phone") to t("Gemma E4B. Plus juste, plus lent. Conseillé avec 12 Go de mémoire.", "Gemma E4B. More accurate, slower. For phones with 12 GB of memory.") }),
    CLOUD({ t("Internet (clé Gemini)", "Internet (Gemini key)") to t("Le texte entendu et ton prénom partent chez Google, jamais le son.", "What was heard, as text, and your first name go to Google. Never the sound.") });

    val label get() = names().first
    val hint get() = names().second
}

/** How long people get to finish: [pauseSec] of silence, or [maxSec] when nobody ever pauses. */
enum class Pace(private val names: () -> Pair<String, String>, val pauseSec: Double, val maxSec: Double) {
    FAST({ t("Rapide", "Fast") to t("Je résume dès 0,8 s de silence, et toutes les 15 secondes si personne ne s'arrête. Une histoire peut être coupée en deux.", "I sum up after 0.8 s of silence, and every 15 seconds if nobody stops. A story may be cut in two.") }, 0.8, 15.0),
    BALANCED({ t("Équilibré", "Balanced") to t("Je résume après 1,2 s de silence, et au bout de 35 secondes au plus tard.", "I sum up after 1.2 s of silence, and after 35 seconds at the latest.") }, 1.2, 35.0),
    PATIENT({ "Patient" to t("Je laisse finir les longues histoires : 1,8 s de silence, et 65 secondes au plus tard.", "I let long stories end: 1.8 s of silence, and 65 seconds at the latest.") }, 1.8, 65.0);

    val label get() = names().first
    val hint get() = names().second
}

data class Prefs(
    val name: String = "",
    val engine: Engine = Engine.FAST,
    val detail: Detail = Detail.NORMAL,
    val pace: Pace = Pace.BALANCED,
    /** Translate sentence by sentence while people talk, instead of summing up. */
    val direct: Boolean = false,
    val voice: Boolean = false,
    val showSpanish: Boolean = false,
    val apiKey: String = "",
    val from: Lang = if (Lang.phone == Lang.ES) Lang.EN else Lang.ES,
    val to: Lang = Lang.phone,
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
            pace = Pace.entries.find { it.name == sp.getString("pace", "") } ?: d.pace,
            direct = sp.getBoolean("direct", d.direct),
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
            .putString("pace", p.pace.name).putBoolean("direct", p.direct).putBoolean("voice", p.voice).putBoolean("spanish", p.showSpanish)
            .putString("key", p.apiKey).putString("from", p.from.name).putString("to", p.to.name).putBoolean("learn", p.learn).apply()
    }
}
