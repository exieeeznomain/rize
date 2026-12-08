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

    init {
        refresh()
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
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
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

            // Якоря — то, что человек реально слушал/любит: по ним ищем похожее.
            val trackSeeds = (favorites.take(4) + recentTracks.take(8))
                .distinctBy { it.id }
                .map { "${it.artist} ${it.title}".trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(6)

            val personal = artistSeeds.isNotEmpty() || trackSeeds.isNotEmpty()

            val result = if (personal) {
                runCatching {
                    music.customWave(
                        artistSeeds = artistSeeds,
                        trackSeeds = trackSeeds,
                        exclude = recentTracks.map { it.id },
                        limit = 24,
                    )
                }.recoverCatching { music.recommendations(limit = 20) }
            } else {
                runCatching { music.recommendations(limit = 20) }
            }

            result
                .onSuccess { tracks ->
                    val wave = if (tracks.isEmpty() && personal) {
                        runCatching { music.recommendations(limit = 20) }.getOrDefault(emptyList())
                    } else {
                        tracks
                    }

                    // For You tracks: recommended tracks
                    val forYouTracks = if (wave.size > 8) wave.drop(8) else wave

                    // Playlists: only real playlists created by users from DB
                    val localPlaylists = runCatching { library.playlists.first() }.getOrDefault(emptyList())
                    val playlistItems = localPlaylists.map { pl ->
                        HomePlaylistItem(
                            id = pl.id,
                            name = pl.name,
                            subtitle = appContext.getString(R.string.home_tracks_count, pl.trackCount),
                            cover = pl.cover,
                            isLocal = true,
                        )
                    }

                    // Artists: only real artists from user's history, playlists, or onboarding picks
                    val allArtists = artistSeeds.map { name ->
                        HomeArtistItem(
                            name = name,
                            followers = appContext.getString(R.string.home_library_subtitle),
                            avatarUrl = wave.firstOrNull { it.artist.contains(name, true) }?.cover,
                        )
                    }.distinctBy { it.name.lowercase() }

                    // Releases: derive only from real wave tracks
                    val releaseItems = wave.take(6).map { t ->
                        HomeReleaseItem(
                            title = t.title,
                            artist = t.artist,
                            cover = t.cover,
                            track = t,
                        )
                    }

                    _state.update {
                        it.copy(
                            wave = if (personal && wave.isNotEmpty()) wave else wave.shuffled(),
                            forYouTracks = forYouTracks,
                            forYouPlaylists = playlistItems,
                            forYouArtists = allArtists,
                            forYouReleases = releaseItems,
                            waveSource = if (personal && wave.isNotEmpty()) WaveSource.Personal else WaveSource.Generic,
                            seeds = artistSeeds,
                            isLoading = false,
                        )
                    }
                    music.preload(wave.take(2).map { t -> t.id })
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = e.message ?: "error",
                            forYouPlaylists = emptyList(),
                            forYouArtists = emptyList(),
                            forYouReleases = emptyList(),
                        )
                    }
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
