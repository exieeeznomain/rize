package app.votify.mobile.ui.account

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.votify.mobile.R
import app.votify.mobile.data.Account
import app.votify.mobile.data.FirebaseRest
import app.votify.mobile.data.ProfileInfo
import app.votify.mobile.data.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FriendsUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val friends: List<ProfileInfo> = emptyList(),
    // search
    val query: String = "",
    val searching: Boolean = false,
    val results: List<ProfileInfo> = emptyList(),
    // add/remove in flight
    val addingUid: String? = null,
    val removingUid: String? = null,
    /** Ошибка последнего действия (например, «Добавить») — показывается под списком. */
    val actionError: String? = null,
)

data class UserUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val profile: ProfileInfo? = null,
    val isFriend: Boolean = false,
    val adding: Boolean = false,
    val removing: Boolean = false,
    /** Ошибка добавления/удаления друга — показывается под кнопкой. */
    val actionError: String? = null,
)

/**
 * Друзья: поиск по юзернейму (collections profiles + users + точный handle),
 * список друзей (users/{me}/friends), добавление и удаление, чужой профиль.
 * Те же документы Firestore, что использует веб-версия.
 */
class FriendsViewModel(
    private val settingsRepo: SettingsRepository,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(FriendsUiState())
    val state: StateFlow<FriendsUiState> = _state

    private val _userState = MutableStateFlow(UserUiState())
    val userState: StateFlow<UserUiState> = _userState

    init {
        loadFriends()
    }

    // ------------------------------------------------------------------ friends list

    fun loadFriends() {
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                client.getFriends(token, acct.uid)
            }.onSuccess { friends ->
                _state.update { it.copy(loading = false, friends = friends) }
            }.onFailure { e ->
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    private var searchJob: Job? = null

    /** Search-as-you-type (debounced 500 ms inside the flow). */
    fun onQueryChange(q: String) {
        _state.update { it.copy(query = q) }
        searchJob?.cancel()
        if (q.isBlank()) {
            _state.update { it.copy(results = emptyList(), searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(500)
            val acct = settingsRepo.account.first() ?: return@launch
            _state.update { it.copy(searching = true) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                client.searchUsers(token, q, acct.uid)
            }.onSuccess { results ->
                _state.update { it.copy(searching = false, results = results) }
            }.onFailure {
                _state.update { it.copy(searching = false, results = emptyList()) }
            }
        }
    }

    fun addFriend(target: ProfileInfo) {
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null || !acct.isFirebase) {
                _state.update { it.copy(actionError = appContext.getString(R.string.sync_need_login)) }
                return@launch
            }
            _state.update { it.copy(addingUid = target.uid, actionError = null) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                val myUid = if (acct.uid.isNotBlank()) acct.uid else uidFromToken(token)
                if (myUid.isBlank()) error("no uid")
                client.addFriend(token, myUid, target.uid, target.name)
            }.onSuccess {
                _state.update { it.copy(addingUid = null, actionError = null) }
                loadFriends()
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        addingUid = null,
                        actionError = e.message?.takeIf { msg -> msg != "no uid" && msg != "no firebase config" }
                            ?: appContext.getString(R.string.friends_add_failed),
                    )
                }
            }
        }
    }

    fun removeFriend(target: ProfileInfo) {
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null || !acct.isFirebase) {
                _state.update { it.copy(actionError = appContext.getString(R.string.sync_need_login)) }
                return@launch
            }
            _state.update { it.copy(removingUid = target.uid, actionError = null) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                val myUid = if (acct.uid.isNotBlank()) acct.uid else uidFromToken(token)
                if (myUid.isBlank()) error("no uid")
                client.removeFriend(token, myUid, target.uid)
            }.onSuccess {
                _state.update { it.copy(removingUid = null, actionError = null) }
                loadFriends()
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        removingUid = null,
                        actionError = e.message?.takeIf { msg -> msg != "no uid" && msg != "no firebase config" }
                            ?: appContext.getString(R.string.friends_add_failed),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ user profile

    fun loadUser(uid: String) {
        _userState.update { UserUiState() }
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null) {
                _userState.update { it.copy(loading = false) }
                return@launch
            }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                val myUid = if (acct.uid.isNotBlank()) acct.uid else uidFromToken(token)
                val profile = client.getProfile(token, uid)
                val isFriend = myUid.isNotBlank() &&
                    client.getFriends(token, myUid).any { it.uid == uid }
                profile to isFriend
            }.onSuccess { (profile, isFriend) ->
                _userState.update {
                    it.copy(
                        loading = false,
                        profile = profile,
                        isFriend = isFriend,
                        error = if (profile == null) appContext.getString(R.string.friends_profile_not_found) else null,
                    )
                }
            }.onFailure { e ->
                _userState.update { it.copy(loading = false, error = e.message ?: appContext.getString(R.string.friends_load_error)) }
            }
        }
    }

    fun addCurrentFriend() {
        val p = _userState.value.profile ?: return
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null || !acct.isFirebase) {
                _userState.update { it.copy(actionError = appContext.getString(R.string.sync_need_login)) }
                return@launch
            }
            _userState.update { it.copy(adding = true, actionError = null) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                val myUid = if (acct.uid.isNotBlank()) acct.uid else uidFromToken(token)
                if (myUid.isBlank()) error("no uid")
                client.addFriend(token, myUid, p.uid, p.name)
            }.onSuccess {
                _userState.update { it.copy(adding = false, isFriend = true, actionError = null) }
                loadFriends()
            }.onFailure { e ->
                _userState.update {
                    it.copy(
                        adding = false,
                        actionError = e.message?.takeIf { msg -> msg != "no uid" && msg != "no firebase config" }
                            ?: appContext.getString(R.string.friends_add_failed),
                    )
                }
            }
        }
    }

    fun removeCurrentFriend() {
        val p = _userState.value.profile ?: return
        viewModelScope.launch {
            val acct = settingsRepo.account.first()
            if (acct == null || !acct.isFirebase) {
                _userState.update { it.copy(actionError = appContext.getString(R.string.sync_need_login)) }
                return@launch
            }
            _userState.update { it.copy(removing = true, actionError = null) }
            runCatching {
                val client = client() ?: error("no firebase config")
                val token = validToken(client, acct)
                val myUid = if (acct.uid.isNotBlank()) acct.uid else uidFromToken(token)
                if (myUid.isBlank()) error("no uid")
                client.removeFriend(token, myUid, p.uid)
            }.onSuccess {
                _userState.update { it.copy(removing = false, isFriend = false, actionError = null) }
                loadFriends()
            }.onFailure { e ->
                _userState.update {
                    it.copy(
                        removing = false,
                        actionError = e.message?.takeIf { msg -> msg != "no uid" && msg != "no firebase config" }
                            ?: appContext.getString(R.string.friends_add_failed),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * uid из Firebase idToken (claim `sub`/`user_id`) — на случай, если в аккаунте
     * не сохранился uid (правила Firestore требуют `fromUid == auth.uid`).
     */
    private fun uidFromToken(token: String): String = runCatching {
        val part = token.split(".").getOrNull(1) ?: return ""
        val json = String(
            android.util.Base64.decode(
                part,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP,
            ),
            Charsets.UTF_8,
        )
        val obj = org.json.JSONObject(json)
        obj.optString("sub").ifBlank { obj.optString("user_id") }
    }.getOrDefault("")

    private suspend fun client(): FirebaseRest? =
        FirebaseRest.effectiveConfig(settingsRepo.settings.first().firebaseConfig)?.let { FirebaseRest(it) }

    private suspend fun validToken(client: FirebaseRest, acct: Account): String =
        runCatching { client.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token
}
