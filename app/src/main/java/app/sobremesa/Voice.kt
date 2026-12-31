package app.sobremesa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.speech.tts.TextToSpeech

/**
 * Reads summaries in the reader's language, only into earphones: on the loudspeaker the whole table would hear them,
 * and the microphone would pick up the app's own voice.
 */
/** Some voices are computed on a server: the text must stay on the phone, so take one that works offline. */
fun TextToSpeech.speakOffline(l: java.util.Locale): Int {
    val r = setLanguage(l)
    if (r < TextToSpeech.LANG_AVAILABLE) return r
    if (voice?.isNetworkConnectionRequired != true) return r
    val local = voices.orEmpty().filter { !it.isNetworkConnectionRequired && it.locale.language == l.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
    voice = local.maxWithOrNull(compareBy({ it.locale.country == l.country }, { it.quality })) ?: return TextToSpeech.LANG_MISSING_DATA
    return r
}

class Voice(private val c: Context, private val onProblem: (String) -> Unit) {
    @Volatile private var ready = false
    private var queued = 0
    private val tts: TextToSpeech = TextToSpeech(c) { status -> setup(status) }
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = hush() }

    init { c.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }

    private fun setup(status: Int) {
        if (status != TextToSpeech.SUCCESS) return onProblem(t("La synthèse vocale du téléphone ne démarre pas.", "The phone's text-to-speech does not start.", "La síntesis de voz del móvil no arranca."))
        val to = Settings.prefs.value.to
        val lang = tts.speakOffline(to.locale)
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED)
            return onProblem(t("Il manque la voix en ${to.prompt}. Installe-la dans les paramètres de synthèse vocale du téléphone.", "The ${to.label} voice is missing. Install it in the phone's text-to-speech settings.", "Falta la voz en ${to.label.lowercase()}. Instálala en los ajustes de síntesis de voz del móvil."))
        tts.setSpeechRate(1.1f)
        tts.setAudioAttributes(MEDIA)
        ready = true
    }

    fun say(text: String) {
        if (!ready || !(headphones(c) || testOnSpeaker)) return
        if (tts.speakOffline(Settings.prefs.value.to.locale) < TextToSpeech.LANG_AVAILABLE) return
        if (!tts.isSpeaking) queued = 0
        // Too far behind the table: drop the old ones and read the latest.
        val mode = if (queued >= 2) { queued = 0; TextToSpeech.QUEUE_FLUSH } else TextToSpeech.QUEUE_ADD
        queued++
        val r = tts.speak(text, mode, null, System.nanoTime().toString())
        if (BuildConfig.DEBUG) android.util.Log.i(ListenService.TAG, "spoken=${r == TextToSpeech.SUCCESS}")
    }

    fun hush() { runCatching { tts.stop() } }
    fun close() { runCatching { c.unregisterReceiver(unplugged) }; hush(); tts.shutdown() }

    companion object {
        var testOnSpeaker = false
        val MEDIA = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        private val EARS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)
        /** Where sound really goes, not just what is connected. */
        fun headphones(c: Context) = c.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(MEDIA).any { it.type in EARS }
    }
}
