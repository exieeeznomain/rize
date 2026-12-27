package app.votify.mobile.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import app.votify.mobile.data.EmbeddedMusicSource
import app.votify.mobile.data.Track
import org.json.JSONArray
import org.json.JSONObject

/** Persists the paused session locally without saving temporary stream URLs. */
@UnstableApi
internal class PlaybackResumeStore(context: Context) {
    private val prefs = context.getSharedPreferences("playback_resume", Context.MODE_PRIVATE)

    data class Snapshot(
        val items: List<MediaItem>,
        val index: Int,
        val positionMs: Long,
        val repeatMode: Int,
        val playbackParameters: PlaybackParameters,
    ) {
        fun restoreTo(player: Player) {
            player.repeatMode = repeatMode
            player.playbackParameters = playbackParameters
            player.setMediaItems(items, index, positionMs)
        }

        fun forMediaSession() = MediaSession.MediaItemsWithStartPosition(items, index, positionMs)
    }

    fun save(player: Player, owner: String) {
        if (player.mediaItemCount == 0) {
            clear(owner)
            return
        }
        val queue = JSONArray()
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            queue.put(JSONObject().apply {
                put("id", item.mediaId)
                put("title", item.mediaMetadata.title?.toString().orEmpty())
                put("artist", item.mediaMetadata.artist?.toString().orEmpty())
                put("cover", item.mediaMetadata.artworkUri?.toString().orEmpty())
                put("mime", item.localConfiguration?.mimeType.orEmpty())
            })
        }
        val snapshot = JSONObject().apply {
            put("owner", owner)
            put("queue", queue)
            put("index", player.currentMediaItemIndex)
            put("position", player.currentPosition.coerceAtLeast(0))
            put("repeat", player.repeatMode)
            put("speed", player.playbackParameters.speed.toDouble())
            put("pitch", player.playbackParameters.pitch.toDouble())
        }.toString()
        if (prefs.getString(KEY, null) != snapshot) prefs.edit().putString(KEY, snapshot).apply()
    }

    fun load(owner: String): Snapshot? {
        val stored = read() ?: return null
        if (stored.optString("owner") != owner) return null
        return runCatching {
            val queue = stored.getJSONArray("queue")
            val items = List(queue.length()) { index ->
                val value = queue.getJSONObject(index)
                val id = value.getString("id")
                require(id.isNotBlank())
                val title = value.optString("title")
                val artist = value.optString("artist")
                EmbeddedMusicSource.rememberTrackMeta(Track(id = id, title = title, artist = artist))
                MediaItem.Builder()
                    .setMediaId(id)
                    .setUri(playbackUri(id))
                    .setMimeType(value.optString("mime").ifBlank { null })
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(title)
                            .setArtist(artist)
                            .setArtworkUri(value.optString("cover").takeIf { it.isNotBlank() }?.let(Uri::parse))
                            .build(),
                    )
                    .build()
            }
            if (items.isEmpty()) return null
            Snapshot(
                items = items,
                index = stored.optInt("index").coerceIn(0, items.lastIndex),
                positionMs = stored.optLong("position").coerceAtLeast(0),
                repeatMode = stored.optInt("repeat").coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL),
                playbackParameters = PlaybackParameters(
                    stored.optDouble("speed", 1.0).toFloat().coerceIn(0.1f, 5f),
                    stored.optDouble("pitch", 1.0).toFloat().coerceIn(0.1f, 5f),
                ),
            )
        }.getOrNull()
    }

    fun clear(owner: String) {
        if (read()?.optString("owner") == owner) prefs.edit().remove(KEY).apply()
    }

    private fun read(): JSONObject? = prefs.getString(KEY, null)?.let { raw ->
        runCatching { JSONObject(raw) }.getOrNull()
    }

    companion object {
        private const val KEY = "snapshot"
    }
}
