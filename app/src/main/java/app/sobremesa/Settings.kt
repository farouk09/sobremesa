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

/** A summary comes after [pauseSec] of silence, or [maxSec] when nobody ever pauses. */
enum class Pace(private val name_: () -> String, val pauseSec: Double, val maxSec: Double) {
    FAST({ t("Rapide", "Fast", "Rápido") }, 0.5, 10.0),
    BALANCED({ t("Équilibré", "Balanced", "Equilibrado") }, 1.0, 15.0),
    PATIENT({ t("Patient", "Patient", "Paciente") }, 2.0, 30.0);

    val label get() = name_()
    val hint get() = maxSec.toInt().let { s ->
        t("Un résumé au moins toutes les $s secondes, même si personne ne s'arrête. Une pause le fait venir plus tôt.", "A summary at least every $s seconds, even if nobody stops. A pause brings it sooner.", "Un resumen al menos cada $s segundos, aunque nadie pare. Una pausa lo adelanta.") }
}

data class Prefs(
    val name: String = "",
    val detail: Detail = Detail.NORMAL,
    val pace: Pace = Pace.BALANCED,
    /** Translate sentence by sentence while people talk, instead of summing up. */
    val direct: Boolean = false,
    val voice: Boolean = false,
    val showSpanish: Boolean = false,
    /** Tell the voices apart, from the next time it listens. */
    val voices: Boolean = false,
    /** Who recognises the speech, then who writes, with one key each. */
    val earKey: String = "",
    val host: Host = Host.entries[0],
    val keys: Map<Host, String> = emptyMap(),
    /** Cloudflare wants an account number next to the key. */
    val account: String = "",
    val from: Lang = if (Lang.phone == Lang.ES) Lang.EN else Lang.ES,
    val to: Lang = Lang.phone,
    /** The app fills the notebook by itself. */
    val collect: Boolean = true,
) {
    /** The chosen service first, then those that can take over. */
    val hosts get() = (listOf(host) + Host.entries).distinct().filter(::has)
    /** Without both keys there is nothing to listen or write with. */
    val ready get() = earKey.isNotBlank() && hosts.isNotEmpty()
    fun has(h: Host) = !keys[h].isNullOrBlank() && (h != Host.CLOUDFLARE || account.isNotBlank())
    /** Never write the keys anywhere by accident. */
    override fun toString() = "Prefs(host=$host, pace=$pace, direct=$direct)"
    val brief get() = Brief(name, detail, from, to, voices = voices)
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
            detail = Detail.entries.find { it.name == sp.getString("detail", "") } ?: d.detail,
            pace = Pace.entries.find { it.name == sp.getString("pace", "") } ?: when (sp.getFloat("pause", 1.8f)) { // Before 1.2, a number of seconds.
                in 0f..1f -> Pace.FAST; in 2f..9f -> Pace.PATIENT; else -> d.pace },
            direct = sp.getBoolean("direct", d.direct),
            voice = sp.getBoolean("voice", d.voice),
            showSpanish = sp.getBoolean("spanish", d.showSpanish),
            voices = sp.getBoolean("apart", d.voices), // In 1.4 another name, and on without asking.
            earKey = sp.getString("key-ear", "")!!,
            account = sp.getString("account", "")!!,
            host = Host.entries.find { it.name == sp.getString("host", "") } ?: if (sp.getString("key", "").isNullOrEmpty()) d.host else Host.GEMINI,
            // Before 1.3 there was only one key, for Gemini.
            keys = Host.entries.associateWith { sp.getString("key-${it.name}", if (it == Host.GEMINI) sp.getString("key", "") else "")!! }.filterValues { it.isNotEmpty() },
            from = Lang.entries.find { it.name == sp.getString("from", "") } ?: d.from,
            to = Lang.entries.find { it.name == sp.getString("to", "") } ?: d.to,
            collect = sp.getBoolean("collect", d.collect),
        )
        // Changing the language of the app later must not change the one people read.
        if (!sp.contains("to") || sp.contains("key")) update { it }
    }

    fun update(f: (Prefs) -> Prefs) {
        val p = f(flow.value)
        flow.value = p
        sp.edit().remove("key").remove("voices").remove("learn").putString("name", p.name).putString("detail", p.detail.name)
            .putString("pace", p.pace.name).putBoolean("direct", p.direct).putBoolean("voice", p.voice).putBoolean("spanish", p.showSpanish).putBoolean("apart", p.voices)
            .putString("key-ear", p.earKey).putString("account", p.account).putString("host", p.host.name).apply { Host.entries.forEach { putString("key-${it.name}", p.keys[it].orEmpty()) } }.putString("from", p.from.name).putString("to", p.to.name).putBoolean("collect", p.collect).apply()
    }
}
