package app.sobremesa

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

data class Download(val running: Boolean = false, val done: Long = 0, val total: Long = 1, val error: String? = null, val checking: Boolean = false)

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var stop = false

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(2, note(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (state.value.running) return START_NOT_STICKY
        val needed = Models.needed(Settings.prefs.value.engine)
        val total = needed.sumOf { it.size }
        state.value = Download(true, 0, total)
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sobremesa:dl")
        lock.acquire(6 * 3600_000L)
        scope.launch {
            var error: String? = null
            try {
                var before = 0L
                for (m in needed) {
                    if (Models.file(this@DownloadService, m).length() != m.size) {
                        var tries = 0
                        while (true) {
                            var last = 0L
                            try {
                                Models.download(this@DownloadService, m, { stop }) { n ->
                                    val now = System.currentTimeMillis()
                                    if (now - last > 400 || n == m.size) {
                                        last = now
                                        val s = Download(true, before + n, total, checking = n == m.size)
                                        state.value = s
                                        val pct = (100 * s.done / total).toInt()
                                        getSystemService(android.app.NotificationManager::class.java).notify(2, note(pct))
                                    }
                                }
                                break
                            } catch (e: java.io.IOException) {
                                if (++tries >= 8 || stop) throw e
                                Thread.sleep(3000L * tries)
                            }
                        }
                    }
                    before += m.size
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                error = "${e.message ?: e.javaClass.simpleName}. Appuie de nouveau : le téléchargement reprendra où il s'est arrêté."
            }
            state.value = Download(false, error = error)
            if (lock.isHeld) lock.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun note(pct: Int): Notification = Notification.Builder(this, App.CHANNEL)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("Téléchargement des modèles").setProgress(100, pct, false)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setOngoing(true).build()

    override fun onDestroy() { stop = true; scope.cancel(); super.onDestroy() }

    companion object { val state = MutableStateFlow(Download()) }
}
