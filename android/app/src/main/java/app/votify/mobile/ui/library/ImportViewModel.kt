package app.votify.mobile.ui.library

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.votify.mobile.data.AppleCatalog
import app.votify.mobile.data.ApplePlaylist
import app.votify.mobile.data.LibraryRepository
import app.votify.mobile.data.Track
import app.votify.mobile.data.MusicRepository
import app.votify.mobile.data.TrackListParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One ready-to-save group of tracks — one future playlist. */
data class ImportBatch(val name: String, val tracks: List<Track>)

data class ImportUiState(
    val url: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    /** Non-empty after a successful import: one or more named batches of tracks. */
    val batches: List<ImportBatch> = emptyList(),
    /** Editable playlist name; applies to the single-batch import only. */
    val name: String = "",
    val saving: Boolean = false,
)

sealed interface ImportEvent {
    data class Imported(val playlistId: Long, val name: String, val count: Int, val total: Int) : ImportEvent
}

/**
 * «Импортировать из сервиса»: paste a YouTube / Spotify / Apple Music / SoundCloud / Yandex
 * playlist URL — the backend (or the embedded engine) resolves it to tracks. When there is
 * no link, tracks come from a TXT/CSV/JSON export file or a pasted «Исполнитель — Название»
 * list. The result is saved as local playlist(s) in Room.
 */
class ImportViewModel(
    private val music: MusicRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state

    private val _events = MutableSharedFlow<ImportEvent>(extraBufferCapacity = 2)
    val events: SharedFlow<ImportEvent> = _events

    fun onUrlChange(v: String) = _state.update { it.copy(url = v) }

    fun onNameChange(v: String) = _state.update { it.copy(name = v.take(80)) }

    fun import() {
        val url = _state.value.url.trim()
        if (url.isEmpty() || _state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, batches = emptyList(), name = "") }
            runCatching { music.importPlaylist(url) }
                .onSuccess { imported ->
                    val batchName = imported.name?.takeIf { n -> n.isNotBlank() } ?: defaultName()
                    _state.update {
                        it.copy(
                            loading = false,
                            batches = listOf(ImportBatch(batchName, imported.tracks)),
                            name = batchName,
                        )
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    _state.update { it.copy(loading = false, error = e.message ?: "Import failed") }
                }
        }
    }

    /** «Списком»: одна строка — один трек («Исполнитель — Название»). */
    fun importFromText(text: String) {
        if (_state.value.loading) return
        val candidates = TrackListParser.parsePlainLines(text)
        if (candidates.isEmpty()) {
            _state.update { it.copy(error = "Не удалось найти треки в тексте") }
            return
        }
        _state.update { it.copy(loading = true, error = null, url = "", batches = emptyList(), name = "") }
        viewModelScope.launch {
            runCatching { music.importTrackList(listOf(TrackListParser.Batch("Импорт из списка", candidates))) }
                .onSuccess { resolved ->
                    _state.update { st ->
                        st.copy(
                            loading = false,
                            batches = resolved.map { ImportBatch(it.name, it.tracks) },
                            name = resolved.firstOrNull()?.name ?: defaultName(),
                        )
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    _state.update { it.copy(loading = false, error = e.message ?: "Import failed") }
                }
        }
    }

    /** «Из файла»: TXT / CSV / JSON export (Apple Music / PC client exports included). */
    fun importFromFiles(uris: List<Uri>, context: Context) {
        if (uris.isEmpty() || _state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, url = "", batches = emptyList(), name = "") }
            runCatching {
                withContext(Dispatchers.IO) {
                    val direct = mutableListOf<ImportBatch>()
                    val likes = mutableListOf<TrackListParser.Candidate>()
                    val playlists = mutableListOf<TrackListParser.Batch<TrackListParser.Candidate>>()
                    var plainCandidates = mutableListOf<TrackListParser.Candidate>()
                    for (uri in uris) {
                        val text = readText(uri, context) ?: continue
                        val apple = AppleCatalog.readExport(text)
                        if (apple != null) {
                            direct += ImportBatch(apple.name, ApplePlaylist.materialize(apple))
                            continue
                        }
                        val parsed = TrackListParser.parseExport(text)
                        if (parsed != null) {
                            likes += parsed.likes
                            playlists += parsed.playlists
                        } else {
                            plainCandidates += TrackListParser.parsePlainLines(text)
                        }
                    }
                    direct to buildBatches(likes, playlists, plainCandidates)
                }
            }.onSuccess { (direct, batches) ->
                if (direct.isEmpty() && batches.isEmpty()) {
                    _state.update { it.copy(loading = false, error = "Не удалось найти треки в выбранных файлах") }
                    return@onSuccess
                }
                val resolved = direct + runCatching {
                    if (batches.isEmpty()) emptyList() else music.importTrackList(batches).map { ImportBatch(it.name, it.tracks) }
                }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    emptyList()
                }
                if (resolved.isEmpty()) {
                    _state.update { it.copy(loading = false, error = "Не удалось найти треки в выбранных файлах") }
                } else {
                    _state.update { st ->
                        st.copy(
                            loading = false,
                            batches = resolved,
                            name = resolved.firstOrNull()?.name ?: defaultName(),
                        )
                    }
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _state.update { it.copy(loading = false, error = e.message ?: "Import failed") }
            }
        }
    }

    /** Create a local playlist for every batch and add all its tracks. */
    fun saveToLibrary() {
        val s = _state.value
        if (s.batches.isEmpty() || s.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            var firstId = 0L
            var firstName = ""
            var added = 0
            var total = 0
            s.batches.forEachIndexed { index, batch ->
                val name = if (s.batches.size == 1) {
                    s.name.trim().ifEmpty { batch.name }
                } else {
                    batch.name
                }
                val (id, count) = try {
                    library.importPlaylist(name, batch.tracks)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    _state.update { it.copy(saving = false, batches = s.batches.drop(index),
                        error = e.message ?: "Не удалось сохранить плейлист") }
                    return@launch
                }
                if (index == 0) {
                    firstId = id
                    firstName = name
                }
                total += batch.tracks.size
                added += count
            }
            _state.update { it.copy(saving = false, url = "", batches = emptyList(), name = "") }
            _events.tryEmit(ImportEvent.Imported(firstId, firstName, added, total))
        }
    }

    /**
     * Import user's local audio files (.mp3, .wav, .flac, .m4a):
     * Audio is played locally from storage, while high-res artwork and metadata are fetched from outside.
     */
    fun importLocalTracks(uris: List<Uri>, context: Context) {
        if (uris.isEmpty() || _state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, batches = emptyList(), name = "Мои треки") }
            val loadedTracks = withContext(Dispatchers.IO) {
                val list = mutableListOf<Track>()
                for (uri in uris) {
                    try {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }

                        var rawTitle: String? = null
                        var rawArtist: String? = null
                        var durationMs: Long = 0

                        val mmr = MediaMetadataRetriever()
                        try {
                            mmr.setDataSource(context, uri)
                            rawTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                            rawArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                            val durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            durationMs = durStr?.toLongOrNull() ?: 0L
                        } catch (_: Exception) {
                        } finally {
                            runCatching { mmr.release() }
                        }

                        var rawFileName: String? = null
                        val cursor = context.contentResolver.query(uri, null, null, null, null)
                        cursor?.use { c ->
                            val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIndex >= 0 && c.moveToFirst()) {
                                rawFileName = c.getString(nameIndex)
                            }
                        }

                        if (rawTitle.isNullOrBlank() && !rawFileName.isNullOrBlank()) {
                            val cleanName = rawFileName!!.substringBeforeLast(".")
                            if (" - " in cleanName) {
                                val parts = cleanName.split(" - ", limit = 2)
                                rawArtist = parts[0].trim()
                                rawTitle = parts[1].trim()
                            } else {
                                rawTitle = cleanName
                            }
                        }

                        val cleanTitle = rawTitle?.takeIf { it.isNotBlank() } ?: "Трек"
                        val cleanArtist = rawArtist?.takeIf { it.isNotBlank() } ?: ""
                        val durationSec = (durationMs / 1000).toInt()

                        val ext = when {
                            rawFileName?.lowercase()?.endsWith(".flac") == true -> "flac"
                            rawFileName?.lowercase()?.endsWith(".wav") == true -> "wav"
                            rawFileName?.lowercase()?.endsWith(".m4a") == true -> "m4a"
                            rawFileName?.lowercase()?.endsWith(".ogg") == true -> "ogg"
                            rawFileName?.lowercase()?.endsWith(".mp3") == true -> "mp3"
                            cleanTitle.lowercase().endsWith(".flac") -> "flac"
                            cleanTitle.lowercase().endsWith(".wav") -> "wav"
                            cleanTitle.lowercase().endsWith(".m4a") -> "m4a"
                            cleanTitle.lowercase().endsWith(".ogg") -> "ogg"
                            cleanTitle.lowercase().endsWith(".mp3") -> "mp3"
                            else -> {
                                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                                if ("flac" in mime) "flac" else if ("wav" in mime) "wav" else if ("mp4" in mime || "aac" in mime) "m4a" else if ("ogg" in mime || "opus" in mime) "ogg" else "flac"
                            }
                        }

                        // Copy audio to local app storage for permanent, seekable playback
                        val localDir = File(context.filesDir, "local_tracks").apply { mkdirs() }
                        val safeFile = File(localDir, "track_${System.currentTimeMillis()}_${kotlin.math.abs(uri.toString().hashCode())}.$ext")
                        try {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                safeFile.outputStream().use { output ->
                                    input.copyTo(output)
                                }
                            }
                        } catch (e: Exception) {
                            android.util.Log.e("ImportViewModel", "Failed to copy audio", e)
                        }

                        val finalAudioPath = if (safeFile.exists() && safeFile.length() > 0) {
                            Uri.fromFile(safeFile).toString()
                        } else {
                            uri.toString()
                        }

                        var extCover = ""
                        var finalTitle = cleanTitle
                        var finalArtist = cleanArtist

                        val searchQuery = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
                        try {
                            val encoded = URLEncoder.encode(searchQuery, "UTF-8")
                            val itunesUrl = URL("https://itunes.apple.com/search?term=$encoded&entity=song&limit=1")
                            val conn = (itunesUrl.openConnection() as HttpURLConnection).apply {
                                connectTimeout = 4000
                                readTimeout = 4000
                                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                            }
                            val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
                            val root = JSONObject(jsonStr)
                            val results = root.optJSONArray("results")
                            if (results != null && results.length() > 0) {
                                val item = results.getJSONObject(0)
                                extCover = item.optString("artworkUrl100", "").replace("100x100bb", "600x600bb")
                                finalTitle = item.optString("trackName", cleanTitle)
                                finalArtist = item.optString("artistName", cleanArtist)
                            }
                        } catch (_: Exception) {
                        }

                        list.add(
                            Track(
                                id = "local:$finalAudioPath",
                                title = finalTitle,
                                artist = finalArtist,
                                duration = durationSec,
                                cover = extCover,
                            )
                        )
                    } catch (_: Exception) {}
                }
                list
            }
            _state.update {
                it.copy(
                    loading = false,
                    batches = if (loadedTracks.isNotEmpty()) {
                        listOf(ImportBatch("Мои треки (${loadedTracks.size})", loadedTracks))
                    } else emptyList(),
                    name = "Мои треки (${loadedTracks.size})",
                    error = if (loadedTracks.isEmpty()) "Не удалось загрузить выбранные файлы" else null
                )
            }
        }
    }

    // ------------------------------------------------------------------ internals

    private fun buildBatches(
        likes: List<TrackListParser.Candidate>,
        playlists: List<TrackListParser.Batch<TrackListParser.Candidate>>,
        plain: List<TrackListParser.Candidate>,
    ): List<TrackListParser.Batch<TrackListParser.Candidate>> {
        val batches = mutableListOf<TrackListParser.Batch<TrackListParser.Candidate>>()
        if (likes.isNotEmpty()) batches.add(TrackListParser.Batch("Любимые треки", likes))
        batches.addAll(playlists)
        if (batches.isEmpty() && plain.isNotEmpty()) {
            batches.add(TrackListParser.Batch("Импорт из файла", plain))
        }
        return batches
    }

    private fun readText(uri: Uri, context: Context): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    private fun defaultName(): String =
        SimpleDateFormat("d MMMM, HH:mm", Locale("ru")).format(Date())
}
