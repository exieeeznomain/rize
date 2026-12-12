package app.votify.mobile.data

import android.content.Context
import app.votify.mobile.data.local.VotifyDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Persistent cumulative listening statistics bound to the signed-in account:
 * - Firestore (`users/{uid}/sync/stats`) for Firebase accounts
 * - RIZE hosting backend (`/api/stats/sync` & `/api/stats/me`) when server is configured
 * - Local per-uid SharedPreferences cache for instant offline reads
 * Survives app reinstalls, device switches, and local history trimming.
 */
class AccountStatsRepository(
    context: Context,
    private val database: VotifyDatabase,
    private val settingsRepo: SettingsRepository,
    private val scope: CoroutineScope,
    private val api: VotifyApi? = null,
) {
    private val prefs = context.getSharedPreferences("rize_account_stats", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _snapshot = MutableStateFlow(CloudStatsSnapshot())
    val snapshot: StateFlow<CloudStatsSnapshot> = _snapshot

    @Volatile
    private var activeKey: String = "stats_guest"

    private var pushJob: Job? = null

    init {
        scope.launch {
            settingsRepo.account.collectLatest { acct ->
                val key = bucketKey(acct)
                activeKey = key
                var current = loadLocal(key)

                // Guest session only: seed one-time from pre-stats Room history if never migrated
                if ((acct == null || acct.uid.isBlank()) &&
                    current.totalPlays == 0 &&
                    !prefs.getBoolean("room_migrated_once", false)
                ) {
                    val seeded = seedFromRoom()
                    if (seeded.totalPlays > 0) {
                        current = seeded
                        saveLocal(key, seeded)
                        prefs.edit().putBoolean("room_migrated_once", true).apply()
                    }
                }
                _snapshot.value = current

                if (acct != null && acct.uid.isNotBlank()) {
                    runCatching { syncWithCloud(acct, key) }
                }
            }
        }
    }

    fun clearStatsForAccount(uid: String?) {
        synchronized(lock) {
            if (!uid.isNullOrBlank()) {
                prefs.edit().remove("stats_$uid").apply()
                if (activeKey == "stats_$uid") {
                    _snapshot.value = CloudStatsSnapshot()
                }
            }
        }
    }

    fun recordPlay(track: Track, playedAtMillis: Long = System.currentTimeMillis()) {
        val next = synchronized(lock) {
            val base = loadLocal(activeKey).let { if (it.totalPlays >= _snapshot.value.totalPlays) it else _snapshot.value }
            val updated = base.recordPlay(track, playedAtMillis)
            saveLocal(activeKey, updated)
            _snapshot.value = updated
            updated
        }

        pushJob?.cancel()
        pushJob = scope.launch {
            delay(2500)
            val acct = settingsRepo.account.first() ?: return@launch
            if (acct.uid.isBlank()) return@launch
            pushSnapshotToCloud(acct, next)
        }
    }

    suspend fun syncNow() {
        val acct = settingsRepo.account.first() ?: return
        if (acct.uid.isBlank()) return
        val key = bucketKey(acct)
        syncWithCloud(acct, key)
    }

    private fun bucketKey(acct: Account?): String =
        if (acct == null || acct.uid.isBlank()) "stats_guest" else "stats_${acct.uid}"

    private fun loadLocal(key: String): CloudStatsSnapshot {
        val raw = prefs.getString(key, null).orEmpty()
        return CloudStatsSnapshot.fromJson(raw) ?: CloudStatsSnapshot()
    }

    private fun saveLocal(key: String, snap: CloudStatsSnapshot) {
        prefs.edit().putString(key, snap.toJson()).apply()
    }

    private suspend fun seedFromRoom(): CloudStatsSnapshot = withContext(Dispatchers.IO) {
        runCatching {
            val totalPlays = database.history().observeTotalPlays().first()
            if (totalPlays == 0) return@runCatching CloudStatsSnapshot()
            val uniqueCount = database.history().observeDistinctCount().first()
            val totalDuration = database.history().observeTotalDurationSeconds().first()
            val artistRows = database.history().observeTopArtists(60).first()
            val playRecords = database.history().getPlayRecords(2000)
            val zone = ZoneId.systemDefault()
            val days = playRecords
                .asSequence()
                .map { it.playedAt }
                .filter { it > 0L }
                .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
                .distinct()
                .sortedDescending()
                .take(730)
                .toList()

            val hourly = IntArray(24)
            val monthly = linkedMapOf<String, MutableMap<String, Int>>()
            val trackMap = linkedMapOf<String, TopTrackStat>()
            val uniqueIds = linkedSetOf<String>()

            for (rec in playRecords) {
                if (rec.trackId.isNotBlank()) uniqueIds.add(rec.trackId)
                if (rec.playedAt > 0L) {
                    val zoned = Instant.ofEpochMilli(rec.playedAt).atZone(zone)
                    val h = zoned.hour
                    if (h in 0..23) hourly[h]++
                    val artistName = rec.artist.trim()
                    if (artistName.isNotBlank() &&
                        !artistName.equals("Unknown", ignoreCase = true) &&
                        !artistName.equals("Неизвестный исполнитель", ignoreCase = true)
                    ) {
                        val mKey = "%04d-%02d".format(zoned.year, zoned.monthValue)
                        val bucket = monthly.getOrPut(mKey) { linkedMapOf() }
                        val existingKey = bucket.keys.firstOrNull { it.equals(artistName, ignoreCase = true) } ?: artistName
                        bucket[existingKey] = (bucket[existingKey] ?: 0) + 1
                    }
                }
                if (rec.trackId.isNotBlank() && rec.title.isNotBlank()) {
                    val prev = trackMap[rec.trackId]
                    trackMap[rec.trackId] = TopTrackStat(
                        id = rec.trackId,
                        title = rec.title,
                        artist = rec.artist,
                        cover = rec.cover.ifBlank { prev?.cover.orEmpty() },
                        duration = if (rec.duration > 0) rec.duration else (prev?.duration ?: 0),
                        plays = (prev?.plays ?: 0) + 1,
                    )
                }
            }

            val monthlyTop = monthly.keys.sorted().takeLast(24).associateWith { mk ->
                monthly[mk].orEmpty().entries.sortedByDescending { it.value }.take(25).associate { it.key to it.value }
            }

            CloudStatsSnapshot(
                totalPlays = totalPlays,
                totalDurationSeconds = totalDuration,
                uniqueTrackIds = uniqueIds.toList().takeLast(1000),
                uniqueTrackCount = uniqueCount,
                activeEpochDays = days,
                artists = artistRows.map { ArtistStat(name = it.name, plays = it.plays, cover = it.cover) },
                tracks = trackMap.values.sortedByDescending { it.plays }.take(60),
                hourlyPlays = hourly.toList(),
                monthlyArtistPlays = monthlyTop,
            )
        }.getOrDefault(CloudStatsSnapshot())
    }

    private suspend fun syncWithCloud(acct: Account, key: String) = withContext(Dispatchers.IO) {
        val currentSettings = settingsRepo.settings.first()
        val hostingEnabled = api != null && (currentSettings.serverUrl.isNotBlank() || !acct.isFirebase)

        var cloud: CloudStatsSnapshot? = null
        var client: FirebaseRest? = null
        var token = acct.token

        if (acct.isFirebase) {
            val cfg = FirebaseRest.effectiveConfig(currentSettings.firebaseConfig)
            if (cfg != null) {
                client = FirebaseRest(cfg)
                token = runCatching { client.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token
                cloud = client.pullAccountStats(token, acct.uid)
            }
        }

        val hosted = if (hostingEnabled) api?.pullAccountStats(acct.uid) else null
        val local = loadLocal(key)

        var merged = local
        if (cloud != null) merged = merged.mergeWith(cloud)
        if (hosted != null) merged = merged.mergeWith(hosted)

        if (merged.totalPlays == 0 && !prefs.getBoolean("room_migrated_once", false)) {
            val seeded = seedFromRoom()
            if (seeded.totalPlays > 0) {
                merged = seeded
                prefs.edit().putBoolean("room_migrated_once", true).apply()
            }
        }

        if (activeKey == key) {
            synchronized(lock) {
                saveLocal(key, merged)
                _snapshot.value = merged
            }
        } else {
            saveLocal(key, merged)
        }

        if (merged.totalPlays > 0 && client != null && merged != cloud) {
            client.pushAccountStats(token, acct.uid, merged)
        }
        if (merged.totalPlays > 0 && hostingEnabled && merged != hosted) {
            val cp = parseCustomPrefs(currentSettings.customPrefs)
            val curName = acct.username.ifBlank { acct.email.substringBefore('@') }
            val curHandle = acct.username.trim().lowercase().removePrefix("@")
                .ifBlank { acct.email.substringBefore('@') }
            api?.pushAccountStats(
                uid = acct.uid,
                displayName = curName,
                handle = curHandle,
                statsPublic = cp.statsPublic,
                snapshot = merged,
            )
        }
    }

    private suspend fun pushSnapshotToCloud(acct: Account, snap: CloudStatsSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val currentSettings = settingsRepo.settings.first()
            val cp = parseCustomPrefs(currentSettings.customPrefs)
            val curName = acct.username.ifBlank { acct.email.substringBefore('@') }
            val curHandle = acct.username.trim().lowercase().removePrefix("@")
                .ifBlank { acct.email.substringBefore('@') }
            val hostingEnabled = api != null && (currentSettings.serverUrl.isNotBlank() || !acct.isFirebase)

            var merged = snap
            var client: FirebaseRest? = null
            var token = acct.token

            if (acct.isFirebase) {
                val cfg = FirebaseRest.effectiveConfig(currentSettings.firebaseConfig)
                if (cfg != null) {
                    client = FirebaseRest(cfg)
                    token = runCatching { client.refreshIdToken(acct.refreshToken) }.getOrNull() ?: acct.token
                    // Merge with latest cloud state before pushing so parallel devices never overwrite each other
                    val cloud = client.pullAccountStats(token, acct.uid)
                    if (cloud != null) merged = merged.mergeWith(cloud)
                }
            }

            if (hostingEnabled) {
                val hosted = api?.pullAccountStats(acct.uid)
                if (hosted != null) merged = merged.mergeWith(hosted)
            }

            if (merged != snap) {
                synchronized(lock) {
                    saveLocal(bucketKey(acct), merged)
                    if (activeKey == bucketKey(acct)) _snapshot.value = merged
                }
            }

            if (client != null) {
                client.pushAccountStats(token, acct.uid, merged)
                if (cp.statsPublic) {
                    val favCount = database.favorites().observeCount().first()
                    val plsCount = database.playlists().observeSummaries().first().size
                    val publicStats = merged.toListeningStats(favCount, plsCount)
                    // Pass empty displayName/handle so existing Firestore name, @handle, and avatar are never overwritten
                    client.saveProfile(
                        idToken = token,
                        uid = acct.uid,
                        displayName = "",
                        handle = "",
                        statsPublic = true,
                        publicStats = publicStats,
                    )
                }
            }

            if (hostingEnabled) {
                api?.pushAccountStats(
                    uid = acct.uid,
                    displayName = curName,
                    handle = curHandle,
                    statsPublic = cp.statsPublic,
                    snapshot = merged,
                )
            }
        }
    }
}
