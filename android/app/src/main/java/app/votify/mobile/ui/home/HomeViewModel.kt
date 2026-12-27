package app.votify.mobile.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.votify.mobile.R
import app.votify.mobile.data.LibraryRepository
import app.votify.mobile.data.Track
import app.votify.mobile.data.MusicRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import app.votify.mobile.data.DownloadTracker

enum class WaveSource { Personal, Generic }

data class HomePlaylistItem(
    val id: Long = 0,
    val name: String,
    val subtitle: String,
    val cover: String?,
    val isLocal: Boolean = false,
)

data class HomeArtistItem(
    val name: String,
    val followers: String,
    val avatarUrl: String?,
)

data class HomeReleaseItem(
    val title: String,
    val artist: String,
    val cover: String?,
    val track: Track? = null,
)

data class HomeUiState(
    /** Tracks shown as orbit bubbles around the big Play and used as the wave queue. */
    val wave: List<Track> = emptyList(),
    val forYouTracks: List<Track> = emptyList(),
    val forYouPlaylists: List<HomePlaylistItem> = emptyList(),
    val forYouArtists: List<HomeArtistItem> = emptyList(),
    val forYouReleases: List<HomeReleaseItem> = emptyList(),
    /** Whether the wave was built from the user's history or from generic recommendations. */
    val waveSource: WaveSource = WaveSource.Generic,
    /** The artists the wave was seeded with (for the caption under the hero). */
    val seeds: List<String> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
)

class HomeViewModel(
    private val music: MusicRepository,
    private val library: LibraryRepository,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    /** Distinct recently played tracks — drives the «Недавние» card. */
    val recent: StateFlow<List<Track>> =
        library.recent(limit = 30).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteCount: StateFlow<Int> =
        library.favoriteCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Текст текущей песни — одна строка под «Моей волной». */
    private val _lyrics = MutableStateFlow<app.votify.mobile.data.Lyrics?>(null)
    val lyrics: StateFlow<app.votify.mobile.data.Lyrics?> = _lyrics

    private var refreshJob: Job? = null
    private var owner: String? = null

    init {
        viewModelScope.launch {
            library.currentUserId.collect { uid ->
                if (uid != owner) refresh()
            }
        }
    }

    /** Грузим текст песни для строки на главной; неудача — просто пустая строка. */
    fun loadLyrics(track: Track?) {
        viewModelScope.launch {
            _lyrics.value = null
            if (track == null) return@launch
            _lyrics.value = runCatching { music.lyrics(track.title, track.artist) }
                .getOrNull()
                ?.let { app.votify.mobile.data.Lyrics.from(it) }
        }
    }

    /**
     * «Моя волна»: seeded by what the user actually listens to.
     *  - artist seeds  = top artists from the play history (by play count)
     *  - track seeds   = "artist title" of the most recent listens (keeps the wave anchored)
     *  - exclude       = the recent tracks themselves, so the wave brings *new* music
     * Falls back to the generic /api/recommendations when there is no history yet.
     */
    fun refresh(extraArtistSeeds: List<String> = emptyList()) {
        refreshJob?.cancel()
        val uid = library.currentUserId.value
        if (owner != uid) _state.value = HomeUiState()
        owner = uid
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val cache = appContext.getSharedPreferences("wave", Context.MODE_PRIVATE)
            val key = "tracks:$uid"
            val cached = withContext(Dispatchers.IO) {
                runCatching { Json.decodeFromString<List<Track>>(cache.getString(key, null) ?: "[]") }
                    .getOrDefault(emptyList())
            }
            val recentTracks = runCatching { library.recent(limit = 30).first() }.getOrDefault(emptyList())
            val playlistArtists = runCatching { library.playlistArtists(limit = 8) }.getOrDefault(emptyList())
            val onboardingArtists = runCatching {
                app.votify.mobile.data.parseCustomPrefs(
                    app.votify.mobile.VotifyApp.instance.settings.settings.first().customPrefs
                ).preferredArtists
            }.getOrDefault(emptyList())
            // Wave seeds: what the user PLAYS (history) + COLLECTS (playlists) + CHOSE during onboarding.
            val artistSeeds = (
                runCatching { library.topArtists(limit = 6) }.getOrDefault(emptyList()) +
                    playlistArtists +
                    extraArtistSeeds +
                    onboardingArtists
                )
                .filter { it.isNotBlank() }
                .distinct()
                .take(8)
            val favorites = runCatching { library.favorites.first() }.getOrDefault(emptyList())

            val fallback = waveFallback(
                _state.value.wave.ifEmpty { cached }, recentTracks, favorites,
                DownloadTracker.downloaded.value,
            )
            val localPlaylists = runCatching { library.playlists.first() }.getOrDefault(emptyList())
            ensureActive()
            _state.update { current ->
                current.copy(
                    wave = fallback,
                    forYouTracks = fallback,
                    forYouPlaylists = localPlaylists.map { pl ->
                        HomePlaylistItem(
                            id = pl.id,
                            name = pl.name,
                            subtitle = appContext.getString(R.string.home_tracks_count, pl.trackCount),
                            cover = pl.cover,
                            isLocal = true,
                        )
                    },
                )
            }

            // Якоря — то, что человек реально слушал/любит: по ним ищем похожее.
            val trackSeeds = (favorites.take(4) + recentTracks.take(8))
                .distinctBy { it.id }
                .map { "${it.artist} ${it.title}".trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(6)

            val personal = artistSeeds.isNotEmpty() || trackSeeds.isNotEmpty()

            val personalized = if (personal) runCatching {
                music.customWave(artistSeeds, trackSeeds, recentTracks.map { it.id }, limit = 24)
            }.getOrDefault(emptyList()) else emptyList()
            ensureActive()
            val fresh = personalized.ifEmpty {
                runCatching { music.recommendations(limit = 20) }.getOrDefault(emptyList()).shuffled()
            }
            ensureActive()
            val wave = fresh.ifEmpty { fallback }
            _state.update {
                it.copy(
                    wave = wave,
                    forYouTracks = if (wave.size > 8) wave.drop(8) else wave,
                    forYouArtists = artistSeeds.map { name ->
                        HomeArtistItem(
                            name = name,
                            followers = appContext.getString(R.string.home_library_subtitle),
                            avatarUrl = wave.firstOrNull { track -> track.artist.contains(name, true) }?.cover,
                        )
                    }.distinctBy { artist -> artist.name.lowercase() },
                    forYouReleases = wave.take(6).map { t -> HomeReleaseItem(t.title, t.artist, t.cover, t) },
                    waveSource = if (personalized.isNotEmpty()) WaveSource.Personal else WaveSource.Generic,
                    seeds = artistSeeds,
                    isLoading = false,
                    error = if (wave.isEmpty()) appContext.getString(R.string.home_wave_empty) else null,
                )
            }
            if (fresh.isNotEmpty()) {
                cache.edit().putString(key, Json.encodeToString(fresh.take(24))).apply()
            }
        }
    }

    fun playSearch(query: String, onPlay: (List<Track>, Int) -> Unit) {
        viewModelScope.launch {
            val tracks = runCatching { music.search(query, limit = 16) }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) {
                onPlay(tracks, 0)
            }
        }
    }
}

internal fun waveFallback(
    cached: List<Track>,
    recent: List<Track>,
    favorites: List<Track>,
    downloaded: Set<String>,
): List<Track> = (cached + recent + favorites)
    .filter { it.id.isNotBlank() }
    .distinctBy { it.id }
    .sortedByDescending { it.id in downloaded }
    .take(24)
