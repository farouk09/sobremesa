package app.sobremesa

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Reads summaries in French. On the loudspeaker the microphone must ignore it, otherwise the app would hear itself. */
class Voice(private val c: Context, private val onProblem: (String) -> Unit) {
    private val pending = AtomicInteger(0)
    @Volatile private var ready = false
    @Volatile private var quietUntil = 0L
    private val tts: TextToSpeech = TextToSpeech(c) { status -> setup(status) }

    val leaksIntoMic: Boolean
        get() = (pending.get() > 0 || System.currentTimeMillis() < quietUntil) && !headphones(c)

    private fun setup(status: Int) {
        if (status != TextToSpeech.SUCCESS) return onProblem("La synthèse vocale du téléphone ne démarre pas.")
        val lang = tts.setLanguage(Locale.FRANCE)
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED)
            return onProblem("La voix française manque : Paramètres > Gestion globale > Synthèse vocale.")
        tts.setSpeechRate(1.1f)
        tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = finished()
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = finished()
            override fun onError(id: String?, code: Int) = finished()
            override fun onStop(id: String?, interrupted: Boolean) = finished()
        })
        ready = true
    }

    private fun finished() {
        quietUntil = System.currentTimeMillis() + 400
        pending.updateAndGet { maxOf(0, it - 1) }
    }

    fun say(text: String) {
        if (!ready) return
        // Too far behind the table: drop the old ones and read the latest.
        val mode = if (pending.get() >= 2) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        pending.incrementAndGet()
        if (tts.speak(text, mode, null, System.nanoTime().toString()) != TextToSpeech.SUCCESS) finished()
    }

    fun hush() { tts.stop() }
    fun close() { tts.stop(); tts.shutdown() }

    companion object {
        private val EARS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)
        fun headphones(c: Context) = c.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in EARS }
    }
}
