package app.sobremesa

import kotlin.math.abs
import kotlin.math.sqrt

/** Brings quiet voices up slowly, without ever clipping a loud one. [most] = 1 changes nothing. */
class Gain(private val most: Float) {
    // Starts as if the table were loud: a burst of gain in the first seconds made the service lose the voices in a noisy room.
    private var voice = TARGET
    private var now = 1f

    fun apply(pcm: ShortArray) {
        if (most <= 1f || pcm.isEmpty()) return
        var sum = 0.0; var peak = 1
        for (s in pcm) { sum += s.toDouble() * s; peak = maxOf(peak, abs(s.toInt())) }
        val rms = sqrt(sum / pcm.size).toFloat()
        // Follows a louder voice in a few blocks, and forgets it in about ten seconds.
        voice += (rms - voice) * if (rms > voice) .3f else .003f
        val want = (TARGET / maxOf(voice, 1f)).coerceIn(1f, most)
        val top = maxOf(30_000f / peak, 1f)
        val from = minOf(now, top)
        val next = minOf(from + (want - from) * if (want < from) .5f else .05f, top)
        for (i in pcm.indices) pcm[i] = (pcm[i] * (from + (next - from) * i / pcm.size)).toInt().coerceIn(-32_768, 32_767).toShort()
        now = next
    }

    private companion object { const val TARGET = 1_640f } // -26 dB, the usual level of a voice close to a microphone.
}
