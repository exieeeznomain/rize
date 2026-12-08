package app.votify.mobile.data

import app.votify.mobile.data.local.FavoriteEntity
import app.votify.mobile.data.local.HistoryEntity
import app.votify.mobile.data.local.PlaylistEntity
import app.votify.mobile.data.local.PlaylistTrackEntity
import app.votify.mobile.data.local.TrackEntity
import app.votify.mobile.data.local.VotifyDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Compact wire format for one track inside the sync blob. */
@Serializable
data class SyncTrack(val id: String, val t: String, val a: String, val c: String, val d: Int)

@Serializable
data class SyncFavorite(val addedAt: Long, val track: SyncTrack)

@Serializable
data class SyncPlaylist(val name: String, val createdAt: Long, val tracks: List<SyncTrack>, val cover: String? = null)

@Serializable
data class SyncHistoryItem(val playedAt: Long, val track: SyncTrack)

/** Everything that travels to the account cloud: settings + favorites + playlists + history. */
@Serializable
data class SyncBlob(
    val v: Int = 1,
    val theme: String = "",
    val customTheme: String = "",
    val customPrefs: String = "",
    val backgroundUrl: String = "",
    val favorites: List<SyncFavorite> = emptyList(),
    val playlists: List<SyncPlaylist> = emptyList(),
    val history: List<SyncHistoryItem> = emptyList(),
)

/**
 * Account cloud sync for standalone (Firebase) mode: favorites, playlists, history and settings
 * are synchronized in real time with the user's private Firestore document and PC app.
 */
class CloudSync(
    private val db: VotifyDatabase,
    private val settingsRepo: SettingsRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** True when the local library holds anything worth keeping (favorites / playlists / history). */
    suspend fun hasLocalData(): Boolean =
        db.favorites().count() > 0 || db.playlists().count() > 0

    suspend fun exportBlob(userId: String = ""): SyncBlob {
        val s = settingsRepo.settings.first()
        val ownerId = userId.ifBlank { settingsRepo.account.first()?.let { it.uid.ifBlank { it.email } } ?: "" }
        val tracks = db.tracks().syncExport().associateBy { it.id }
        val favorites = db.favorites().getAll().mapNotNull { f ->
            tracks[f.trackId]?.let { SyncFavorite(f.addedAt, SyncTrack(it.id, it.title, it.artist, it.cover, it.duration)) }
        }
        val playlists = db.playlists().getAllForUser(ownerId).map { p ->
            SyncPlaylist(
                name = p.name,
                createdAt = p.createdAt,
                tracks = db.playlists().tracksOf(p.id).map { SyncTrack(it.id, it.title, it.artist, it.cover, it.duration) },
                cover = p.customCover,
            )
        }
        val historyEntries = db.history().getRecent(100)
        val history = historyEntries.mapNotNull { h ->
            tracks[h.trackId]?.let { SyncHistoryItem(h.playedAt, SyncTrack(it.id, it.title, it.artist, it.cover, it.duration)) }
        }
        return SyncBlob(
            theme = s.theme.key,
            customTheme = s.customTheme,
            customPrefs = s.customPrefs,
            backgroundUrl = s.backgroundUrl,
            favorites = favorites,
            playlists = playlists,
            history = history,
        )
    }

    suspend fun clearLocalLibrary() {
        db.favorites().clear()
        db.playlists().clearAllTracks()
        db.playlists().clearAll()
        db.history().clear()
    }

    suspend fun importBlob(
        blob: SyncBlob,
        preserveLocalFavorites: Boolean = false,
        userId: String = "",
        applySettings: Boolean = false,
    ) {
        val ownerId = userId.ifBlank { settingsRepo.account.first()?.let { it.uid.ifBlank { it.email } } ?: "" }
        if (applySettings) {
            settingsRepo.importCloudSettings(
                themeKey = blob.theme,
                customTheme = blob.customTheme,
                customPrefsJson = blob.customPrefs,
                backgroundUrl = blob.backgroundUrl,
            )
        }

        // Favorites: upsert the tracks, insert links, and optionally prune favorites removed on other devices
        val favTracks = blob.favorites.map { TrackEntity(it.track.id, it.track.t, it.track.a, it.track.c, it.track.d) }
        if (favTracks.isNotEmpty()) {
            db.tracks().upsertAll(favTracks)
            db.favorites().insertAll(blob.favorites.map { FavoriteEntity(it.track.id, it.addedAt) })
        }
        if (!preserveLocalFavorites) {
            val cloudFavIds = blob.favorites.map { it.track.id }.toSet()
            val localFavs = db.favorites().getAll()
            localFavs.forEach { f ->
                if (f.trackId !in cloudFavIds) {
                    db.favorites().delete(f.trackId)
                }
            }
        }

        // Playlists: hard-delete any playlists belonging to other accounts or deleted in cloud
        val now = System.currentTimeMillis()
        db.playlists().deleteWhereUserIdNot(ownerId)
        if (!preserveLocalFavorites) {
            val cloudNames = blob.playlists.map { it.name }.toSet()
            db.playlists().getAllForUser(ownerId).filter { it.name !in cloudNames }.forEach { removed ->
                db.playlists().clearTracks(removed.id)
                db.playlists().delete(removed.id)
            }
        }
        blob.playlists.forEach { p ->
            val existing = db.playlists().byNameForUser(p.name, ownerId)
            val pid = existing?.id ?: db.playlists().insert(
                PlaylistEntity(0, p.name, p.createdAt, now, customCover = p.cover, userId = ownerId),
            )
            if (existing != null && p.cover != null && existing.customCover.isNullOrBlank()) {
                db.playlists().updateCover(pid, p.cover, now)
            }
            // Preserve user-added tracks if the playlist already exists locally
            val existingTracks = if (existing != null) db.playlists().tracksOf(pid).map { SyncTrack(it.id, it.title, it.artist, it.cover, it.duration) } else emptyList()
            // Union local and cloud tracks: never drop local tracks if local has more or user added tracks!
            val mergedTracks = (existingTracks + p.tracks).distinctBy { it.id.ifBlank { "${it.t}_${it.a}".lowercase() } }
            db.playlists().clearTracks(pid)
            mergedTracks.forEachIndexed { i, t ->
                db.tracks().upsert(TrackEntity(t.id, t.t, t.a, t.c, t.d))
                db.playlists().insertTrack(PlaylistTrackEntity(pid, t.id, i, now))
            }
        }

        // History: upsert tracks, insert history entries
        val histTracks = blob.history.map { TrackEntity(it.track.id, it.track.t, it.track.a, it.track.c, it.track.d) }
        if (histTracks.isNotEmpty()) {
            db.tracks().upsertAll(histTracks)
            val entries = blob.history.map { HistoryEntity(id = 0, trackId = it.track.id, playedAt = it.playedAt) }
            db.history().insertAll(entries)
            db.history().trim(keep = 2000)
        }
    }

    fun toJson(blob: SyncBlob): String = json.encodeToString(SyncBlob.serializer(), blob)

    fun fromJson(raw: String): SyncBlob? =
        runCatching { json.decodeFromString<SyncBlob>(raw) }.getOrNull()
}
