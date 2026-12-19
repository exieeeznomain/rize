package app.votify.mobile.data

import android.net.Uri
import app.votify.mobile.VotifyApp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where music comes from right now. */
enum class SourceMode { Embedded, Server }

/**
 * Single entry point for every music-related call in the UI.
 *
 * - [SourceMode.Embedded] (default, «самостоятельное приложение»): search, streaming, lyrics and
 *   playlist import happen on the phone itself via [EmbeddedMusicSource] — no PC, no server.
 * - [SourceMode.Server]: everything is delegated to the user's own Votify backend
 *   (Settings → Сервер), exactly like before.
 *
 * The mode is derived from the saved server address: an empty address means standalone.
 */
class MusicRepository(
    private val api: VotifyApi,
    settingsRepo: SettingsRepository,
    private val scope: CoroutineScope,
) {

    @Volatile
    var mode: SourceMode = SourceMode.Embedded
        private set

    @Volatile
    private var quality: AudioQuality = AudioQuality.Medium

    /** Set when the configured server turned out to be unreachable — stick to standalone. */
    @Volatile
    private var forcedEmbedded = false

    init {
        settingsRepo.settings
            .onEach { s ->
                mode = if (!forcedEmbedded && s.serverUrl.isNotBlank()) SourceMode.Server else SourceMode.Embedded
                quality = s.audioQuality
            }
            .launchIn(scope)

        // A stale saved server address must not break the app: if the server doesn't
        // answer, quietly stay in standalone mode (search/streaming on the phone).
        scope.launch {
            val saved = settingsRepo.settings.first().serverUrl
            if (saved.isNotBlank()) {
                val alive = withTimeoutOrNull(4_000) { runCatching { api.health() }.isSuccess } == true
                if (alive) {
                    // While we're at it, cache the server's Firebase Web Config so
                    // accounts + the theme Workshop also work without the server later.
                    if (FirebaseRest.effectiveConfig(settingsRepo.settings.first().firebaseConfig) == null) {
                        val raw = runCatching { api.firebaseConfig() }.getOrNull()
                        if (raw != null && FirebaseRest.parseConfig(raw) != null) {
                            settingsRepo.setFirebaseConfig(raw)
                        }
                    }
                } else {
                    forcedEmbedded = true
                    mode = SourceMode.Embedded
                }
            }
        }
    }

    val isServerMode: Boolean get() = mode == SourceMode.Server

    // ---- search / browse ----

    suspend fun search(query: String, limit: Int = 24): List<Track> =
        if (isServerMode) api.search(query, limit)
        else io { EmbeddedMusicSource.search(query, limit) }

    suspend fun artist(name: String, limit: Int = 50): List<Track> =
        if (isServerMode) api.artist(name, limit)
        else io { EmbeddedMusicSource.artistTracks(name, limit) }

    suspend fun customWave(
        artistSeeds: List<String>,
        trackSeeds: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
        limit: Int = 20,
    ): List<Track> =
        if (isServerMode) api.customWave(artistSeeds, trackSeeds, exclude, limit)
        else io { EmbeddedMusicSource.wave(artistSeeds, trackSeeds, exclude.toSet(), limit) }

    suspend fun recommendations(limit: Int = 16): List<Track> =
        if (isServerMode) api.recommendations(limit)
        else io { EmbeddedMusicSource.recommendations(limit) }

    /** «В тренде»: живой чарт (на телефоне — Apple Music, на сервере — /api/charts). */
    suspend fun trending(limit: Int = 50): List<Track> = if (isServerMode) {
        // Сервер может быть старой версии без /api/charts — тогда берём рекомендации.
        val chart = runCatching { api.charts(limit) }.getOrNull()
        if (!chart.isNullOrEmpty()) chart else api.recommendations(limit)
    } else {
        io { EmbeddedMusicSource.trendingCis(limit) }
    }

    suspend fun lyrics(track: String, artist: String): LyricsResponse =
        if (isServerMode) api.lyrics(track, artist)
        else io { EmbeddedMusicSource.lyrics(track, artist) }

    // ---- playlist import ----

    suspend fun importPlaylist(url: String): ImportedTracks =
        if (isServerMode && !AppleMusicParser.isAppleMusicUrl(url)) {
            runCatching {
                if ("soundcloud.com" in url) api.importSoundcloud(url) else api.importPlaylist(url)
            }.getOrElse {
                EmbeddedMusicSource.importPlaylist(url)
            }
        } else {
            EmbeddedMusicSource.importPlaylist(url)
        }

    /**
     * «Нет ссылки?» — imported text lists (TXT/CSV/JSON export or a pasted
     * «Исполнитель — Название» list): resolve every entry to a playable track.
     */
    suspend fun importTrackList(
        batches: List<TrackListParser.Batch<TrackListParser.Candidate>>,
    ): List<TrackListParser.Batch<Track>> =
        if (isServerMode) {
            io {
                batches.map { batch ->
                    TrackListParser.Batch(
                        batch.name,
                        batch.tracks.mapNotNull { cand -> resolveQueryCandidate(cand) },
                    )
                }
            }
        } else {
            io { EmbeddedMusicSource.importTrackList(batches) }
        }

    private suspend fun resolveQueryCandidate(cand: TrackListParser.Candidate): Track? {
        val query = if (cand.artist.isNotBlank()) "${cand.artist} ${cand.title}" else cand.title
        val found = runCatching { api.search(query, 1).firstOrNull() }.getOrNull()
        return found ?: Track(
            id = "txt_${System.currentTimeMillis()}_${Math.abs((cand.title + cand.artist).hashCode())}",
            title = cand.title,
            artist = cand.artist.ifBlank { "Unknown" },
            cover = cand.cover,
            duration = cand.durationSec,
        )
    }

    // ---- streaming ----

    /** Fire-and-forget cache warm-up for upcoming tracks. */
    fun preload(ids: List<String>) {
        if (ids.isEmpty()) return
        if (isServerMode) {
            scope.launch { runCatching { api.preload(ids) } }
        } else {
            scope.launch(Dispatchers.IO) { runCatching { EmbeddedMusicSource.preload(ids, quality) } }
        }
    }

    /**
     * Synchronous stream URL for a track — called on ExoPlayer's loading thread by the
     * ResolvingDataSource in PlaybackService. In server mode this is a pure URL rewrite;
     * in embedded mode it extracts the direct audio URL (cached).
     */
    fun resolveStreamUrlSync(trackId: String): String {
        // Direct local audio: content://, file://, or local: scheme
        if (trackId.startsWith("content://") || trackId.startsWith("file://") || trackId.startsWith("local:")) {
            val raw = trackId.removePrefix("local:")
            if (raw.startsWith("content://")) {
                runCatching {
                    val app = VotifyApp.instance
                    val cacheDir = File(app.filesDir, "local_tracks").apply { mkdirs() }
                    val ext = if (raw.lowercase().contains("flac")) "flac" else "mp3"
                    val cached = File(cacheDir, "cached_${kotlin.math.abs(raw.hashCode())}.$ext")
                    if (cached.exists() && cached.length() > 0) {
                        return Uri.fromFile(cached).toString()
                    }
                    val u = Uri.parse(raw)
                    app.contentResolver.openInputStream(u)?.use { input ->
                        cached.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (cached.exists() && cached.length() > 0) {
                        return Uri.fromFile(cached).toString()
                    }
                }
            }
            return raw
        }
        // Offline first: a downloaded copy plays without any network call.
        if (!isServerMode || trackId.startsWith("am_")) {
            EmbeddedMusicSource.downloadFileFor(trackId)
                ?.takeIf { it.exists() && it.length() > 0 }
                ?.let { return it.toURI().toString() }
            return EmbeddedMusicSource.resolveAudioUrl(trackId, quality)
        }
        return api.streamUrl(trackId)
    }

    // ---- offline downloads ----

    fun isDownloaded(trackId: String): Boolean =
        !isServerMode && EmbeddedMusicSource.isDownloaded(trackId)

    /** Live download progress (trackId → progress) for the UI progress bars. */
    val downloadProgress: StateFlow<Map<String, DownloadProgress>> = DownloadTracker.progress

    /** Ids with a stored offline copy, as observed by the app so far. */
    val downloadedIds: StateFlow<Set<String>> = DownloadTracker.downloaded

    fun downloadStats(): Pair<Int, Long> =
        if (isServerMode) 0 to 0L else EmbeddedMusicSource.downloadStats()

    fun deleteDownload(trackId: String) {
        if (!isServerMode) {
            EmbeddedMusicSource.deleteDownload(trackId)
            DownloadTracker.removeDownloaded(trackId)
        }
    }

    /** Blocking download of one track (true = stored / already present). */
    fun downloadTrackSync(trackId: String): Boolean =
        runCatching { !isServerMode && EmbeddedMusicSource.downloadTrack(trackId, quality).length() > 0 }
            .getOrDefault(false)

    /**
     * Blocking download with live progress reporting into [DownloadTracker] (and via
     * [onProgress] for callers that want the raw numbers). Safe on any thread.
     */
    suspend fun downloadTrackTracked(trackId: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): Boolean {
        if (isServerMode) return false
        DownloadTracker.start(trackId)
        var completed = false
        try {
            withContext(Dispatchers.IO) {
                val downloadContext = kotlinx.coroutines.currentCoroutineContext()
                retryDownload { attempt ->
                    try {
                        EmbeddedMusicSource.downloadTrack(trackId, quality, probeBeforeDownload = attempt > 0) { received, total ->
                            downloadContext.ensureActive()
                            DownloadTracker.update(trackId, received, total)
                            onProgress(received, total)
                        }
                    } catch (e: java.io.IOException) {
                        DiagnosticLogger.logDownload("Download id=$trackId attempt=${attempt + 1}: ${e.javaClass.simpleName}")
                        throw e
                    }
                }
            }
            completed = true
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLogger.logDownload("Download failed: id=$trackId, ${e.javaClass.simpleName}")
            return false
        } finally {
            DownloadTracker.finish(trackId, completed)
        }
    }

    /** One attempt for the playlist queue. A failed item releases the worker before it retries. */
    internal suspend fun downloadPlaylistTrack(
        trackId: String,
        rejectedRecordings: MutableSet<String>,
        onProgress: (Long, Long) -> Unit,
    ): Boolean {
        if (isServerMode) return false
        DownloadTracker.start(trackId)
        var completed = false
        try {
            withContext(Dispatchers.IO) {
                val downloadContext = kotlinx.coroutines.currentCoroutineContext()
                EmbeddedMusicSource.downloadTrack(
                    trackId, quality,
                    probeBeforeDownload = true,
                    rejectedRecordings = rejectedRecordings,
                    deferAlternatives = true,
                ) { received, total ->
                    downloadContext.ensureActive()
                    DownloadTracker.update(trackId, received, total)
                    onProgress(received, total)
                }
            }
            completed = true
            return true
        } finally {
            DownloadTracker.finish(trackId, completed)
        }
    }

    /** Mark ids as downloaded after scanning the offline storage. */
    fun seedDownloaded(ids: Set<String>) = DownloadTracker.seedDownloaded(ids)

    fun exportTrack(
        context: android.content.Context,
        trackId: String,
        title: String,
        artist: String,
        format: String = "opus",
        coverUrl: String = "",
    ): Boolean = EmbeddedMusicSource.exportTrackToPublicDownloads(context, trackId, title, artist, format, coverUrl)

    fun exportTrackToTreeUri(
        context: android.content.Context,
        treeUri: android.net.Uri,
        trackId: String,
        title: String,
        artist: String,
        format: String = "opus",
        coverUrl: String = "",
    ): Boolean = EmbeddedMusicSource.exportTrackToTreeUri(context, treeUri, trackId, title, artist, format, coverUrl)

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}
