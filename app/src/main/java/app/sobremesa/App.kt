package app.sobremesa

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import java.io.File
import kotlin.concurrent.thread

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Carnet.init(this); Dinners.init(this); Dico.load(this)
        // Until 1.2 the app kept more than 3 GB of models on the phone, and the traces of the engine that ran them.
        thread(priority = Thread.MIN_PRIORITY) { runCatching {
            File(getExternalFilesDir(null) ?: filesDir, "models").deleteRecursively(); File(filesDir, "models").deleteRecursively()
            cacheDir.listFiles()?.filter { "gemma" in it.name || "litert" in it.name || it.name == "gpu-try" }?.forEach { it.deleteRecursively() }
        } }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, t("Écoute en cours", "Listening", "Escucha en curso"), NotificationManager.IMPORTANCE_LOW))
    }
    companion object { const val CHANNEL = "listen" }
}
