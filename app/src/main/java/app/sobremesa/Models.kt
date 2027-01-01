package app.sobremesa

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ModelFile(val url: String, val name: String, val size: Long, val sha256: String)

object Models {
    private const val HF = "https://huggingface.co"
    private const val EAR = "$HF/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/4b0343cafa24552cee726dedd0c36d7aaf97d87d"

    val ear = listOf(
        ModelFile("$EAR/tokens.txt", "tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
        ModelFile("$EAR/joiner.int8.onnx", "joiner.int8.onnx", 6_355_277, "8a71aaccfdba3d451775507a889afd2257d2e754463fd81095a8c8f290f924c2"),
        ModelFile("$EAR/decoder.int8.onnx", "decoder.int8.onnx", 11_845_274, "1fab98fe6c12aded87d2da66272cc9e148d0a0044ce3850a12fe56302ec4a922"),
        ModelFile("$EAR/encoder.int8.onnx", "encoder.int8.onnx", 653_312_951, "11c856ea0e80397aeff33bdb14ff80e7adf67d331da1797626a9c57b16aa1250"),
    )
    private val e2b = ModelFile(
        "$HF/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm",
        "gemma-4-E2B-it.litertlm", 2_481_831_936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415")
    private val e4b = ModelFile(
        "$HF/litert-community/gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/gemma-4-E4B-it.litertlm",
        "gemma-4-E4B-it.litertlm", 3_486_040_064, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d")

    fun brain(e: Engine) = when (e) { Engine.FAST -> e2b; Engine.PRECISE -> e4b; Engine.CLOUD -> null }
    /** The Internet engine needs nothing. */
    fun needed(e: Engine) = brain(e)?.let { ear + it }.orEmpty()

    /** The larger model needs a 12 GB phone, which reports a little less. */
    fun fitsPrecise(c: Context) = memory(c) > 10_000_000_000L
    /** Phones sold with 8 GB report a little over 7. */
    fun tooSmall(c: Context) = memory(c) < 6_500_000_000L
    private fun memory(c: Context) = android.app.ActivityManager.MemoryInfo()
        .also { c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }.totalMem

    fun dir(c: Context) = File(c.getExternalFilesDir(null) ?: c.filesDir, "models").apply { mkdirs() }
    fun file(c: Context, m: ModelFile) = File(dir(c), m.name)
    fun missing(c: Context, e: Engine) = needed(e).filter { file(c, it).length() != it.size }

    /** Resumable download; the file only gets its final name once its fingerprint matches. */
    fun download(c: Context, m: ModelFile, cancelled: () -> Boolean, onBytes: (Long) -> Unit) {
        val part = File(dir(c), m.name + ".part")
        if (part.length() > m.size) part.delete()
        if (part.length() < m.size) {
            val from = part.length()
            val con = URL(m.url).openConnection() as HttpURLConnection
            con.connectTimeout = 20_000
            con.readTimeout = 30_000
            if (from > 0) con.setRequestProperty("Range", "bytes=$from-")
            try {
                val code = con.responseCode
                if (code != 200 && code != 206) throw IOException(t("Le serveur a répondu $code pour ${m.name}", "The server answered $code for ${m.name}", "El servidor ha respondido $code para ${m.name}"))
                val append = code == 206
                var done = if (append) from else 0L
                con.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 17)
                        while (true) {
                            if (cancelled()) throw InterruptedException()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onBytes(done)
                        }
                    }
                }
            } finally { con.disconnect() }
        }
        if (part.length() != m.size) throw IOException(t("Téléchargement interrompu (${m.name})", "Download interrupted (${m.name})", "Descarga interrumpida (${m.name})"))
        if (sha256(part) != m.sha256) { part.delete(); throw IllegalStateException(t("Fichier abîmé, à retélécharger (${m.name})", "Damaged file, download it again (${m.name})", "Archivo dañado, descárgalo otra vez (${m.name})")) }
        if (!part.renameTo(file(c, m))) throw IOException(t("Impossible d'enregistrer ${m.name}", "Could not save ${m.name}", "No se ha podido guardar ${m.name}"))
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(1 shl 20); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
