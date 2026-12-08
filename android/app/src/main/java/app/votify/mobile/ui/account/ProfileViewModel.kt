package app.votify.mobile.ui.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.votify.mobile.data.ArtistStat
import app.votify.mobile.data.CloudSync
import app.votify.mobile.data.FavTrackInfo
import app.votify.mobile.data.FirebaseRest
import app.votify.mobile.data.ListeningStats
import app.votify.mobile.data.ListeningStatsCalculator
import app.votify.mobile.data.ProfileInfo
import app.votify.mobile.data.SettingsRepository
import app.votify.mobile.data.TopTrackStat
import app.votify.mobile.data.VotifyApi
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.data.toJson
import app.votify.mobile.data.local.VotifyDatabase
import app.votify.mobile.player.PlayerController
import app.votify.mobile.R
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val profile: ProfileInfo? = null,
    /** Нет вошедшего аккаунта — показываем гостевой профиль (как «Гость» на ПК). */
    val isGuest: Boolean = false,
    /** Имя/юзернейм по умолчанию для вошедшего (формула ПК: displayName || почта@…). */
    val fallbackName: String = "Гость",
    val fallbackHandle: String = "guest",
    val publishing: Boolean = false,
    val publishMsg: String? = null,
    // edit form
    val editing: Boolean = false,
    val editName: String = "",
    val editHandle: String = "",
    val editAbout: String = "",
    val editBanner: String = "",
    val editStatus: String = "",
    val editTg: String = "",
    val editDs: String = "",
    val editSite: String = "",
    val editColor: String = "",
    /** Avatar picked from the gallery, not saved yet (data URL). */
    val stagedAvatar: String? = null,
    /** Favorite track picked for the profile, not saved yet. */
    val stagedFav: FavTrackInfo? = null,
    val favCleared: Boolean = false,
    val saving: Boolean = false,
    val savingAvatar: Boolean = false,
    val handleError: String? = null,
)

sealed interface ProfileEvent {
    data class Message(val text: String) : ProfileEvent
}

/**
 * Profile page (same content as the PC version, adapted to a phone):
 * banner, avatar, name, @handle, about, favorite track, playlists with «Опубликовать».
 * Reads/writes the same Firestore documents the web app uses.
 */
class ProfileViewModel(
    private val settingsRepo: SettingsRepository,
    private val database: VotifyDatabase,
    private val appContext: Context,
    private val player: PlayerController,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state

    /** Локальные плейлисты для карточки «Плейлисты» (как на ПК — свои плейлисты). */
    val playlists: StateFlow<List<app.votify.mobile.data.local.PlaylistSummary>> =
        database.playlists().observeSummaries()
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Видна ли статистика прослушиваний всем (синхронизировано с настройками). */
    val statsPublic: StateFlow<Boolean> = settingsRepo.settings
        .map { parseCustomPrefs(it.customPrefs).statsPublic }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Живая статистика прослушиваний, привязанная к аккаунту (облако + локальный кэш). */
    val stats: StateFlow<ListeningStats> = combine(
        app.votify.mobile.VotifyApp.instance.accountStats.snapshot,
        database.favorites().observeCount(),
        playlists,
    ) { snap, favCount, pls ->
        snap.toListeningStats(favCount, pls.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListeningStats())

    private val _events = kotlinx.coroutines.flow.MutableSharedFlow<ProfileEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events = _events

    init {
        viewModelScope.launch { load() }
        // Вход/выход (с экрана логина) — перерисовать профиль
        viewModelScope.launch {
            settingsRepo.account
                .drop(1)
                .collect { load() }
        }
    }

    fun reload() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val acct = settingsRepo.account.first()
        if (acct == null) {
            _state.update { it.copy(loading = false, isGuest = true, profile = null, fallbackName = appContext.getString(R.string.profile_guest_name), fallbackHandle = "guest") }
            return
        }
        // Те же фолбэки, что и на ПК: displayName (username) || префикс почты.
        val emailPrefix = acct.email.substringBefore('@').lowercase()
        val fbName = acct.username.ifBlank { emailPrefix }.ifBlank { appContext.getString(R.string.profile_role_user) }
        val fbHandle = (emailPrefix.ifBlank { acct.username })
            .lowercase()
            .replace(Regex("[^a-z0-9_]"), "")
            .ifBlank { "user" }
        _state.update { it.copy(loading = true, error = null, fallbackName = fbName, fallbackHandle = fbHandle) }
        runCatching {
            val client = client() ?: error(appContext.getString(R.string.profile_no_backend))
            val token = validToken(client, acct)
            // If local library is empty, restore from cloud (PC library & backup)
            val sync = CloudSync(database, settingsRepo)
            if (!sync.hasLocalData()) {
                val cloud = client.pullFullCloudSync(token, acct.uid)
                if (cloud != null && (cloud.favorites.isNotEmpty() || cloud.playlists.isNotEmpty())) {
                    app.votify.mobile.data.CloudSyncAuto.suppressFor(20000)
                    sync.importBlob(cloud)
                }
            }
            runCatching { app.votify.mobile.VotifyApp.instance.accountStats.syncNow() }
            client.getProfile(token, acct.uid)
        }.onSuccess { profile ->
            if (profile != null && profile.name.isNotBlank() && profile.name != acct.username) {
                settingsRepo.setAccount(
                    email = acct.email,
                    username = profile.name,
                    token = acct.token,
                    uid = acct.uid,
                    refreshToken = acct.refreshToken,
                )
            }
            _state.update { it.copy(loading = false, isGuest = false, profile = profile, error = null) }
        }.onFailure { e ->
            // Аккаунт есть, но профиль не загрузился: герой остаётся (как на ПК),
            // подсказка об ошибке — под именем.
            _state.update { it.copy(loading = false, isGuest = false, error = e.message ?: "error") }
        }
    }

    private suspend fun client(): FirebaseRest? =
        FirebaseRest.effectiveConfig(settingsRepo.settings.first().firebaseConfig)?.let { FirebaseRest(it) }

    private suspend fun validToken(client: FirebaseRest, acct: app.votify.mobile.data.Account): String =
        runCatching { client.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token

    // ------------------------------------------------------------------ edit form

    fun startEdit() {
        if (_state.value.isGuest) return
        val s = _state.value
        val curName = s.profile?.name?.ifBlank { null } ?: s.fallbackName
        val curHandle = s.profile?.handle?.ifBlank { null } ?: s.fallbackHandle
        val curAbout = s.profile?.about.orEmpty()
        val curBanner = s.profile?.banner.orEmpty()
        val curStatus = s.profile?.status.orEmpty()
        val curTg = s.profile?.tg.orEmpty()
        val curDs = s.profile?.ds.orEmpty()
        val curSite = s.profile?.site.orEmpty()
        val curColor = s.profile?.color.orEmpty()
        _state.update {
            it.copy(
                editing = true,
                editName = curName,
                editHandle = curHandle,
                editAbout = curAbout,
                editBanner = curBanner,
                editStatus = curStatus,
                editTg = curTg,
                editDs = curDs,
                editSite = curSite,
                editColor = curColor,
                stagedAvatar = null,
                stagedFav = null,
                favCleared = false,
                handleError = null,
            )
        }
    }

    fun cancelEdit() {
        _state.update { it.copy(editing = false, stagedAvatar = null, stagedFav = null, favCleared = false, handleError = null) }
    }

    /** Fast client-side Spotify profile importer for name & handle. */
    fun importSpotify(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            _events.tryEmit(ProfileEvent.Message("Введите ссылку на профиль или никнейм"))
            return
        }
        val clean = trimmed.removePrefix("https://").removePrefix("http://")
        val nm = clean.substringAfter("/user/").substringBefore('?').substringBefore('/').ifEmpty {
            if (clean == "open.spotify.com") "spotify_user" else clean.substringBefore('?').substringBefore('/')
        }
        val h = nm.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' }.take(20).ifEmpty { "spotify_user" }
        _state.update {
            it.copy(
                editName = nm.take(32),
                editHandle = h,
            )
        }
        _events.tryEmit(ProfileEvent.Message("Данные импортированы из Spotify"))
    }

    fun setName(v: String) = _state.update { it.copy(editName = v) }
    fun setHandle(v: String) = _state.update { it.copy(editHandle = v) }
    fun setAbout(v: String) = _state.update { it.copy(editAbout = v) }
    fun setBanner(v: String) = _state.update { it.copy(editBanner = v) }
    fun setStatus(v: String) = _state.update { it.copy(editStatus = v) }
    fun setTg(v: String) = _state.update { it.copy(editTg = v) }
    fun setDs(v: String) = _state.update { it.copy(editDs = v) }
    fun setSite(v: String) = _state.update { it.copy(editSite = v) }
    fun setColor(v: String) = _state.update { it.copy(editColor = v) }

    /** The currently playing track becomes the profile's favorite (staged until «Сохранить»). */
    fun setFavoriteFromCurrent() {
        val current = player.state.value.current ?: return
        _state.update {
            it.copy(
                stagedFav = FavTrackInfo(current.id, current.title, current.artist, current.cover, current.duration),
                favCleared = false,
            )
        }
    }

    fun clearFavorite() = _state.update { it.copy(stagedFav = null, favCleared = true) }

    /** Pick a banner from the gallery: compress to a JPEG data URL. */
    fun onBannerPicked(uri: Uri) {
        if (_state.value.isGuest) return
        viewModelScope.launch {
            val dataUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val bmp = BitmapFactory.decodeStream(input) ?: return@runCatching null
                        val maxW = 800
                        val maxH = 400
                        val scale = minOf(1f, maxW / bmp.width.toFloat(), maxH / bmp.height.toFloat())
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                bmp,
                                (bmp.width * scale).toInt().coerceAtLeast(1),
                                (bmp.height * scale).toInt().coerceAtLeast(1),
                                true,
                            )
                        } else bmp
                        val out = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
                        "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    }
                }.getOrNull()
            }
            if (dataUrl != null) {
                _state.update { it.copy(editBanner = dataUrl) }
                if (!_state.value.editing) {
                    val acct = settingsRepo.account.first() ?: return@launch
                    val p = _state.value.profile
                    runCatching {
                        val client = client() ?: error("no config")
                        val token = validToken(client, acct)
                        val curName = p?.name?.ifBlank { null } ?: acct.username.ifBlank { appContext.getString(R.string.profile_role_user) }
                        val curHandle = p?.handle?.ifBlank { null } ?: acct.username.substringBefore('@')
                        client.saveProfile(
                            idToken = token,
                            uid = acct.uid,
                            displayName = curName,
                            handle = curHandle,
                            photoUrl = p?.avatar,
                            bio = p?.about,
                            banner = dataUrl,
                            favTrack = p?.favTrack,
                        )
                    }.onSuccess {
                        _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_banner_saved)))
                        load()
                    }
                }
            }
        }
    }

    /** Pick an avatar from the gallery: compress to a JPEG data URL. */
    fun onAvatarPicked(uri: Uri) {
        if (_state.value.isGuest) return
        viewModelScope.launch {
            _state.update { it.copy(savingAvatar = true) }
            val dataUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val bmp = BitmapFactory.decodeStream(input) ?: return@runCatching null
                        val max = 512
                        val scale = minOf(1f, max / maxOf(bmp.width, bmp.height).toFloat())
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                bmp,
                                (bmp.width * scale).toInt().coerceAtLeast(1),
                                (bmp.height * scale).toInt().coerceAtLeast(1),
                                true,
                            )
                        } else bmp
                        val out = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                        "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    }
                }.getOrNull()
            }
            if (dataUrl == null) {
                _state.update { it.copy(savingAvatar = false) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_avatar_failed)))
                return@launch
            }
            _state.update { it.copy(stagedAvatar = dataUrl) }
            if (_state.value.editing) {
                _state.update { it.copy(savingAvatar = false) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_avatar_saved)))
                return@launch
            }
            val acct = settingsRepo.account.first()
            val p = _state.value.profile
            runCatching {
                if (acct == null) error("no account")
                val client = client() ?: error("no config")
                val token = validToken(client, acct)
                val curName = p?.name?.ifBlank { null } ?: acct.username.ifBlank { appContext.getString(R.string.profile_role_user) }
                val curHandle = p?.handle?.ifBlank { null } ?: acct.username.substringBefore('@')
                client.saveProfile(
                    idToken = token,
                    uid = acct.uid,
                    displayName = curName,
                    handle = curHandle,
                    photoUrl = dataUrl,
                    bio = p?.about,
                    banner = p?.banner,
                    favTrack = p?.favTrack,
                )
                dataUrl
            }.onSuccess { saved ->
                _state.update { s -> s.copy(savingAvatar = false, stagedAvatar = saved) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_avatar_saved)))
                load()
            }.onFailure {
                _state.update { it.copy(savingAvatar = false) }
                _events.tryEmit(ProfileEvent.Message(it.message ?: "error"))
            }
        }
    }

    fun save() {
        val s = _state.value
        if (s.isGuest) return
        val handle = s.editHandle.trim().lowercase().removePrefix("@")
        if (handle.isNotEmpty() && !handle.matches(Regex("[a-z0-9_]{3,20}"))) {
            _state.update { it.copy(handleError = appContext.getString(R.string.profile_handle_invalid)) }
            return
        }
        _state.update { it.copy(saving = true, handleError = null) }
        viewModelScope.launch {
            val acct = settingsRepo.account.first() ?: return@launch
            runCatching {
                val client = client() ?: error("no config")
                val token = validToken(client, acct)
                val fav = if (s.favCleared) null else (s.stagedFav ?: s.profile?.favTrack)
                val avatar = s.stagedAvatar ?: s.profile?.avatar
                val curStatsPublic = parseCustomPrefs(settingsRepo.settings.first().customPrefs).statsPublic
                val curStats = stats.value
                client.saveProfile(
                    idToken = token,
                    uid = acct.uid,
                    displayName = s.editName.ifBlank { acct.username },
                    handle = handle,
                    photoUrl = avatar,
                    bio = s.editAbout,
                    banner = s.editBanner.trim(),
                    favTrack = fav,
                    clearFavTrack = s.favCleared,
                    status = s.editStatus.trim(),
                    tg = s.editTg.trim(),
                    ds = s.editDs.trim(),
                    site = s.editSite.trim(),
                    color = s.editColor.trim(),
                    statsPublic = curStatsPublic,
                    publicStats = if (curStatsPublic) curStats else null,
                )
            }.onSuccess {
                settingsRepo.setAccount(
                    email = acct.email,
                    username = s.editName.ifBlank { acct.username },
                    token = acct.token,
                    uid = acct.uid,
                    refreshToken = acct.refreshToken,
                )
                _state.update { it.copy(saving = false, editing = false) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_saved)))
                load()
            }.onFailure { e ->
                _state.update { it.copy(saving = false) }
                _events.tryEmit(ProfileEvent.Message(e.message ?: "error"))
            }
        }
    }

    /** Переключить видимость статистики прослушиваний (только для себя / для всех). */
    fun setStatsPublic(public: Boolean) {
        viewModelScope.launch {
            val curPrefs = parseCustomPrefs(settingsRepo.settings.first().customPrefs)
            settingsRepo.setCustomPrefs(curPrefs.copy(statsPublic = public).toJson())
            _events.tryEmit(
                ProfileEvent.Message(
                    if (public) "Статистика открыта для всех" else "Статистика видна только вам",
                ),
            )
            val acct = settingsRepo.account.first() ?: return@launch
            if (!acct.isFirebase) return@launch
            val p = _state.value.profile
            runCatching {
                val client = client() ?: return@runCatching
                val token = validToken(client, acct)
                val curName = p?.name?.ifBlank { null } ?: acct.username.ifBlank { appContext.getString(R.string.profile_role_user) }
                val curHandle = p?.handle?.ifBlank { null } ?: acct.username.substringBefore('@')
                client.saveProfile(
                    idToken = token,
                    uid = acct.uid,
                    displayName = curName,
                    handle = curHandle,
                    statsPublic = public,
                    publicStats = if (public) stats.value else null,
                )
            }
        }
    }

    // ------------------------------------------------------------------ publish

    /** «Опубликовать»: push the local library to the account cloud (like the PC). */
    fun publish() {
        if (_state.value.publishing || _state.value.isGuest) return
        _state.update { it.copy(publishing = true, publishMsg = null) }
        viewModelScope.launch {
            val acct = settingsRepo.account.first() ?: return@launch
            runCatching {
                val client = client() ?: error("no config")
                val token = validToken(client, acct)
                val blob = CloudSync(database, settingsRepo).exportBlob()
                client.publishLibrary(token, acct.uid, blob)
            }.onSuccess {
                _state.update { it.copy(publishing = false, publishMsg = appContext.getString(R.string.profile_published)) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_publish_toast)))
                load()
            }.onFailure { e ->
                _state.update { it.copy(publishing = false, publishMsg = e.message) }
            }
        }
    }
}
