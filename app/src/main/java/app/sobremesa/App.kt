package app.sobremesa

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Écoute en cours", NotificationManager.IMPORTANCE_LOW))
    }
    companion object { const val CHANNEL = "listen" }
}
