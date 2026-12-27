package app.votify.mobile.data

import app.votify.mobile.VotifyApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Automatic cloud backup while signed in: every library or settings change (favorite added,
 * playlist created/edited, theme/customization changed) is pushed to the user's private
 * Firestore document a few seconds after the last change — no buttons, no user action.
 *
 * Safety rules:
 *  - nothing is pushed before the account appears (and never for server accounts);
 *  - the first emission after sign-in is only a baseline — a second device with existing
 *    local data never overwrites the cloud silently; pushes start from the user's NEXT change;
 *  - [suppressFor] mutes the watcher while a cloud restore is being written into the local
 *    database (otherwise importing would immediately push back).
 */
object CloudSyncAuto {

    @Volatile
    private var started = false

    @Volatile
    private var suppressUntil = 0L

    @Volatile
    private var lastSeenUpdateTime: String? = null

    private data class CachedToken(val uid: String, val value: String, val fetchedAt: Long)

    /** Firebase ID tokens expire hourly and belong to one account. */
    @Volatile
    private var cachedToken: CachedToken? = null

    /** Mute auto-push for [ms] milliseconds (used during cloud restores). */
    fun suppressFor(ms: Long) {
        suppressUntil = System.currentTimeMillis() + ms
    }

    /** An explicit service import needs one upload after its local writes finish. */
    fun uploadAfterImport(app: VotifyApp, account: Account) {
        if (!account.isFirebase) return
        app.appScope.launch { pushQuietly(app, account) }
    }

    fun start(app: VotifyApp) {
        if (started) return
        started = true
        val db = app.database
        val repo = app.settings
        val syncPrefs = app.getSharedPreferences("rize_account_sync", android.content.Context.MODE_PRIVATE)

        // 1. Auto-push: observe local changes (favorites, playlists, history, settings) and push to cloud
        app.appScope.launch {
            var armed = false
            combine(
                repo.account,                        // sign-in / sign-out
                db.favorites().observeIds(),         // any favorite add/remove
                db.playlists().observeSummaries(),   // any playlist change
                db.history().observeDistinctCount(), // any history change
                repo.settings,                       // theme / customization changes
            ) { acct, _, _, _, _ -> acct }
                .collectLatest { acct ->
                    if (acct == null || !acct.isFirebase) {
                        armed = false
                        return@collectLatest
                    }
                    // Baseline right after sign-in / app start
                    if (!armed) {
                        armed = true
                        return@collectLatest
                    }
                    // Debounce: let a burst of changes settle quickly
                    delay(1200)
                    if (System.currentTimeMillis() < suppressUntil) return@collectLatest
                    pushQuietly(app, acct)
                }
        }

        // 2. Account switch / sign-out isolation + real-time auto-pull
        app.appScope.launch {
            repo.account.collectLatest { acct ->
                val sync = CloudSync(db, repo)
                val lastUid = syncPrefs.getString("last_synced_uid", "").orEmpty()
                val newOwnerId = acct?.let { it.uid.ifBlank { it.email } } ?: ""
                app.library.setCurrentUserId(newOwnerId)

                if (acct == null || !acct.isFirebase) {
                    // Signed out of a previously synced account: wipe that account's local library.
                    // Guests (lastUid blank, acct null) must NEVER be wiped — their library is local-only.
                    if (lastUid.isNotBlank()) {
                        suppressFor(2500)
                        sync.clearLocalLibrary()
                        app.library.clearFollowedArtists()
                        syncPrefs.edit().remove("last_synced_uid").apply()
                        lastSeenUpdateTime = null
                    }
                    return@collectLatest
                }

                // Switched to a different account: clear old account's local library & cache first
                if (lastUid.isNotBlank() && lastUid != acct.uid) {
                    suppressFor(2500)
                    sync.clearLocalLibrary()
                    app.library.clearFollowedArtists()
                    lastSeenUpdateTime = null
                }
                val isGuestUpgrade = lastUid.isBlank() && sync.hasLocalData()
                syncPrefs.edit().putString("last_synced_uid", acct.uid).apply()

                lastSeenUpdateTime = null

                // Initial reconcile on sign-in / startup
                try {
                    val cfg = FirebaseRest.effectiveConfig(repo.settings.first().firebaseConfig)
                    if (cfg != null) {
                        val client = FirebaseRest(cfg)
                        val token = token(client, acct)
                        lastSeenUpdateTime = client.fetchCloudLibraryUpdateTime(token, acct.uid)
                        val cloud = client.pullFullCloudSync(token, acct.uid)
                        if (cloud != null) {
                            suppressFor(2500)
                            val hasLocalPrefs = repo.settings.first().customPrefs.isNotBlank()
                            sync.importBlob(
                                cloud,
                                preserveLocalFavorites = isGuestUpgrade,
                                applySettings = !hasLocalPrefs,
                            )
                        }
                        // If guest had favorites/playlists before signing in or cloud was empty, push merged state
                        if (isGuestUpgrade || (cloud == null && sync.hasLocalData())) {
                            client.publishLibrary(token, acct.uid, sync.exportBlob())
                            lastSeenUpdateTime = client.fetchCloudLibraryUpdateTime(token, acct.uid)
                        }
                    }
                } catch (ignored: Exception) {}

                // Polling loop: checks if Firestore updateTime changed (from PC actions)
                while (true) {
                    delay(3500)
                    if (System.currentTimeMillis() < suppressUntil) continue
                    try {
                        val cfg = FirebaseRest.effectiveConfig(repo.settings.first().firebaseConfig) ?: continue
                        val client = FirebaseRest(cfg)
                        val token = token(client, acct)
                        val currentUpdateTime = client.fetchCloudLibraryUpdateTime(token, acct.uid)
                        if (currentUpdateTime != null && currentUpdateTime != lastSeenUpdateTime) {
                            if (lastSeenUpdateTime != null) {
                                // Cloud updated from PC! Pull and update local Room DB immediately
                                val cloud = client.pullFullCloudSync(token, acct.uid)
                                if (cloud != null) {
                                    suppressFor(6000)
                                    sync.importBlob(cloud, applySettings = false)
                                }
                            }
                            lastSeenUpdateTime = currentUpdateTime
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (ignored: Exception) {
                        // Offline or transient network issue
                    }
                }
            }
        }
    }

    private suspend fun pushQuietly(app: VotifyApp, acct: Account) {
        try {
            if (app.settings.account.first()?.uid != acct.uid) return
            val cfg = FirebaseRest.effectiveConfig(app.settings.settings.first().firebaseConfig) ?: return
            val client = FirebaseRest(cfg)
            val blobObj = CloudSync(app.database, app.settings).exportBlob(acct.uid)
            if (blobObj.favorites.isEmpty() && blobObj.playlists.isEmpty()) {
                val tok = token(client, acct)
                val existingCloud = runCatching { client.pullFullCloudSync(tok, acct.uid) }.getOrNull()
                if (existingCloud != null && (existingCloud.favorites.isNotEmpty() || existingCloud.playlists.isNotEmpty())) {
                    return
                }
            }
            try {
                suppressFor(6000)
                val tok = token(client, acct)
                if (app.settings.account.first()?.uid != acct.uid) return
                client.publishLibrary(tok, acct.uid, blobObj)
                lastSeenUpdateTime = client.fetchCloudLibraryUpdateTime(tok, acct.uid)
            } catch (e: FirebaseRestException) {
                if (e.code == "HTTP 401") {
                    // Token expired mid-flight — refresh once and retry.
                    cachedToken = null
                    try {
                        val tok = token(client, acct)
                        if (app.settings.account.first()?.uid != acct.uid) return
                        client.publishLibrary(tok, acct.uid, blobObj)
                        lastSeenUpdateTime = client.fetchCloudLibraryUpdateTime(tok, acct.uid)
                    } catch (ignored: Exception) {
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline / transient error: silent — the next change retries.
        }
    }

    private suspend fun token(client: FirebaseRest, acct: Account): String {
        val now = System.currentTimeMillis()
        cachedToken?.let {
            if (it.uid == acct.uid && now - it.fetchedAt < 45 * 60 * 1000L) return it.value
        }
        val fresh = try {
            client.refreshIdToken(acct.refreshToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: acct.token
        cachedToken = CachedToken(acct.uid, fresh, now)
        return fresh
    }
}
