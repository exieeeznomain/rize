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
import app.votify.mobile.data.FirebaseRestException
import app.votify.mobile.data.ListeningStats
import app.votify.mobile.data.ListeningStatsCalculator
import app.votify.mobile.data.ProfileInfo
import app.votify.mobile.data.SettingsRepository
import app.votify.mobile.data.TopTrackStat
import app.votify.mobile.data.UsernameAvailability
import app.votify.mobile.data.VotifyApi
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.data.toJson
import app.votify.mobile.data.local.VotifyDatabase
import app.votify.mobile.player.PlayerController
import app.votify.mobile.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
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
    val checkingHandle: Boolean = false,
    val handleAvailable: Boolean? = null,
    val handleIsOwn: Boolean = false,
    val handleError: String? = null,
    val deletingAccount: Boolean = false,
    val deleteError: String? = null,
    val deleteReauthProviders: Set<String> = emptySet(),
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
    private var handleCheckJob: Job? = null

    /** Текущий аккаунт (Firebase, сервер или внешний), либо null для гостя. */
    val account: StateFlow<app.votify.mobile.data.Account?> = settingsRepo.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** OAuth Web Client ID для повторного входа через Google при удалении аккаунта. */
    val googleClientId: StateFlow<String> = settingsRepo.settings
        .map { parseCustomPrefs(it.customPrefs).googleClientId.ifBlank { app.votify.mobile.data.DEFAULT_GOOGLE_CLIENT_ID } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), app.votify.mobile.data.DEFAULT_GOOGLE_CLIENT_ID)

    /** Локальные плейлисты текущего пользователя для карточки «Плейлисты» (как на ПК — свои плейлисты). */
    val playlists: StateFlow<List<app.votify.mobile.data.local.PlaylistSummary>> =
        app.votify.mobile.VotifyApp.instance.library.playlists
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
        viewModelScope.launch {
            settingsRepo.account
                .distinctUntilChangedBy { Triple(it?.uid.orEmpty(), it?.email.orEmpty(), it?.username.orEmpty()) }
                .collectLatest { load() }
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
        val (fbName, fbHandle) = resolveProfileFallbacks(
            username = acct.username,
            email = acct.email,
            defaultUserLabel = appContext.getString(R.string.profile_role_user),
        )

        val cached = loadExternalProfile(acct.uid)
        val initialProfile = cached ?: _state.value.profile?.takeIf { it.uid == acct.uid }
        _state.update {
            it.copy(
                loading = true,
                error = null,
                isGuest = false,
                profile = initialProfile,
                fallbackName = initialProfile?.name?.ifBlank { null } ?: fbName,
                fallbackHandle = initialProfile?.handle?.ifBlank { null } ?: fbHandle,
            )
        }
        if (acct.uid.startsWith("ext_") && acct.token.isBlank()) {
            val savedExt = cached
            val extAvatar = savedExt?.avatar?.takeIf { it.isNotBlank() }
                ?: app.votify.mobile.data.ServiceAccountImporter.getSavedExternalAvatar(appContext).orEmpty()
            val prof = ProfileInfo(
                uid = acct.uid,
                name = savedExt?.name?.ifBlank { null } ?: fbName,
                handle = savedExt?.handle?.ifBlank { null } ?: fbHandle,
                avatar = extAvatar,
                about = savedExt?.about.orEmpty(),
                banner = savedExt?.banner.orEmpty(),
                favTrack = savedExt?.favTrack,
                status = savedExt?.status.orEmpty(),
                tg = savedExt?.tg.orEmpty(),
                ds = savedExt?.ds.orEmpty(),
                site = savedExt?.site.orEmpty(),
                color = savedExt?.color.orEmpty(),
            )
            _state.update {
                it.copy(
                    loading = false,
                    isGuest = false,
                    fallbackName = prof.name,
                    fallbackHandle = prof.handle,
                    profile = prof,
                    error = null,
                )
            }
            return
        }

        var refreshedToken = acct.token
        runCatching {
            val client = client() ?: error(appContext.getString(R.string.profile_no_backend))
            refreshedToken = validToken(client, acct)
            val fetched = client.getProfile(refreshedToken, acct.uid)
            fetched
        }.onSuccess { fetched ->
            val resolved = fetched ?: initialProfile
            if (fetched != null) {
                saveExternalProfile(fetched)
            }
            val meaningfulName = resolved?.name?.takeIf { it.isNotBlank() && it != "Пользователь" }
            if ((meaningfulName != null && meaningfulName != acct.username) ||
                (refreshedToken.isNotBlank() && refreshedToken != acct.token)
            ) {
                settingsRepo.setAccount(
                    email = acct.email,
                    username = meaningfulName ?: acct.username,
                    token = refreshedToken,
                    uid = acct.uid,
                    refreshToken = acct.refreshToken,
                )
            }
            _state.update {
                it.copy(
                    loading = false,
                    isGuest = false,
                    profile = resolved,
                    fallbackName = resolved?.name?.ifBlank { null } ?: fbName,
                    fallbackHandle = resolved?.handle?.ifBlank { null } ?: fbHandle,
                    error = null,
                )
            }
            // Background library & stats sync without blocking profile display
            viewModelScope.launch {
                val client = client() ?: return@launch
                runCatching {
                    val sync = CloudSync(database, settingsRepo)
                    if (!sync.hasLocalData()) {
                        val cloud = client.pullFullCloudSync(refreshedToken, acct.uid)
                        if (cloud != null && (cloud.favorites.isNotEmpty() || cloud.playlists.isNotEmpty())) {
                            app.votify.mobile.data.CloudSyncAuto.suppressFor(20000)
                            sync.importBlob(cloud)
                        }
                    }
                }
                runCatching { app.votify.mobile.VotifyApp.instance.accountStats.syncNow() }
            }
        }.onFailure { e ->
            // Аккаунт есть, но сеть/токен подвели: сохраняем кэшированный профиль (имя, @handle, аватар)
            _state.update {
                it.copy(
                    loading = false,
                    isGuest = false,
                    profile = initialProfile,
                    error = e.message ?: "error",
                )
            }
        }
    }

    private suspend fun client(): FirebaseRest? =
        FirebaseRest.effectiveConfig(settingsRepo.settings.first().firebaseConfig)?.let { FirebaseRest(it) }

    private suspend fun validToken(client: FirebaseRest, acct: app.votify.mobile.data.Account): String =
        runCatching { client.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token

    private fun extProfilePrefs() =
        appContext.getSharedPreferences("votify_external_profile", Context.MODE_PRIVATE)

    private fun loadExternalProfile(uid: String): ProfileInfo? {
        val raw = extProfilePrefs().getString("profile_$uid", null) ?: return null
        return runCatching {
            val obj = org.json.JSONObject(raw)
            val favObj = obj.optJSONObject("favTrack")
            val fav = favObj?.let {
                val t = it.optString("title")
                if (t.isBlank()) null else FavTrackInfo(
                    id = it.optString("id"),
                    title = t,
                    artist = it.optString("artist"),
                    cover = it.optString("cover"),
                    duration = it.optInt("duration"),
                )
            }
            ProfileInfo(
                uid = uid,
                name = obj.optString("name"),
                handle = obj.optString("handle"),
                avatar = obj.optString("avatar"),
                about = obj.optString("about"),
                banner = obj.optString("banner"),
                favTrack = fav,
                status = obj.optString("status"),
                tg = obj.optString("tg"),
                ds = obj.optString("ds"),
                site = obj.optString("site"),
                color = obj.optString("color"),
            )
        }.getOrNull()
    }

    private fun saveExternalProfile(profile: ProfileInfo) {
        val obj = org.json.JSONObject().apply {
            put("name", profile.name)
            put("handle", profile.handle)
            put("avatar", profile.avatar)
            put("about", profile.about)
            put("banner", profile.banner)
            put("status", profile.status)
            put("tg", profile.tg)
            put("ds", profile.ds)
            put("site", profile.site)
            put("color", profile.color)
            profile.favTrack?.let { f ->
                put("favTrack", org.json.JSONObject().apply {
                    put("id", f.id)
                    put("title", f.title)
                    put("artist", f.artist)
                    put("cover", f.cover)
                    put("duration", f.duration)
                })
            }
        }
        extProfilePrefs().edit()
            .putString("profile_${profile.uid}", obj.toString())
            .putString("display_name", profile.name)
            .putString("avatar_url", profile.avatar)
            .apply()
    }

    // ------------------------------------------------------------------ edit form

    fun startEdit() {
        if (_state.value.isGuest) return
        handleCheckJob?.cancel()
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
                checkingHandle = false,
                handleAvailable = null,
                handleIsOwn = false,
                handleError = null,
            )
        }
    }

    fun cancelEdit() {
        handleCheckJob?.cancel()
        _state.update {
            it.copy(
                editing = false,
                stagedAvatar = null,
                stagedFav = null,
                favCleared = false,
                checkingHandle = false,
                handleAvailable = null,
                handleIsOwn = false,
                handleError = null,
            )
        }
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
            )
        }
        setHandle(h)
        _events.tryEmit(ProfileEvent.Message("Данные импортированы из Spotify"))
    }

    fun setName(v: String) = _state.update { it.copy(editName = v) }

    fun setHandle(v: String) {
        handleCheckJob?.cancel()
        val clean = FirebaseRest.normalizeHandle(v)
        if (clean.isEmpty()) {
            _state.update {
                it.copy(
                    editHandle = v,
                    checkingHandle = false,
                    handleAvailable = null,
                    handleIsOwn = false,
                    handleError = null,
                )
            }
            return
        }
        if (!FirebaseRest.isValidHandle(clean)) {
            _state.update {
                it.copy(
                    editHandle = v,
                    checkingHandle = false,
                    handleAvailable = false,
                    handleIsOwn = false,
                    handleError = appContext.getString(R.string.profile_handle_invalid),
                )
            }
            return
        }
        _state.update {
            it.copy(
                editHandle = v,
                checkingHandle = true,
                handleAvailable = null,
                handleIsOwn = false,
                handleError = null,
            )
        }
        handleCheckJob = viewModelScope.launch {
            kotlinx.coroutines.delay(350)
            val acct = settingsRepo.account.first()
            val c = client()
            if (c == null) {
                _state.update { it.copy(checkingHandle = false) }
                return@launch
            }
            val token = if (acct != null && acct.isFirebase) validToken(c, acct) else null
            val excludeUid = if (acct != null && acct.isFirebase) acct.uid else null
            val status = c.checkUsernameAvailability(clean, idToken = token, excludeUid = excludeUid)
            if (FirebaseRest.normalizeHandle(_state.value.editHandle) != clean) return@launch
            when (status) {
                UsernameAvailability.AVAILABLE -> _state.update {
                    it.copy(checkingHandle = false, handleAvailable = true, handleIsOwn = false, handleError = null)
                }
                UsernameAvailability.OWN -> _state.update {
                    it.copy(checkingHandle = false, handleAvailable = true, handleIsOwn = true, handleError = null)
                }
                UsernameAvailability.TAKEN -> _state.update {
                    it.copy(checkingHandle = false, handleAvailable = false, handleIsOwn = false, handleError = "Юзернейм @$clean уже занят")
                }
                UsernameAvailability.INVALID -> _state.update {
                    it.copy(checkingHandle = false, handleAvailable = false, handleIsOwn = false, handleError = appContext.getString(R.string.profile_handle_invalid))
                }
                UsernameAvailability.UNKNOWN -> _state.update {
                    it.copy(checkingHandle = false, handleAvailable = null, handleIsOwn = false, handleError = null)
                }
            }
        }
    }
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
                    if (acct.uid.startsWith("ext_") && acct.token.isBlank()) {
                        val updated = (p ?: ProfileInfo(acct.uid, _state.value.fallbackName, _state.value.fallbackHandle)).copy(banner = dataUrl)
                        saveExternalProfile(updated)
                        _state.update { it.copy(profile = updated) }
                        _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_banner_saved)))
                        return@launch
                    }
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
            if (acct == null) {
                _state.update { it.copy(savingAvatar = false) }
                return@launch
            }
            if (acct.uid.startsWith("ext_") && acct.token.isBlank()) {
                val updated = (p ?: ProfileInfo(acct.uid, _state.value.fallbackName, _state.value.fallbackHandle)).copy(avatar = dataUrl)
                saveExternalProfile(updated)
                _state.update { s -> s.copy(savingAvatar = false, stagedAvatar = dataUrl, profile = updated) }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_avatar_saved)))
                return@launch
            }
            runCatching {
                val client = client() ?: error("no config")
                val token = validToken(client, acct)
                val curName = p?.name?.ifBlank { null } ?: _state.value.fallbackName
                val curHandle = p?.handle?.ifBlank { null } ?: _state.value.fallbackHandle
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
                val curProfile = (_state.value.profile ?: ProfileInfo(acct.uid, _state.value.fallbackName, _state.value.fallbackHandle))
                    .copy(avatar = saved)
                saveExternalProfile(curProfile)
                _state.update { s -> s.copy(savingAvatar = false, stagedAvatar = saved, profile = curProfile) }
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
        handleCheckJob?.cancel()
        val handle = FirebaseRest.normalizeHandle(s.editHandle)
        if (handle.isNotEmpty() && !FirebaseRest.isValidHandle(handle)) {
            _state.update {
                it.copy(
                    checkingHandle = false,
                    handleAvailable = false,
                    handleIsOwn = false,
                    handleError = appContext.getString(R.string.profile_handle_invalid),
                )
            }
            return
        }
        _state.update { it.copy(saving = true, checkingHandle = false, handleError = null) }
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null) {
                _state.update { it.copy(saving = false) }
                return@launch
            }
            val c = client()
            if (handle.isNotEmpty() && c != null) {
                val checkToken = if (acct.isFirebase) validToken(c, acct) else null
                val excludeUid = if (acct.isFirebase) acct.uid else null
                val availability = c.checkUsernameAvailability(handle, idToken = checkToken, excludeUid = excludeUid)
                if (availability == UsernameAvailability.TAKEN) {
                    _state.update {
                        it.copy(
                            saving = false,
                            handleAvailable = false,
                            handleIsOwn = false,
                            handleError = "Юзернейм @$handle уже занят",
                        )
                    }
                    return@launch
                }
            }

            val effName = s.editName.trim().ifBlank { acct.username }
            val fav = if (s.favCleared) null else (s.stagedFav ?: s.profile?.favTrack)
            val avatar = s.stagedAvatar ?: s.profile?.avatar.orEmpty()

            if (acct.uid.startsWith("ext_") && acct.token.isBlank()) {
                val effHandle = handle.ifBlank { s.fallbackHandle }
                val domain = acct.email.substringAfter('@', "spotify.rize").ifBlank { "spotify.rize" }
                val updatedProfile = ProfileInfo(
                    uid = acct.uid,
                    name = effName,
                    handle = effHandle,
                    avatar = avatar,
                    about = s.editAbout.trim(),
                    banner = s.editBanner.trim(),
                    favTrack = fav,
                    status = s.editStatus.trim(),
                    tg = s.editTg.trim(),
                    ds = s.editDs.trim(),
                    site = s.editSite.trim(),
                    color = s.editColor.trim(),
                )
                saveExternalProfile(updatedProfile)
                settingsRepo.setAccount(
                    email = "$effHandle@$domain",
                    username = effName,
                    token = "",
                    uid = acct.uid,
                    refreshToken = "",
                )
                _state.update {
                    it.copy(
                        saving = false,
                        editing = false,
                        fallbackName = effName,
                        fallbackHandle = effHandle,
                        profile = updatedProfile,
                        stagedAvatar = null,
                        stagedFav = null,
                        favCleared = false,
                        checkingHandle = false,
                        handleAvailable = null,
                        handleIsOwn = false,
                        handleError = null,
                    )
                }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_saved)))
                return@launch
            }

            var freshToken = acct.token
            runCatching {
                val client = c ?: error("no config")
                freshToken = validToken(client, acct)
                val curStatsPublic = parseCustomPrefs(settingsRepo.settings.first().customPrefs).statsPublic
                val curStats = stats.value
                client.updateAuthProfile(freshToken, effName)
                client.saveProfile(
                    idToken = freshToken,
                    uid = acct.uid,
                    displayName = effName,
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
                val prev = _state.value.profile
                val savedProfile = ProfileInfo(
                    uid = acct.uid,
                    name = effName,
                    handle = handle.ifBlank { prev?.handle ?: s.fallbackHandle },
                    avatar = avatar,
                    about = s.editAbout.trim(),
                    banner = s.editBanner.trim(),
                    frame = prev?.frame ?: "none",
                    favTrack = fav,
                    playlists = prev?.playlists.orEmpty(),
                    status = s.editStatus.trim(),
                    tg = s.editTg.trim(),
                    ds = s.editDs.trim(),
                    site = s.editSite.trim(),
                    color = s.editColor.trim(),
                    statsPublic = prev?.statsPublic ?: false,
                    publicStats = prev?.publicStats,
                )
                saveExternalProfile(savedProfile)
                settingsRepo.setAccount(
                    email = acct.email,
                    username = effName,
                    token = freshToken,
                    uid = acct.uid,
                    refreshToken = acct.refreshToken,
                )
                _state.update {
                    it.copy(
                        saving = false,
                        editing = false,
                        profile = savedProfile,
                        fallbackName = savedProfile.name,
                        fallbackHandle = savedProfile.handle,
                        stagedAvatar = null,
                        stagedFav = null,
                        favCleared = false,
                        checkingHandle = false,
                        handleAvailable = null,
                        handleIsOwn = false,
                        handleError = null,
                    )
                }
                _events.tryEmit(ProfileEvent.Message(appContext.getString(R.string.profile_saved)))
                load()
            }.onFailure { e ->
                if (e is FirebaseRestException && e.code == "ALREADY_EXISTS") {
                    _state.update {
                        it.copy(
                            saving = false,
                            handleAvailable = false,
                            handleIsOwn = false,
                            handleError = e.message ?: "Этот юзернейм уже занят",
                        )
                    }
                } else {
                    _state.update { it.copy(saving = false) }
                    _events.tryEmit(ProfileEvent.Message(e.message ?: "error"))
                }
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
                val curName = p?.name?.ifBlank { null }.orEmpty()
                val curHandle = p?.handle?.ifBlank { null }.orEmpty()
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

    // ------------------------------------------------------------------ account settings actions

    fun clearDeleteState() {
        _state.update { it.copy(deletingAccount = false, deleteError = null, deleteReauthProviders = emptySet()) }
    }

    fun sendPasswordReset() {
        viewModelScope.launch {
            val acct = settingsRepo.account.first() ?: return@launch
            if (!acct.isFirebase || !acct.email.contains('@')) return@launch
            val c = client() ?: return@launch
            runCatching { c.sendPasswordReset(acct.email) }
                .onSuccess {
                    _events.tryEmit(ProfileEvent.Message("Письмо для смены пароля отправлено на ${acct.email}"))
                }
                .onFailure { e ->
                    _events.tryEmit(ProfileEvent.Message(e.message ?: "Не удалось отправить письмо"))
                }
        }
    }

    private suspend fun wipeLocalSessionAndCookies(uid: String?, deleteStats: Boolean = false) {
        app.votify.mobile.data.CloudSyncAuto.suppressFor(8_000)
        runCatching {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
        }
        app.votify.mobile.data.ServiceAccountImporter.clearCapturedSpotifyToken()
        extProfilePrefs().edit().apply {
            if (!uid.isNullOrBlank()) remove("profile_$uid")
            remove("avatar_url")
            remove("display_name")
            remove("service")
        }.apply()
        if (deleteStats) {
            app.votify.mobile.VotifyApp.instance.accountStats.clearStatsForAccount(uid)
        }
        appContext.getSharedPreferences("rize_account_sync", Context.MODE_PRIVATE)
            .edit().remove("last_synced_uid").apply()
        settingsRepo.clearAccount()
        val app = app.votify.mobile.VotifyApp.instance
        app.api.authToken = null
        app.library.setCurrentUserId("")
        app.library.clearUserSessionData()
    }

    fun logoutAccount(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            wipeLocalSessionAndCookies(acct?.uid, deleteStats = false)
            _events.tryEmit(ProfileEvent.Message("Вы вышли из аккаунта"))
            onDone()
        }
    }

    fun deleteAccount(
        passwordForReauth: String? = null,
        googleIdTokenForReauth: String? = null,
        onDone: () -> Unit = {},
    ) {
        if (_state.value.deletingAccount) return
        _state.update { it.copy(deletingAccount = true, deleteError = null) }
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null) {
                _state.update { it.copy(deletingAccount = false) }
                onDone()
                return@launch
            }

            if (acct.uid.startsWith("ext_") && acct.token.isBlank()) {
                wipeLocalSessionAndCookies(acct.uid, deleteStats = true)
                _state.update { it.copy(deletingAccount = false, deleteError = null, deleteReauthProviders = emptySet()) }
                _events.tryEmit(ProfileEvent.Message("Аккаунт удалён"))
                onDone()
                return@launch
            }

            val c = client()
            if (c == null || !acct.isFirebase) {
                wipeLocalSessionAndCookies(acct.uid, deleteStats = true)
                _state.update { it.copy(deletingAccount = false, deleteError = null, deleteReauthProviders = emptySet()) }
                _events.tryEmit(ProfileEvent.Message("Локальные данные аккаунта удалены"))
                onDone()
                return@launch
            }

            val curHandle = _state.value.profile?.handle?.ifBlank { null } ?: _state.value.fallbackHandle
            runCatching {
                val freshToken = when {
                    !passwordForReauth.isNullOrBlank() -> c.login(acct.email, passwordForReauth).idToken
                    !googleIdTokenForReauth.isNullOrBlank() -> c.signInWithGoogle(googleIdTokenForReauth).idToken
                    else -> validToken(c, acct)
                }
                c.deleteAccount(freshToken, acct.uid, curHandle)
            }.onSuccess {
                wipeLocalSessionAndCookies(acct.uid, deleteStats = true)
                _state.update { it.copy(deletingAccount = false, deleteError = null, deleteReauthProviders = emptySet()) }
                _events.tryEmit(ProfileEvent.Message("Аккаунт навсегда удалён"))
                onDone()
            }.onFailure { e ->
                if (e is FirebaseRestException && e.code == "CREDENTIAL_TOO_OLD_LOGIN_AGAIN") {
                    val tok = validToken(c, acct)
                    val providers = c.lookupAuthInfo(tok)?.providers.orEmpty()
                    val fallbackProviders = providers.ifEmpty { setOf("password") }
                    _state.update {
                        it.copy(
                            deletingAccount = false,
                            deleteReauthProviders = fallbackProviders,
                            deleteError = null,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            deletingAccount = false,
                            deleteError = e.message ?: "Не удалось удалить аккаунт",
                        )
                    }
                }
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

/**
 * Computes resilient display name and `@handle` fallbacks when cloud profile fields are still loading
 * or unavailable: always prefers the account's saved username over the email prefix.
 */
internal fun resolveProfileFallbacks(
    username: String,
    email: String,
    defaultUserLabel: String = "Пользователь",
): Pair<String, String> {
    val emailPrefix = email.substringBefore('@').lowercase()
    val cleanUser = username.trim()
    val fbName = cleanUser.ifBlank { emailPrefix }.ifBlank { defaultUserLabel }
    val normalizedUserHandle = cleanUser
        .lowercase()
        .removePrefix("@")
        .replace(Regex("[^a-z0-9_]"), "")
    val fbHandle = normalizedUserHandle.ifBlank {
        emailPrefix.replace(Regex("[^a-z0-9_]"), "")
    }.ifBlank { "user" }
    return fbName to fbHandle
}
