package app.votify.mobile.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One track extracted from an Apple Music page: no playback data yet, metadata only. */
data class AppleTrackCandidate(
    val title: String,
    val artist: String,
    val durationMs: Int = 0,
    /** mzstatic artwork template, e.g. `…/600x600bb.jpg` after [expandArtworkUrl]. */
    val coverTemplate: String = "",
    val catalogId: String = "",
)

data class AppleParseResult(
    val name: String,
    val coverTemplate: String = "",
    val tracks: List<AppleTrackCandidate>,
)

/**
 * Pure parser for Apple Music (`music.apple.com` / `itunes.apple.com`).
 *
 * The public web page embeds the whole playlist/album/song payload — without any auth —
 * in `<script type="application/json" id="serialized-server-data">`. Sections with
 * `itemKind == "trackLockup"` carry the track list; the header section carries the title
 * and artwork. A `schema:music-playlist` JSON-LD block serves as the fallback, and the
 * legacy iTunes Lookup API (albums only) as the last resort.
 */
object AppleMusicParser {

    private val json = Json { ignoreUnknownKeys = true }

    private val playlistRegex = Regex("""playlist/(?:[^/?#]*/)?(pl\.[0-9a-zA-Z]+)""", RegexOption.IGNORE_CASE)
    private val albumRegex = Regex("""album/(?:[^/?#]*/)?(\d+)""", RegexOption.IGNORE_CASE)
    private val songRegex = Regex("""song/(?:[^/?#]*/)?(\d+)""", RegexOption.IGNORE_CASE)
    private val albumSongRegex = Regex("""[?&]i=(\d+)""", RegexOption.IGNORE_CASE)
    private val artistRegex = Regex("""artist/(?:[^/?#]*/)?(\d+)""", RegexOption.IGNORE_CASE)
    private val lookupIdRegex = Regex("""[?&]id=(\d+)""", RegexOption.IGNORE_CASE)
    private val storefrontRegex = Regex("""/(?:[a-z]{2}/)?(?:playlist|album|song|artist|curator)/[a-z]{2,3}/(\d+)""", RegexOption.IGNORE_CASE)
    private val countryRegex = Regex("""music\.apple\.com/([a-z]{2})/""", RegexOption.IGNORE_CASE)

    private const val ARTWORK_SIZE = 600

    fun isAppleMusicUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return "music.apple.com" in u || "itunes.apple.com" in u
    }

    /** Numeric catalog id for iTunes Lookup (albums/songs); playlists use `pl.*` ids. */
    fun parseLookupId(url: String): String? {
        val albumSong = albumSongRegex.find(url)?.groupValues?.get(1)
        if (albumSong != null) return albumSong
        val song = songRegex.find(url)?.groupValues?.get(1)
        if (song != null) return song
        return albumRegex.find(url)?.groupValues?.get(1)
            ?: lookupIdRegex.find(url)?.groupValues?.get(1)
    }

    /** Two-letter storefront from the URL (`/us/`, `/ru/`…), defaulting to `us`. */
    fun parseStorefront(url: String): String =
        countryRegex.find(url)?.groupValues?.get(1)?.lowercase()?.takeIf { it.length == 2 } ?: "us"

    /** Extracts the `<script id="serialized-server-data">` payload from the page HTML. */
    fun extractServerDataJson(html: String): String? =
        Regex(
            """<script[^>]*id=["']serialized-server-data["'][^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(html)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    /**
     * Parses the serialized-server-data JSON. Works for playlists, albums, single songs
     * and artist pages (top songs). `artistHint` (the page `<title>`) supplies the artist
     * for artist pages — the server data itself does not carry the artist's display name.
     */
    fun parseServerData(rawJson: String, artistHint: String = ""): AppleParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val pages = root["data"] as? JsonArray ?: return null
        val hintArtist = artistHint.trim()

        var name = ""
        var cover = ""
        val tracks = mutableListOf<AppleTrackCandidate>()

        for (pageElem in pages) {
            val page = pageElem as? JsonObject ?: continue
            val data = page["data"] as? JsonObject ?: continue
            val sections = data["sections"] as? JsonArray ?: continue

            for (secElem in sections) {
                val section = secElem as? JsonObject ?: continue
                when (section["itemKind"]?.jsonPrimitive?.contentOrNull) {
                    "containerDetailHeaderLockup" -> {
                        val header = (section["items"] as? JsonArray)
                            ?.firstOrNull()?.let { it as? JsonObject } ?: continue
                        if (name.isBlank()) name = header["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                        if (cover.isBlank()) {
                            cover = artworkUrlOf(header["artwork"])
                                ?: artworkUrlOf(header["tallArtwork"]).orEmpty()
                        }
                    }
                    "trackLockup" -> {
                        for (itemElem in section["items"] as? JsonArray ?: continue) {
                            val item = itemElem as? JsonObject ?: continue
                            val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            if (title.isBlank()) continue
                            val artist = item["artistName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                                .ifBlank {
                                    (item["subtitleLinks"] as? JsonArray)
                                        ?.mapNotNull { link ->
                                            (link as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
                                        }
                                        ?.joinToString(", ")
                                        .orEmpty()
                                }
                            val descriptor = item["contentDescriptor"] as? JsonObject
                            val ids = descriptor?.get("identifiers") as? JsonObject
                            tracks.add(
                                AppleTrackCandidate(
                                    catalogId = (ids?.get("storeAdamID") as? JsonPrimitive)?.contentOrNull.orEmpty(),
                                    title = title,
                                    artist = artist,
                                    durationMs = item["duration"]?.jsonPrimitive?.intOrNull ?: 0,
                                    coverTemplate = artworkUrlOf(item["artwork"]).orEmpty(),
                                ),
                            )
                        }
                    }
                    "songDetailHeader" -> {
                        val song = (section["items"] as? JsonArray)
                            ?.firstOrNull()?.let { it as? JsonObject } ?: continue
                        val title = song["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (title.isBlank()) continue
                        val artist = song["artists"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            .ifBlank {
                                (song["artistLinks"] as? JsonArray)
                                    ?.firstOrNull()?.let { it as? JsonObject }
                                    ?.get("title")?.jsonPrimitive?.contentOrNull
                                    .orEmpty()
                            }
                        if (name.isBlank()) name = title
                        if (cover.isBlank()) cover = artworkUrlOf(song["artwork"]).orEmpty()
                        tracks.add(
                            AppleTrackCandidate(
                                title = title,
                                artist = artist,
                                durationMs = 0,
                                coverTemplate = artworkUrlOf(song["artwork"]).orEmpty(),
                            ),
                        )
                    }
                    "artistFeaturedContentAndTracks" -> {
                        // Artist page: top songs live in item.tracks; the artist is the page subject.
                        val item = (section["items"] as? JsonArray)
                            ?.firstOrNull()?.let { it as? JsonObject } ?: continue
                        val artist = hintArtist.ifBlank { artistNameOf(item) }
                        for (trackElem in item["tracks"] as? JsonArray ?: continue) {
                            val track = trackElem as? JsonObject ?: continue
                            val title = track["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            if (title.isBlank()) continue
                            tracks.add(
                                AppleTrackCandidate(
                                    title = title,
                                    artist = artist,
                                    durationMs = 0,
                                    coverTemplate = artworkUrlOf(track["artwork"]).orEmpty(),
                                ),
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }

        if (tracks.isEmpty()) return null
        if (name.isBlank()) name = "Apple Music"
        return AppleParseResult(name = name, coverTemplate = cover, tracks = tracks)
    }

    /** Fallback: the `schema:music-playlist` / `MusicAlbum` JSON-LD block. */
    fun parseJsonLd(rawJson: String): AppleParseResult? {
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
        val obj = root as? JsonObject ?: return null

        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val cover = obj["image"]?.let { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull
                is JsonObject -> (el["url"] as? JsonPrimitive)?.contentOrNull
                is JsonArray -> (el.firstOrNull() as? JsonPrimitive)?.contentOrNull
                else -> null
            }
        }.orEmpty()

        val tracks = mutableListOf<AppleTrackCandidate>()
        val trackNode = obj["tracks"] ?: obj["track"]
        val trackList = when (trackNode) {
            is JsonArray -> trackNode
            is JsonObject -> trackNode["itemListElement"] as? JsonArray
            else -> null
        }
        for (elem in trackList ?: return null) {
            val item = (elem as? JsonObject)?.get("item")?.let { it as? JsonObject } ?: (elem as? JsonObject) ?: continue
            val title = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank()) continue
            val artist = artistFromByArtist(item["byArtist"])
            val url = (item["url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val duration = (item["duration"] as? JsonPrimitive)?.contentOrNull
            val audio = item["audio"] as? JsonObject
            tracks.add(AppleTrackCandidate(
                title = title,
                artist = artist,
                catalogId = parseLookupId(url).orEmpty(),
                durationMs = duration?.let { runCatching { java.time.Duration.parse(it).toMillis().toInt() }.getOrNull() } ?: 0,
                coverTemplate = (audio?.get("thumbnailUrl") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            ))
        }
        if (tracks.isEmpty()) return null
        return AppleParseResult(name = name.ifBlank { "Apple Music" }, coverTemplate = cover, tracks = tracks)
    }

    /** mzstatic template (`…/{w}x{h}bb.{f}`) → concrete 600×600 JPEG/PNG url. */
    fun expandArtworkUrl(template: String?, width: Int = ARTWORK_SIZE): String {
        val clean = template?.trim().orEmpty()
        if (clean.isBlank()) return ""
        return clean
            .replace("{w}", width.toString())
            .replace("{h}", width.toString())
            .replace("{c}", "bb")
            .replace("{f}", "jpg")
            .replace("{height}", width.toString())
            .replace("{width}", width.toString())
    }

    // ------------------------------------------------------------------ internals

    private fun artworkUrlOf(node: kotlinx.serialization.json.JsonElement?): String? {
        val dict = (node as? JsonObject)?.get("dictionary") as? JsonObject ?: return null
        val template = dict["url"]?.jsonPrimitive?.contentOrNull ?: return null
        return expandArtworkUrl(template)
    }

    private fun artistFromByArtist(node: kotlinx.serialization.json.JsonElement?): String = when (node) {
        is JsonObject -> node["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        is JsonArray -> node.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim() }
            .joinToString(", ")
        else -> ""
    }

    /** Artist name for the artist-page featured section (best effort: name → artistName → title). */
    private fun artistNameOf(item: JsonObject): String =
        listOf("name", "artistName", "title")
            .firstNotNullOfOrNull { key -> (item[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } }
            .orEmpty()
}
