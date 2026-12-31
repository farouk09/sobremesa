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
        val todo = needed.filter { Models.file(this, it).length() != it.size }.sumOf { it.size - java.io.File(Models.dir(this), it.name + ".part").length() }
        // The GPU also keeps a prepared copy of the model.
        val spare = when (Settings.prefs.value.engine) { Engine.FAST -> 1_000_000_000L; Engine.PRECISE -> 2_500_000_000L; Engine.CLOUD -> 100_000_000L }
        val free = Models.dir(this).usableSpace
        if (free < todo + spare) {
            state.value = Download(error = String.format(t("Il manque de la place : libère environ %.1f Go puis réessaie.", "Not enough space: free up about %.1f GB and try again.", "Falta espacio: libera unos %.1f GB y vuelve a intentarlo."), (todo + spare - free) / 1e9))
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY
        }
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
                        val part = java.io.File(Models.dir(this@DownloadService), m.name + ".part")
                        while (true) {
                            var last = 0L
                            val before0 = part.length()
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
                                // Only cuts without any progress count: a slow night of Wi-Fi must not give up.
                                if (part.length() > before0) tries = 0
                                if (++tries >= 8 || stop) throw e
                                Thread.sleep(3000L * tries)
                            }
                        }
                    }
                    before += m.size
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                error = t("${e.message ?: e.javaClass.simpleName}. Appuie de nouveau : le téléchargement reprendra où il s'est arrêté.", "${e.message ?: e.javaClass.simpleName}. Tap again: the download will continue where it stopped.", "${e.message ?: e.javaClass.simpleName}. Toca otra vez: la descarga seguirá donde se quedó.")
            }
            if (!stop) state.value = Download(false, error = error)
            else if (state.value.running) state.value = Download()
            if (lock.isHeld) lock.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun note(pct: Int): Notification = Notification.Builder(this, App.CHANNEL)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle(t("Téléchargement des modèles", "Downloading the models", "Descargando los modelos")).setProgress(100, pct, false)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setOngoing(true).build()

    /** Android allows about six hours of background download a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stop = true
        state.value = Download(error = t("Android a mis le téléchargement en pause. Appuie de nouveau : il reprendra où il s'est arrêté.", "Android paused the download. Tap again: it will continue where it stopped.", "Android ha pausado la descarga. Toca otra vez: seguirá donde se quedó."))
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { stop = true; scope.cancel(); super.onDestroy() }

    companion object { val state = MutableStateFlow(Download()) }
}
