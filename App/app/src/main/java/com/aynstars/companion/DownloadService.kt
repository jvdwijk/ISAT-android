package com.aynstars.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps a game download going when the app isn't in front (another app, screen off): a
 * foreground service (type dataSync) with a progress notification and a Pause button, plus a
 * wake lock and a Wi-Fi lock (copied from Omori Dual Space). The download
 * itself stays in [GameDownload]; this only keeps the process alive and shows where it is.
 * Started by [GameDownload.start], stops itself when the download isn't busy any more and leaves
 * a short note ("Installed" / "Paused at n %" / the failure).
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    /** The download being shown, and the job that follows it. */
    private var watched: GameDownload? = null
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) GameDownload.active.pause()
        // Debug builds: download tests over adb with no screen opened (see debugDownload).
        if (BuildConfig.DEBUG && intent?.action == ACTION_DEBUG) debugDownload(this, intent)
        // startForeground must follow every startForegroundService call, even the Pause one, and
        // its channel must exist (a start from outside the app skipped start(): crash, 0.2.2 test).
        ensureChannel(this)
        val dl = GameDownload.active
        startForeground(ID, build(dl), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watched !== dl) {
            if (watched == null) acquireLocks()
            watched = dl
            watcher?.cancel()
            watcher = scope.launch {
                // Whole percents and 0.1 MB/s steps, and at most one update a second within a phase:
                // at ~12 MB/s the steps alone came faster than Android's 5 a second, and it dropped
                // updates ("Package enqueue rate is 5.0. Shedding", fresh-install test 2026-12-23).
                // A newer value cancels a waiting one (collectLatest), so the latest is shown.
                var lastPost = 0L
                var lastPhase: GameDownload.Phase? = null
                dl.state.map { Triple(it.phase, it.percent.toInt(), it.speed / 100_000) to it.message }
                    .distinctUntilChanged().collectLatest {
                        var s = dl.state.value
                        if (!s.running) { finish(dl); return@collectLatest }
                        val wait = NOTIFY_EVERY_MS - (SystemClock.elapsedRealtime() - lastPost)
                        if (s.phase == lastPhase && wait > 0) {
                            delay(wait)
                            s = dl.state.value
                            if (!s.running) { finish(dl); return@collectLatest }
                        }
                        lastPost = SystemClock.elapsedRealtime()
                        lastPhase = s.phase
                        getSystemService(NotificationManager::class.java).notify(ID, build(dl))
                    }
            }
        }
        // Not restarted by the system: the download lives in this process and is gone with it.
        return START_NOT_STICKY
    }

    private fun finish(dl: GameDownload) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        endNote(dl)?.let { getSystemService(NotificationManager::class.java).notify(ID_END, it) }
        stopSelf()
    }

    private fun acquireLocks() {
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "asat:download").apply { setReferenceCounted(false); acquire(3 * 3600_000L) }
        @Suppress("DEPRECATION")
        wifi = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "asat:download").apply { setReferenceCounted(false); acquire() }
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun build(dl: GameDownload): Notification {
        val s = dl.state.value
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(dl.game.title)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
        when (s.phase) {
            GameDownload.Phase.Downloading -> {
                // No speed while only files already there are being checked (it reads 0).
                b.setContentText("Downloading ${s.percent.toInt()} %" + if (s.speed > 0) "  ·  ${"%.1f".format(s.speed / 1_048_576.0)} MB/s" else "")
                b.setProgress(100, s.percent.toInt(), false)
                b.addAction(Notification.Action.Builder(null, "Pause", PendingIntent.getService(
                    this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)).build())
            }
            GameDownload.Phase.Checking -> b.setContentText("Checking files ${s.percent.toInt()} %").setProgress(100, s.percent.toInt(), false)
            else -> b.setContentText(s.message ?: "Connecting to Steam…").setProgress(0, 0, true)
        }
        return b.build()
    }

    private fun endNote(dl: GameDownload): Notification? {
        val s = dl.state.value
        val text = when (s.phase) {
            GameDownload.Phase.Installed -> "Installed"
            GameDownload.Phase.Paused -> "Paused at ${s.percent.toInt()} %"
            GameDownload.Phase.Failed -> s.message ?: "Download failed."
            else -> return null
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(dl.game.title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
    }

    companion object {
        private const val TAG = "ASAT-download"
        private const val CHANNEL = "downloads"
        private const val ID = 1
        private const val ID_END = 2
        private const val NOTIFY_EVERY_MS = 1000L
        private const val ACTION_PAUSE = "com.aynstars.companion.PAUSE_DOWNLOAD"
        private const val ACTION_DEBUG = "com.aynstars.companion.DEBUG_DOWNLOAD"

        private fun ensureChannel(context: Context): NotificationManager {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
            }
            return nm
        }

        fun start(context: Context) {
            val nm = ensureChannel(context)
            nm.cancel(ID_END)
            runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) }
                .onFailure { Log.w(TAG, "foreground service not started", it) }
        }
    }
}
