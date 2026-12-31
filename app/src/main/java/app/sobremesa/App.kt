package app.sobremesa

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        // The summariser runs in a second process, which must not touch the notes.
        if (getProcessName() == packageName) { Carnet.init(this); Dico.load(this) }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, t("Écoute en cours", "Listening", "Escucha en curso"), NotificationManager.IMPORTANCE_LOW))
    }
    companion object { const val CHANNEL = "listen" }
}
