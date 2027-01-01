package app.sobremesa

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.os.LocaleList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Interface texts, in the language chosen in the settings, else the one of the phone, else English. */
fun t(fr: String, en: String, es: String) = when (java.util.Locale.getDefault().language) { "fr" -> fr; "es" -> es; else -> en }

/** Android keeps the choice itself: it also shows in the phone's settings, under the languages of the app. */
enum class AppLang(val tag: String, private val own: String) {
    PHONE("", ""), EN("en", "English"), ES("es", "Español"), FR("fr", "Français");

    val label get() = own.ifEmpty { t("Comme le téléphone", "Same as the phone", "Como el móvil") }

    companion object {
        private fun manager(c: Context) = c.getSystemService(LocaleManager::class.java)
        fun now(c: Context) = manager(c).applicationLocales.let { l -> if (l.isEmpty) PHONE else entries.find { it.tag == l[0].language } ?: PHONE }
        fun choose(c: Context, l: AppLang) { manager(c).applicationLocales = LocaleList.forLanguageTags(l.tag) }
    }
}

enum class Engine(private val names: () -> Pair<String, String>) {
    FAST({ t("Rapide, sur le téléphone", "Fast, on the phone", "Rápido, en el móvil") to t("Gemma E2B. Hors ligne, gratuit, sans limite.", "Gemma E2B. Offline, free, no limit.", "Gemma E2B. Sin conexión, gratis, sin límite.") }),
    PRECISE({ t("Précis, sur le téléphone", "Precise, on the phone", "Preciso, en el móvil") to t("Gemma E4B. Plus juste, plus lent. Conseillé avec 12 Go de mémoire.", "Gemma E4B. More accurate, slower. For phones with 12 GB of memory.", "Gemma E4B. Más exacto, más lento. Para móviles con 12 GB de memoria.") }),
    CLOUD({ t("Internet", "Internet", "Internet") to t("Le plus rapide et le plus juste, et le téléphone ne chauffe pas. Le son et le texte partent sur Internet : dis-le aux autres.", "The fastest and most accurate, and the phone stays cool. The sound and the text go over the Internet: tell the others.", "Lo más rápido y exacto, y el móvil no se calienta. El sonido y el texto van por Internet: avisa a los demás.") });

    val label get() = names().first
    val hint get() = names().second
}

/** How long people get to finish: [pauseSec] of silence, or [maxSec] when nobody ever pauses. */
enum class Pace(private val names: () -> Pair<String, String>, val pauseSec: Double, val maxSec: Double, val onlinePause: Double, val onlineMax: Double) {
    FAST({ t("Rapide", "Fast", "Rápido") to t("Je résume dès 0,8 s de silence, et toutes les 15 secondes si personne ne s'arrête. Une histoire peut être coupée en deux.", "I sum up after 0.8 s of silence, and every 15 seconds if nobody stops. A story may be cut in two.", "Resumo tras 0,8 s de silencio, y cada 15 segundos si nadie para. Una historia puede quedar partida en dos.") }, 0.8, 15.0, 0.5, 10.0),
    BALANCED({ t("Équilibré", "Balanced", "Equilibrado") to t("Je résume après 1,2 s de silence, et au bout de 35 secondes au plus tard.", "I sum up after 1.2 s of silence, and after 35 seconds at the latest.", "Resumo tras 1,2 s de silencio, y a los 35 segundos como máximo.") }, 1.2, 35.0, 1.0, 15.0),
    PATIENT({ t("Patient", "Patient", "Paciente") to t("Je laisse finir les longues histoires : 1,8 s de silence, et 65 secondes au plus tard.", "I let long stories end: 1.8 s of silence, and 65 seconds at the latest.", "Dejo terminar las historias largas: 1,8 s de silencio, y 65 segundos como máximo.") }, 1.8, 65.0, 2.0, 30.0);

    val label get() = names().first
    fun hint(e: Engine) = if (e != Engine.CLOUD) names().second else onlineMax.toInt().let { s ->
        t("Un résumé au moins toutes les $s secondes, même si personne ne s'arrête. Une pause le fait venir plus tôt.", "A summary at least every $s seconds, even if nobody stops. A pause brings it sooner.", "Un resumen al menos cada $s segundos, aunque nadie pare. Una pausa lo adelanta.") }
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
    /** Internet engine: who recognises the speech, then who writes, with one key each. */
    val earKey: String = "",
    val host: Host = Host.entries[0],
    val keys: Map<Host, String> = emptyMap(),
    /** Cloudflare wants an account number next to the key. */
    val account: String = "",
    val from: Lang = if (Lang.phone == Lang.ES) Lang.EN else Lang.ES,
    val to: Lang = Lang.phone,
    val learn: Boolean = false,
) {
    fun has(h: Host) = !keys[h].isNullOrBlank() && (h != Host.CLOUDFLARE || account.isNotBlank())
    /** Never write the keys anywhere by accident. */
    override fun toString() = "Prefs(engine=$engine, host=$host, pace=$pace, direct=$direct)"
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
            pace = Pace.entries.find { it.name == sp.getString("pace", "") } ?: when (sp.getFloat("pause", 1.8f)) { // Before 1.2, a number of seconds.
                in 0f..1f -> Pace.FAST; in 2f..9f -> Pace.PATIENT; else -> d.pace },
            direct = sp.getBoolean("direct", d.direct),
            voice = sp.getBoolean("voice", d.voice),
            showSpanish = sp.getBoolean("spanish", d.showSpanish),
            earKey = sp.getString("key-ear", "")!!,
            account = sp.getString("account", "")!!,
            host = Host.entries.find { it.name == sp.getString("host", "") } ?: d.host,
            // Before 1.3 there was only one key, for Gemini.
            keys = Host.entries.associateWith { sp.getString("key-${it.name}", if (it == Host.GEMINI) sp.getString("key", "") else "")!! }.filterValues { it.isNotEmpty() },
            from = Lang.entries.find { it.name == sp.getString("from", "") } ?: d.from,
            to = Lang.entries.find { it.name == sp.getString("to", "") } ?: d.to,
            learn = sp.getBoolean("learn", d.learn),
        )
        // Changing the language of the app later must not change the one people read.
        if (!sp.contains("to")) update { it }
    }

    fun update(f: (Prefs) -> Prefs) {
        val p = f(flow.value)
        flow.value = p
        sp.edit().putString("name", p.name).putString("engine", p.engine.name).putString("detail", p.detail.name)
            .putString("pace", p.pace.name).putBoolean("direct", p.direct).putBoolean("voice", p.voice).putBoolean("spanish", p.showSpanish)
            .putString("key-ear", p.earKey).putString("account", p.account).putString("host", p.host.name).apply { Host.entries.forEach { putString("key-${it.name}", p.keys[it].orEmpty()) } }.putString("from", p.from.name).putString("to", p.to.name).putBoolean("learn", p.learn).apply()
    }
}
