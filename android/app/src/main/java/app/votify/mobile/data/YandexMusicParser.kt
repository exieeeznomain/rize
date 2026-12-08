package app.votify.mobile.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface YandexTarget {
    data class UuidPlaylist(val uuid: String) : YandexTarget
    data class UserPlaylist(val owner: String, val kind: String) : YandexTarget
    data class Album(val albumId: String) : YandexTarget
    data class SingleTrack(val trackId: String) : YandexTarget
    data class Artist(val artistId: String) : YandexTarget
    data class UserProfile(val owner: String) : YandexTarget
}

data class YandexTrackCandidate(
    val title: String,
    val artist: String,
    val cover: String = "",
    val durationSec: Int = 0,
)

data class YandexParseResult(
    val name: String,
    val tracks: List<YandexTrackCandidate>,
)

/**
 * Pure URL and JSON response parser for Yandex Music (`music.yandex.*`),
 * supporting both modern `api.music.yandex.net` payloads (including `lk.*` UUID links)
 * and classic `handlers` JSX payloads.
 */
object YandexMusicParser {

    private val json = Json { ignoreUnknownKeys = true }

    private val trackRegex = Regex("""(?:track/|trackId=)(\d+)""", RegexOption.IGNORE_CASE)
    private val uuidPlaylistRegex = Regex("""playlists/(lk\.[a-zA-Z0-9._-]+|[0-9a-fA-F-]{16,})""", RegexOption.IGNORE_CASE)
    private val userPlaylistRegex = Regex("""(?:users|user|iframe/playlist)/([^/?#]+)/(?:playlists/)?(\d+)""", RegexOption.IGNORE_CASE)
    private val albumRegex = Regex("""album/(\d+)""", RegexOption.IGNORE_CASE)
    private val artistRegex = Regex("""artist/(\d+)""", RegexOption.IGNORE_CASE)
    private val profileRegex = Regex("""(?:users|user)/([^/?#]+)(?:/(?:playlists|tracks|likes))?/?$""", RegexOption.IGNORE_CASE)

    fun isYandexMusicUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return "music.yandex." in u || "yandex.ru/music" in u || "yandex.com/music" in u
    }

    fun parseUrl(url: String): YandexTarget? {
        val raw = url.trim()
        if (raw.isBlank()) return null
        val cleanPath = raw.substringBefore('?').substringBefore('#')

        trackRegex.find(raw)?.let { return YandexTarget.SingleTrack(it.groupValues[1]) }
        uuidPlaylistRegex.find(cleanPath)?.let { return YandexTarget.UuidPlaylist(it.groupValues[1]) }
        userPlaylistRegex.find(cleanPath)?.let {
            return YandexTarget.UserPlaylist(it.groupValues[1], it.groupValues[2])
        }
        albumRegex.find(cleanPath)?.let {
            if (!cleanPath.contains("/track/", ignoreCase = true)) {
                return YandexTarget.Album(it.groupValues[1])
            }
        }
        artistRegex.find(cleanPath)?.let { return YandexTarget.Artist(it.groupValues[1]) }
        profileRegex.find(cleanPath)?.let { return YandexTarget.UserProfile(it.groupValues[1]) }
        return null
    }

    fun parsePlaylistJson(rawJson: String, fallbackName: String): YandexParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val pl = root["result"] as? JsonObject
            ?: root["playlist"] as? JsonObject
            ?: root
        val title = pl["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackName
        val tracksArray = pl["tracks"] as? JsonArray ?: return null
        val parsed = tracksArray.mapNotNull { elem ->
            val obj = (elem as? JsonObject)?.get("track") as? JsonObject ?: (elem as? JsonObject) ?: return@mapNotNull null
            extractTrack(obj)
        }
        if (parsed.isEmpty()) return null
        return YandexParseResult(name = title, tracks = parsed)
    }

    fun parseAlbumJson(rawJson: String, fallbackName: String): YandexParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val album = root["result"] as? JsonObject ?: root
        val title = album["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackName
        val albumArtist = extractArtists(album["artists"] as? JsonArray)
        val albumCover = formatCoverUri(album["coverUri"]?.jsonPrimitive?.contentOrNull)
        val volumes = album["volumes"] as? JsonArray ?: return null
        val parsed = mutableListOf<YandexTrackCandidate>()
        for (vol in volumes) {
            val arr = vol as? JsonArray ?: continue
            for (elem in arr) {
                val obj = elem as? JsonObject ?: continue
                extractTrack(obj, fallbackArtist = albumArtist, fallbackCover = albumCover)?.let(parsed::add)
            }
        }
        if (parsed.isEmpty()) return null
        return YandexParseResult(name = title, tracks = parsed)
    }

    fun parseTrackJson(rawJson: String): YandexParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val obj = when (val res = root["result"]) {
            is JsonArray -> res.firstOrNull() as? JsonObject
            is JsonObject -> res
            else -> root["track"] as? JsonObject ?: root
        } ?: return null
        val track = extractTrack(obj) ?: return null
        return YandexParseResult(name = track.title, tracks = listOf(track))
    }

    fun parseArtistTracksJson(rawJson: String, fallbackName: String): YandexParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val container = root["result"] as? JsonObject ?: root
        val artistName = container["artist"]?.let { it as? JsonObject }?.get("name")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: fallbackName
        val tracksArray = container["tracks"] as? JsonArray ?: return null
        val parsed = tracksArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            extractTrack(obj, fallbackArtist = artistName)
        }
        if (parsed.isEmpty()) return null
        return YandexParseResult(name = "Треки: $artistName", tracks = parsed)
    }

    private fun extractTrack(
        obj: JsonObject,
        fallbackArtist: String = "",
        fallbackCover: String = "",
    ): YandexTrackCandidate? {
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val artist = extractArtists(obj["artists"] as? JsonArray)
            .ifBlank { obj["artist"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
            .ifBlank { fallbackArtist }
        val cover = formatCoverUri(obj["coverUri"]?.jsonPrimitive?.contentOrNull)
            .ifBlank {
                val firstAlbumCover = (obj["albums"] as? JsonArray)
                    ?.firstOrNull()?.let { it as? JsonObject }
                    ?.get("coverUri")?.jsonPrimitive?.contentOrNull
                formatCoverUri(firstAlbumCover)
            }
            .ifBlank { fallbackCover }
        val durationSec = ((obj["durationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L) / 1000L).toInt()
        return YandexTrackCandidate(title = title, artist = artist, cover = cover, durationSec = durationSec)
    }

    private fun extractArtists(arr: JsonArray?): String {
        if (arr == null) return ""
        return arr.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { n -> n.isNotBlank() } }
            .joinToString(", ")
    }

    internal fun formatCoverUri(uri: String?): String {
        val clean = uri?.trim()?.takeIf { it.isNotBlank() } ?: return ""
        val withSize = clean.replace("%%", "400x400")
        return when {
            withSize.startsWith("https://") || withSize.startsWith("http://") -> withSize
            withSize.startsWith("//") -> "https:$withSize"
            else -> "https://$withSize"
        }
    }
}
