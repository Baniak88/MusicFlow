package app.musicflow.playback.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.playback.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps downloads going while MusicFlow is in the background (a "data sync" foreground service).
 * It runs only while downloads are queued or running and stops by itself afterwards, or while
 * they wait for Wi-Fi. Progress is shown in its notification (visible when notifications are
 * allowed for MusicFlow) and in Library → Downloaded.
 */
@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var downloads: TrackDownloads
    @Inject lateinit var diagnostics: DiagnosticsLog

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channel()
        val started = runCatching { foreground(notification(null, 0, 0)) }
        if (started.isFailure) {
            // E.g. the daily data-sync time is used up (Android 15+): downloads continue while the app is open.
            diagnostics.w("download", "Background download service not started: ${started.exceptionOrNull()?.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (watch?.isActive != true) watch = scope.launch {
            downloads.state.collectLatest { s ->
                if (!downloads.isBusy(s)) { stop(); return@collectLatest }
                val running = s.pending.entries.firstOrNull { it.value is DownloadProgress.Running }
                val title = running?.key?.let { downloads.pendingTrack(it)?.title }
                val left = s.pending.values.count { it is DownloadProgress.Queued || it is DownloadProgress.Running }
                val percent = ((running?.value as? DownloadProgress.Running)?.fraction ?: 0f).times(100).toInt()
                // Updating through startForeground (not NotificationManager.notify): the service's own
                // notification needs no POST_NOTIFICATIONS permission, which MusicFlow does not request.
                runCatching { foreground(notification(title, left, percent)) }
            }
        }
        return START_NOT_STICKY
    }

    private fun foreground(n: android.app.Notification) = ServiceCompat.startForeground(
        this, NOTIFICATION_ID, n,
        if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: data-sync services get a few hours a day. Downloads continue while the app is open.
        diagnostics.w("download", "Background download time limit reached")
        stop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.download_channel), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification(title: String?, left: Int, percent: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_musicflow)
        .setContentTitle(getString(R.string.download_title))
        .setContentText(title?.let { getString(R.string.download_text, it, left) } ?: getString(R.string.download_preparing))
        .setProgress(100, percent, title == null || percent == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
        .build()

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 4042

        /** Starts the service (no-op where Android does not allow it now; downloads then run while the app is open). */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
        }
    }
}
