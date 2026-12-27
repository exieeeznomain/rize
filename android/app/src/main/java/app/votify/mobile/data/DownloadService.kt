package app.votify.mobile.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.votify.mobile.MainActivity
import app.votify.mobile.R
import app.votify.mobile.VotifyApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * Offline downloads run in a foreground service: the process survives the screen being off
 * and the notification shows the live percentage, so it is obvious what is happening and
 * how much is left.
 *
 * Progress maths:
 *  * one track — bytes received / Content-Length;
 *  * a batch — (tracks done + the current track's fraction) / batch size.
 *
 * When the server sends no Content-Length the bar is indeterminate and only the
 * «трек N из M» counter moves.
 */
class DownloadService : Service() {

    private data class QueuedTrack(
        val id: String, val title: String, val artist: String, val cover: String,
        val export: Boolean, val tree: android.net.Uri?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var queue = DownloadQueue<QueuedTrack>(parallel = DOWNLOAD_WORKERS)
    private var worker: Job? = null
    private var cancelled = false
    private val fractions = mutableMapOf<String, Double>()
    private val rejectedRecordings = mutableMapOf<QueuedTrack, MutableSet<String>>()
    private var lastIndex = -1
    private var lastPercent = -1
    private var lastPush = 0L

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            DiagnosticLogger.logDownload("DownloadService: CANCEL requested")
            cancelled = true
            queue = DownloadQueue(parallel = DOWNLOAD_WORKERS)
            stopWorker()
            DownloadTracker.clearAllProgress()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        val exportToDevice = intent?.getBooleanExtra(EXTRA_EXPORT_TO_DEVICE, false) == true
        val targetTreeUri = intent?.getStringExtra(EXTRA_TARGET_TREE_URI)?.let(android.net.Uri::parse)
        val ids = intent?.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        if (ids.isEmpty()) {
            if (worker?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        val titles = intent?.getStringArrayListExtra(EXTRA_TITLES).orEmpty()
        val artists = intent?.getStringArrayListExtra(EXTRA_ARTISTS).orEmpty()
        val covers = intent?.getStringArrayListExtra(EXTRA_COVERS).orEmpty()
        DiagnosticLogger.logDownload("DownloadService: queued=${ids.size}, exportToDevice=$exportToDevice, customFolder=${targetTreeUri != null}")
        ids.forEachIndexed { i, id ->
            queue.add(QueuedTrack(id, titles.getOrElse(i) { "" }, artists.getOrElse(i) { "" },
                covers.getOrElse(i) { "" }, exportToDevice, targetTreeUri))
        }

        push(queue.completed, queue.total, titles.firstOrNull().orEmpty(), queue.completed * 100 / queue.total, known = false)
        if (worker?.isActive != true) {
            cancelled = false
            worker = scope.launch {
                do {
                    drain(queue)
                } while (queue.completed < queue.total)
                finish()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cancelled = true
        stopWorker()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopWorker() {
        worker?.cancel()
        worker = null
    }

    private suspend fun drain(batch: DownloadQueue<QueuedTrack>) {
        val music = VotifyApp.instance.music
        batch.drain(onFailure = { item, error ->
            rejectedRecordings.remove(item)
            DiagnosticLogger.logDownload("Download failed: id=${item.id}, ${error.javaClass.simpleName}")
        }) { item ->
            val slot = item.id + "|" + item.export + "|" + item.tree
            try {
                updateProgress(batch, slot, item.title, 0, -1)
                val excluded = rejectedRecordings.getOrPut(item) { mutableSetOf() }
                val ok = music.downloadPlaylistTrack(item.id, excluded) { received, bytes ->
                    scope.launch {
                        if (batch === queue && slot in fractions) updateProgress(batch, slot, item.title, received, bytes)
                    }
                }
                rejectedRecordings.remove(item)
                if (!ok || !item.export) ok else withContext(Dispatchers.IO) {
                    val format = VotifyApp.instance.getCurrentCustomPrefs().downloadFormat
                    if (item.tree != null) {
                        music.exportTrackToTreeUri(this@DownloadService, item.tree, item.id, item.title, item.artist, format, item.cover)
                    } else {
                        music.exportTrack(this@DownloadService, item.id, item.title, item.artist, format, item.cover)
                    }
                }
            } finally {
                fractions.remove(slot)
            }
        }
    }

    private fun updateProgress(batch: DownloadQueue<QueuedTrack>, slot: String, title: String, received: Long, bytes: Long) {
        val fraction = if (bytes > 0) (received.toDouble() / bytes).coerceIn(0.0, 1.0) else 0.0
        fractions[slot] = maxOf(fractions[slot] ?: 0.0, fraction)
        val percent = ((batch.completed + fractions.values.sum()) * 100 / batch.total).toInt().coerceIn(0, 99)
        throttledPush(batch.completed, batch.total, title, percent, known = bytes > 0 || batch.completed > 0)
    }

    /** Notification posts are rate-limited: percent changes only, at most ~3 per second. */
    @Synchronized
    private fun throttledPush(index: Int, total: Int, title: String, percent: Int, known: Boolean) {
        if (percent == lastPercent && index == lastIndex) return
        val now = SystemClock.elapsedRealtime()
        if (percent != 100 && percent != 0 && now - lastPush < 330) return
        lastPush = now
        lastIndex = index
        lastPercent = percent
        push(index, total, title, percent, known)
    }

    @Synchronized
    private fun push(index: Int, total: Int, title: String, percent: Int, known: Boolean) {
        val text = when {
            total > 1 && known && percent == 0 -> "${index + 1}/$total · $title"
            total > 1 && known -> getString(R.string.notif_download_queue, index + 1, total, percent)
            total > 1 -> getString(R.string.notif_download_queue_preparing, index + 1, total)
            known -> getString(R.string.notif_download_track, title, percent)
            else -> getString(R.string.notif_download_preparing)
        }
        val notification = buildNotification(text, percent, indeterminate = !known, ongoing = true)
        runCatching { startForegroundCompat(notification) }
    }

    /** API 29+ wants the foreground-service type explicitly (dataSync is declared in the manifest). */
    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun finish() {
        val ok = queue.done
        val bad = queue.failed
        val total = ok + bad
        DiagnosticLogger.logDownload("DownloadService: finish ok=$ok, failed=$bad, cancelled=$cancelled")
        val text = when {
            cancelled -> getString(R.string.notif_download_cancelled)
            bad == 0 && total == 1 -> getString(R.string.notif_download_done_one)
            bad == 0 -> getString(R.string.notif_download_done, ok, total)
            else -> getString(R.string.notif_download_failed, ok, total, bad)
        }
        // Keep the short result visible, then let Android clear it. The download
        // progress notification must not become a permanent completed card.
        val notification = buildNotification(text, 0, indeterminate = false, ongoing = false)
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
            // Leave the result in the shade, but stop being a foreground service.
            stopForeground(STOP_FOREGROUND_DETACH)
        }
        queue = DownloadQueue(parallel = DOWNLOAD_WORKERS)
        lastPercent = -1
        cancelled = false
        stopSelf()
    }

    private fun buildNotification(text: String, percent: Int, indeterminate: Boolean, ongoing: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            // В статус-баре нужен силуэт (система красит иконку одним цветом),
            // поэтому берём знак без подложки.
            .setSmallIcon(R.drawable.ic_votify_mark)
            .setContentTitle(getString(R.string.notif_download_title))
            .setContentText(text)
            .setProgress(100, percent, indeterminate)
            .setOngoing(ongoing)
            .setTimeoutAfter(if (ongoing) 0L else 8_000L)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .apply {
                if (ongoing) addAction(
                    NotificationCompat.Action.Builder(0, getString(R.string.notif_download_cancel), cancel).build()
                )
            }
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_downloads),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_downloads_desc)
            setSound(null, null)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {

        private const val ACTION_CANCEL = "app.votify.mobile.action.CANCEL_DOWNLOADS"
        const val ACTION_DOWNLOAD_PLAYLIST = "app.votify.mobile.action.DOWNLOAD_PLAYLIST"
        private const val EXTRA_IDS = "ids"
        private const val EXTRA_TITLES = "titles"
        private const val EXTRA_ARTISTS = "artists"
        private const val EXTRA_COVERS = "covers"
        private const val EXTRA_EXPORT_TO_DEVICE = "export_to_device"
        private const val EXTRA_TARGET_TREE_URI = "target_tree_uri"
        private const val DOWNLOAD_WORKERS = 4
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4201

        fun startPlaylist(
            context: Context,
            ids: List<String>,
            titles: List<String> = emptyList(),
            artists: List<String> = emptyList(),
            covers: List<String> = emptyList(),
            exportToDevice: Boolean = false,
            targetTreeUri: android.net.Uri? = null,
        ) {
            if (ids.isEmpty()) return
            // Bound Binder payloads even for hundreds of long artwork URLs.
            ids.indices.chunked(64).forEach { indices ->
                val intent = Intent(context, DownloadService::class.java).apply {
                    action = ACTION_DOWNLOAD_PLAYLIST
                    putStringArrayListExtra(EXTRA_IDS, ArrayList(indices.map { ids[it] }))
                    putStringArrayListExtra(EXTRA_TITLES, ArrayList(indices.map { titles.getOrNull(it).orEmpty() }))
                    if (exportToDevice) {
                        putStringArrayListExtra(EXTRA_ARTISTS, ArrayList(indices.map { artists.getOrNull(it).orEmpty() }))
                        putStringArrayListExtra(EXTRA_COVERS, ArrayList(indices.map { covers.getOrNull(it).orEmpty().takeIf { url -> url.length <= 2048 }.orEmpty() }))
                        putExtra(EXTRA_EXPORT_TO_DEVICE, true)
                        if (targetTreeUri != null) putExtra(EXTRA_TARGET_TREE_URI, targetTreeUri.toString())
                    }
                }
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { startBestEffort(context, intent) }
            }
        }

        fun cancel(context: Context) {
            DownloadTracker.clearAllProgress()
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
        }

        /**
         * Queue [ids] for offline download. [titles] is optional and only used for the
         * notification text (positional match with [ids]).
         */
        fun start(context: Context, ids: List<String>, titles: List<String> = emptyList()) {
            if (ids.isEmpty()) return
            val intent = Intent(context, DownloadService::class.java)
                .putStringArrayListExtra(EXTRA_IDS, ArrayList(ids))
                .putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { startBestEffort(context, intent) }
        }

        /** Last resort: no foreground service allowed right now — try a plain start. */
        private fun startBestEffort(context: Context, intent: Intent) {
            runCatching { context.startService(intent) }
        }
    }
}
