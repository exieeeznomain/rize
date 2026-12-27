package app.votify.mobile.data

import android.content.Context
import android.webkit.CookieManager
import app.votify.mobile.VotifyApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

enum class ExternalService(
    val displayName: String,
    val loginUrl: String,
) {
    YOUTUBE_MUSIC(
        displayName = "YouTube Music",
        loginUrl = "https://music.youtube.com/",
    ),
    SPOTIFY(
        displayName = "Spotify",
        loginUrl = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F",
    ),
}

data class ImportedExternalPlaylist(
    val name: String,
    val tracks: List<Track>,
)

data class ImportedExternalAccount(
    val service: ExternalService,
    val displayName: String,
    val handle: String,
    val avatarUrl: String?,
    val playlists: List<ImportedExternalPlaylist>,
    val likedTracks: List<Track>,
)

data class ExternalImportSummary(
    val service: ExternalService,
    val displayName: String,
    val avatarUpdated: Boolean,
    val playlistsCount: Int,
    val tracksCount: Int,
    val likedCount: Int,
)

object ServiceAccountImporter {
    private const val EXT_PREFS = "votify_external_profile"
    private const val KEY_EXT_AVATAR = "avatar_url"
    private const val KEY_EXT_NAME = "display_name"
    private const val KEY_EXT_SERVICE = "service"

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    @Volatile
    private var capturedSpotifyToken: String? = null
    @Volatile
    private var capturedSpotifyClientToken: String? = null

    fun onSpotifyAuthorizationHeader(authHeader: String?) {
        val raw = authHeader?.trim().orEmpty()
        if (raw.startsWith("Bearer ", ignoreCase = true)) {
            val tok = raw.substring(7).trim()
            if (tok.length > 20) {
                capturedSpotifyToken = tok
            }
        }
    }

    fun onSpotifyClientTokenHeader(clientToken: String?) {
        val tok = clientToken?.trim().orEmpty()
        if (tok.length > 10) {
            capturedSpotifyClientToken = tok
        }
    }

    fun clearCapturedSpotifyToken() {
        capturedSpotifyToken = null
        capturedSpotifyClientToken = null
    }

    fun hasCapturedSpotifyToken(): Boolean = !capturedSpotifyToken.isNullOrBlank()

    fun hasCapturedSpotifyClientToken(): Boolean = !capturedSpotifyClientToken.isNullOrBlank()

    fun getSavedExternalAvatar(context: Context): String? =
        context.getSharedPreferences(EXT_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_EXT_AVATAR, null)
            ?.takeIf { it.isNotBlank() }

    private fun saveExternalProfile(context: Context, imported: ImportedExternalAccount) {
        context.getSharedPreferences(EXT_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_EXT_NAME, imported.displayName)
            .putString(KEY_EXT_AVATAR, imported.avatarUrl.orEmpty())
            .putString(KEY_EXT_SERVICE, imported.service.name)
            .apply()
    }

    fun hasLoggedInCookies(service: ExternalService): Boolean {
        val cm = CookieManager.getInstance()
        return when (service) {
            ExternalService.YOUTUBE_MUSIC -> {
                val cookies = cm.getCookie("https://music.youtube.com").orEmpty()
                cookies.contains("SAPISID=") || cookies.contains("__Secure-3PAPISID=")
            }
            ExternalService.SPOTIFY -> {
                val cookies = cm.getCookie("https://open.spotify.com").orEmpty()
                cookies.contains("sp_dc=")
            }
        }
    }

    private fun extractCookieValue(cookies: String, name: String): String? {
        return cookies.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }

    private fun computeSapisidHash(sapisid: String, origin: String = "https://music.youtube.com"): String {
        val ts = System.currentTimeMillis() / 1000L
        val input = "$ts $sapisid $origin"
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$hex"
    }

    suspend fun extractFromCookies(service: ExternalService): ImportedExternalAccount =
        withContext(Dispatchers.IO) {
            CookieManager.getInstance().flush()
            when (service) {
                ExternalService.YOUTUBE_MUSIC -> extractYoutubeMusic()
                ExternalService.SPOTIFY -> extractSpotify()
            }
        }

    // =========================================================================
    // YouTube Music Innertube extractor (direct HTTP with WebView cookies)
    // =========================================================================

    private fun ytPost(path: String, cookies: String, authHeader: String, body: JSONObject): JSONObject {
        val ctx = JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", "1.20241204.01.00")
                put("hl", "ru")
                put("gl", "RU")
            })
        }
        val payload = JSONObject(body.toString()).apply { put("context", ctx) }
        val conn = (URL("https://music.youtube.com$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Cookie", cookies)
            setRequestProperty("Authorization", authHeader)
            setRequestProperty("X-Origin", "https://music.youtube.com")
            setRequestProperty("X-Goog-AuthUser", "0")
            setRequestProperty("User-Agent", DESKTOP_UA)
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("YouTube Music HTTP $code")
        return JSONObject(text)
    }

    private fun walkJson(node: Any?, fn: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> {
                fn(node)
                val keys = node.keys()
                while (keys.hasNext()) {
                    walkJson(node.opt(keys.next()), fn)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    walkJson(node.opt(i), fn)
                }
            }
        }
    }

    private fun runText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString()
    }

    private fun parseDuration(str: String): Int {
        val parts = str.trim().split(':').mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun extractYtTracks(json: JSONObject): List<Track> {
        val tracks = mutableListOf<Track>()
        val seen = HashSet<String>()
        walkJson(json) { n ->
            n.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                var videoId = r.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                if (videoId.isBlank()) {
                    walkJson(r) { sub ->
                        if (videoId.isBlank()) {
                            videoId = sub.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                        }
                    }
                }
                if (videoId.isBlank() || videoId in seen) return@let
                val cols = r.optJSONArray("flexColumns") ?: return@let
                val title = runText(
                    cols.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                ).trim()
                if (title.isBlank()) return@let
                seen.add(videoId)

                val artistFull = runText(
                    cols.optJSONObject(1)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                )
                val artist = artistFull.substringBefore("•").trim().ifBlank { "Unknown" }

                val fixed = r.optJSONArray("fixedColumns")
                val durStr = runText(
                    fixed?.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                        ?.optJSONObject("text")
                )
                val durationSec = parseDuration(durStr)

                val thumbs = r.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                val cover = if (thumbs != null && thumbs.length() > 0) {
                    thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                } else ""

                tracks.add(Track(id = videoId, title = title, artist = artist, cover = cover, duration = durationSec))
            }

            n.optJSONObject("playlistVideoRenderer")?.let { pv ->
                val videoId = pv.optString("videoId").trim()
                val title = runText(pv.optJSONObject("title")).trim()
                if (videoId.isBlank() || title.isBlank() || videoId in seen) return@let
                seen.add(videoId)
                val artist = runText(pv.optJSONObject("shortBylineText")).trim().ifBlank { "Unknown" }
                val dur = pv.optString("lengthSeconds").toIntOrNull()?.coerceAtLeast(0) ?: 0
                val thumbs = pv.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val cover = if (thumbs != null && thumbs.length() > 0) {
                    thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                } else ""
                tracks.add(Track(id = videoId, title = title, artist = artist, cover = cover, duration = dur))
            }
        }
        return tracks
    }

    private fun findYtContinuation(json: JSONObject): String? {
        var token: String? = null
        walkJson(json) { n ->
            if (token != null) return@walkJson
            val next = n.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
            if (next != null) {
                token = next
                return@walkJson
            }
            val cmd = n.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }
            if (cmd != null) {
                token = cmd
            }
        }
        return token
    }

    private fun extractYtAllTracks(
        initialJson: JSONObject,
        cookies: String,
        authHeader: String,
        maxPages: Int = 20,
    ): List<Track> {
        val all = mutableListOf<Track>()
        val seenIds = HashSet<String>()
        fun append(json: JSONObject) {
            for (t in extractYtTracks(json)) {
                if (seenIds.add(t.id)) all.add(t)
            }
        }
        append(initialJson)
        var cont = findYtContinuation(initialJson)
        var page = 1
        while (cont != null && page < maxPages) {
            val nextJson = runCatching {
                ytPost(
                    "/youtubei/v1/browse",
                    cookies,
                    authHeader,
                    JSONObject().put("continuation", cont),
                )
            }.getOrNull() ?: break
            val before = all.size
            append(nextJson)
            val nextCont = findYtContinuation(nextJson)
            if (nextCont == cont || all.size == before) break
            cont = nextCont
            page++
        }
        return all
    }

    private fun extractYoutubeMusic(): ImportedExternalAccount {
        val cookies = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
        val sapisid = extractCookieValue(cookies, "SAPISID")
            ?: extractCookieValue(cookies, "__Secure-3PAPISID")
            ?: throw IllegalStateException("Сначала войдите в аккаунт YouTube Music")
        val authHeader = computeSapisidHash(sapisid)

        var displayName = ""
        var handle = ""
        var avatarUrl = ""
        runCatching {
            val acc = ytPost(
                "/youtubei/v1/account/account_menu",
                cookies,
                authHeader,
                JSONObject().put("deviceTheme", "DEVICE_THEME_SELECTED"),
            )
            walkJson(acc) { n ->
                if (displayName.isBlank()) {
                    n.optJSONObject("accountName")?.let { displayName = runText(it).trim() }
                }
                if (handle.isBlank()) {
                    n.optJSONObject("channelHandle")?.let { handle = runText(it).trim() }
                }
                if (avatarUrl.isBlank()) {
                    val th = n.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
                    if (th != null && th.length() > 0) {
                        avatarUrl = th.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
                    }
                }
            }
        }

        val plRefs = mutableListOf<Pair<String, String>>()
        val seenPl = HashSet<String>()
        fun normalizePlaylistBrowseId(rawId: String): String {
            val id = rawId.trim()
            return when {
                id.startsWith("VL") -> id
                id.startsWith("PL") || id.startsWith("RDCLAK") || id.startsWith("OLAK") -> "VL$id"
                else -> ""
            }
        }
        fun collectPlaylistsFromJson(lib: JSONObject) {
            walkJson(lib) { n ->
                val two = n.optJSONObject("musicTwoRowItemRenderer")
                if (two != null) {
                    var pid = normalizePlaylistBrowseId(
                        two.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId")
                            .orEmpty()
                    )
                    if (pid.isBlank()) {
                        var wpId = ""
                        walkJson(two) { sub ->
                            if (wpId.isBlank()) {
                                wpId = sub.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
                            }
                        }
                        pid = normalizePlaylistBrowseId(wpId)
                    }
                    if (pid.isNotBlank() && pid != "VLLM" && pid != "VLSE" && seenPl.add(pid)) {
                        val name = runText(two.optJSONObject("title")).trim()
                        if (name.isNotBlank()) plRefs.add(pid to name)
                    }
                }
                val resp = n.optJSONObject("musicResponsiveListItemRenderer")
                if (resp != null) {
                    val pid = normalizePlaylistBrowseId(
                        resp.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId")
                            .orEmpty()
                    )
                    if (pid.isNotBlank() && pid != "VLLM" && pid != "VLSE" && seenPl.add(pid)) {
                        val cols = resp.optJSONArray("flexColumns")
                        val name = runText(
                            cols?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")
                        ).trim()
                        if (name.isNotBlank()) plRefs.add(pid to name)
                    }
                }
            }
        }
        for (rootBrowseId in listOf("FEmusic_liked_playlists", "FEmusic_library_landing")) {
            runCatching {
                val firstJson = ytPost(
                    "/youtubei/v1/browse",
                    cookies,
                    authHeader,
                    JSONObject().put("browseId", rootBrowseId),
                )
                collectPlaylistsFromJson(firstJson)
                var cont = findYtContinuation(firstJson)
                var page = 1
                while (cont != null && page < 5) {
                    val nextJson = runCatching {
                        ytPost(
                            "/youtubei/v1/browse",
                            cookies,
                            authHeader,
                            JSONObject().put("continuation", cont),
                        )
                    }.getOrNull() ?: break
                    collectPlaylistsFromJson(nextJson)
                    val nextCont = findYtContinuation(nextJson)
                    if (nextCont == cont) break
                    cont = nextCont
                    page++
                }
            }
        }

        val playlists = mutableListOf<ImportedExternalPlaylist>()
        for ((browseId, name) in plRefs.take(40)) {
            runCatching {
                val plJson = ytPost(
                    "/youtubei/v1/browse",
                    cookies,
                    authHeader,
                    JSONObject().put("browseId", browseId),
                )
                val tracks = extractYtAllTracks(plJson, cookies, authHeader)
                if (tracks.isNotEmpty()) {
                    playlists.add(ImportedExternalPlaylist(name = name, tracks = tracks))
                }
            }
        }

        val likedTracks = runCatching {
            val likedJson = ytPost(
                "/youtubei/v1/browse",
                cookies,
                authHeader,
                JSONObject().put("browseId", "FEmusic_liked_videos"),
            )
            extractYtAllTracks(likedJson, cookies, authHeader)
        }.getOrDefault(emptyList())

        val cleanHandle = handle.removePrefix("@").lowercase()
            .replace(Regex("[^a-z0-9_.]"), "")
            .take(24)
            .ifBlank { "youtube_music" }

        return ImportedExternalAccount(
            service = ExternalService.YOUTUBE_MUSIC,
            displayName = displayName.ifBlank { "YouTube Music" },
            handle = cleanHandle,
            avatarUrl = avatarUrl.takeIf { it.startsWith("http") },
            playlists = playlists,
            likedTracks = likedTracks,
        )
    }

    // =========================================================================
    // Spotify Web Player Pathfinder API extractor (avoids api.spotify.com 429)
    // =========================================================================

    private const val SPOTIFY_WEB_CLIENT_ID = "d8a5ed958d274c2e8ee717e6a4b0971d"
    private const val SPOTIFY_PATHFINDER_URL = "https://api-partner.spotify.com/pathfinder/v2/query"

    private val jsonParser = Json { ignoreUnknownKeys = true }

    private val defaultPathfinderHashes = mapOf(
        "profileAttributes" to "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0",
        "libraryV3" to "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c",
        "fetchPlaylist" to "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e",
        "fetchLibraryTracks" to "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240",
    )

    @Volatile
    private var pathfinderHashes: Map<String, String> = defaultPathfinderHashes

    internal data class SpotifyPathfinderProfile(
        val displayName: String,
        val handle: String,
        val avatarUrl: String,
    )

    internal data class SpotifyPlaylistRef(
        val uri: String,
        val name: String,
    )

    internal data class SpotifyLibraryPage(
        val playlists: List<SpotifyPlaylistRef>,
        val totalCount: Int,
        val invalidFilter: Boolean = false,
    )

    internal data class SpotifyTracksPage(
        val tracks: List<Track>,
        val totalCount: Int,
    )

    private fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArr(): JsonArray? = this as? JsonArray

    private fun JsonObject?.str(key: String): String =
        (this?.get(key) as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            .orEmpty()

    private fun JsonObject?.intVal(key: String, default: Int = 0): Int =
        this?.get(key)?.jsonPrimitive?.intOrNull ?: default

    private fun JsonObject?.longVal(key: String, default: Long = 0L): Long =
        this?.get(key)?.jsonPrimitive?.longOrNull ?: default

    private fun pickSpotifyImageUrl(sources: JsonArray?): String {
        if (sources == null || sources.isEmpty()) return ""
        var bestUrl = ""
        var bestWidth = -1
        for (el in sources) {
            val obj = el.asObj() ?: continue
            val url = obj.str("url").trim()
            if (url.isBlank()) continue
            val width = obj.intVal("width", 0)
            if (bestUrl.isBlank() || width > bestWidth) {
                bestUrl = url
                bestWidth = width
            }
        }
        return bestUrl
    }

    internal fun extractPathfinderHashesFromJs(js: String): Map<String, String> {
        val found = mutableMapOf<String, String>()
        val pattern = Regex(
            """new\s+[A-Za-z0-9_$.]+\("(profileAttributes|libraryV3|fetchPlaylist|fetchLibraryTracks)","query","([0-9a-f]{64})""""
        )
        for (match in pattern.findAll(js)) {
            val op = match.groupValues[1]
            val hash = match.groupValues[2]
            if (op.isNotBlank() && hash.length == 64 && op !in found) {
                found[op] = hash
            }
        }
        return found
    }

    private val cyrillicTranslitMap = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ґ' to "g", 'д' to "d",
        'е' to "e", 'ё' to "yo", 'є' to "ye", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'і' to "i", 'ї' to "yi", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh",
        'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu",
        'я' to "ya",
    )

    internal fun sanitizeSpotifyHandle(raw: String, fallback: String = "spotify"): String {
        val sb = StringBuilder()
        for (ch in raw.lowercase()) {
            val mapped = cyrillicTranslitMap[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else if (ch in 'a'..'z' || ch in '0'..'9' || ch == '_') {
                sb.append(ch)
            } else if (ch == ' ') {
                if (sb.isNotEmpty() && sb.last() != '_') sb.append('_')
            }
        }
        return sb.toString().trim('_').take(20).ifBlank { fallback }
    }

    internal fun isOpaqueSpotifyId(value: String): Boolean {
        val s = value.trim()
        if (s.length < 20) return false
        if (!s.all { it.isLetterOrDigit() }) return false
        return (s.startsWith("31") && s.length >= 24) || (s.any { it.isDigit() } && s.any { it.isLetter() })
    }

    internal fun extractPathfinderErrorMessage(jsonText: String): String? {
        val root = runCatching { jsonParser.parseToJsonElement(jsonText).asObj() }.getOrNull() ?: return null
        val errors = root["errors"].asArr() ?: return null
        if (errors.isEmpty()) return null
        return errors.firstOrNull()?.asObj()?.str("message")?.ifBlank { null } ?: "GraphQL error"
    }

    internal fun parseSpotifyPathfinderProfile(jsonText: String): SpotifyPathfinderProfile? {
        val root = runCatching { jsonParser.parseToJsonElement(jsonText).asObj() }.getOrNull() ?: return null
        val profile = root["data"].asObj()?.get("me").asObj()?.get("profile").asObj() ?: return null
        val uri = profile.str("uri").trim()
        val username = profile.str("username").trim()
        val socialHandle = profile.str("socialHandle").trim()
        val name = profile.str("name").trim()
        val rawId = username.ifBlank { uri.substringAfterLast(':').trim() }.ifBlank { name }
        val displayName = name.ifBlank { rawId }
        if (displayName.isBlank() && rawId.isBlank()) return null
        val avatarUrl = pickSpotifyImageUrl(profile["avatar"].asObj()?.get("sources").asArr())
        val handleSource = when {
            socialHandle.isNotBlank() -> socialHandle
            rawId.isNotBlank() && !isOpaqueSpotifyId(rawId) -> rawId
            name.isNotBlank() -> name
            else -> rawId
        }
        val cleanHandle = sanitizeSpotifyHandle(handleSource, fallback = "spotify")
        return SpotifyPathfinderProfile(
            displayName = displayName.ifBlank { "Spotify" },
            handle = cleanHandle,
            avatarUrl = avatarUrl,
        )
    }

    internal fun parseSpotifyPathfinderLibraryPlaylists(jsonText: String): SpotifyLibraryPage {
        val root = runCatching { jsonParser.parseToJsonElement(jsonText).asObj() }.getOrNull()
            ?: return SpotifyLibraryPage(emptyList(), 0)
        val lib = root["data"].asObj()?.get("me").asObj()?.get("libraryV3").asObj()
            ?: return SpotifyLibraryPage(emptyList(), 0)
        if (lib.str("__typename") == "LibraryInvalidFilterIdError") {
            return SpotifyLibraryPage(emptyList(), 0, invalidFilter = true)
        }
        val totalCount = lib.intVal("totalCount", 0)
        val items = lib["items"].asArr() ?: return SpotifyLibraryPage(emptyList(), totalCount)
        val playlists = mutableListOf<SpotifyPlaylistRef>()
        for (entry in items) {
            val item = entry.asObj()?.get("item").asObj() ?: continue
            if (item.str("__typename") != "PlaylistResponseWrapper") continue
            val data = item["data"].asObj() ?: continue
            if (data.str("__typename") != "Playlist") continue
            val uri = data.str("uri").trim().ifBlank { item.str("_uri").trim() }
            if (!uri.startsWith("spotify:playlist:")) continue
            // Skip Spotify's built-in "Your Episodes" virtual playlist
            if (uri == "spotify:playlist:37i9dQZF1EY56PQjZ4R3") continue
            val name = data.str("name").trim().ifBlank { "Playlist ${playlists.size + 1}" }
            playlists.add(SpotifyPlaylistRef(uri = uri, name = name))
        }
        return SpotifyLibraryPage(playlists = playlists, totalCount = totalCount)
    }

    private fun parseSpotifyPathfinderTrack(fallbackUri: String, tr: JsonObject?): Track? {
        if (tr == null) return null
        val typename = tr.str("__typename")
        if (typename.isNotBlank() && typename != "Track") return null
        val uri = tr.str("uri").trim().ifBlank { fallbackUri.trim() }
        val rawId = uri.substringAfterLast(':').trim()
        val title = tr.str("name").trim()
        if (rawId.isBlank() || title.isBlank()) return null

        val artistItems = tr["artists"].asObj()?.get("items").asArr()
        val artists = buildList {
            if (artistItems != null) {
                for (a in artistItems) {
                    val artistName = a.asObj()?.get("profile").asObj()?.str("name")?.trim().orEmpty()
                    if (artistName.isNotEmpty()) add(artistName)
                }
            }
        }.joinToString(", ").ifBlank { "Unknown" }

        val cover = pickSpotifyImageUrl(
            tr["albumOfTrack"].asObj()?.get("coverArt").asObj()?.get("sources").asArr()
        )
        val durationObj = tr["trackDuration"].asObj() ?: tr["duration"].asObj()
        val durationSec = (durationObj.longVal("totalMilliseconds", 0L) / 1000L).toInt().coerceAtLeast(0)
        return Track(
            id = "sp_$rawId",
            title = title,
            artist = artists,
            cover = cover,
            duration = durationSec,
        )
    }

    private fun parseSpotifyEntityV3Track(fallbackUri: String, entity: JsonObject?): Track? {
        if (entity == null) return null
        val entityType = entity["entityTypeTrait"].asObj()?.str("type").orEmpty()
        if (entityType.isNotBlank() && !entityType.contains("Track", ignoreCase = true)) return null
        val uri = entity.str("uri").trim().ifBlank { fallbackUri.trim() }
        if (!uri.startsWith("spotify:track:")) return null
        val rawId = uri.substringAfterLast(':').trim()
        val identity = entity["identityTrait"].asObj()
        val title = identity?.str("name")?.trim().orEmpty()
        if (rawId.isBlank() || title.isBlank()) return null

        val contributors = identity?.get("contributors").asObj()?.get("items").asArr()
        val artists = buildList {
            if (contributors != null) {
                for (c in contributors) {
                    val obj = c.asObj() ?: continue
                    val artistName = obj.str("name").trim()
                        .ifBlank { obj["profile"].asObj()?.str("name")?.trim().orEmpty() }
                    if (artistName.isNotEmpty()) add(artistName)
                }
            }
        }.joinToString(", ").ifBlank { "Unknown" }

        val cover = pickSpotifyImageUrl(
            entity["visualIdentityTrait"].asObj()
                ?.get("squareCoverImage").asObj()
                ?.get("image").asObj()
                ?.get("data").asObj()
                ?.get("sources").asArr(),
        )
        val durObj = entity["consumptionExperienceTrait"].asObj()?.get("duration").asObj()
        val durSec = durObj?.longVal("seconds", 0L)?.toInt()?.coerceAtLeast(0) ?: 0
        return Track(
            id = "sp_$rawId",
            title = title,
            artist = artists,
            cover = cover,
            duration = durSec,
        )
    }

    internal fun parseSpotifyPathfinderPlaylistTracks(jsonText: String): SpotifyTracksPage {
        val root = runCatching { jsonParser.parseToJsonElement(jsonText).asObj() }.getOrNull()
            ?: return SpotifyTracksPage(emptyList(), 0)
        val content = root["data"].asObj()?.get("playlistV2").asObj()?.get("content").asObj()
            ?: return SpotifyTracksPage(emptyList(), 0)
        val totalCount = content.intVal("totalCount", 0)
        val items = content["items"].asArr() ?: return SpotifyTracksPage(emptyList(), totalCount)
        val tracks = mutableListOf<Track>()
        for (entry in items) {
            val entryObj = entry.asObj() ?: continue
            val itemV2 = entryObj["itemV2"].asObj()
            val v2Track = if (itemV2 != null && (itemV2.str("__typename") == "TrackResponseWrapper" || itemV2["data"].asObj()?.str("__typename") == "Track")) {
                parseSpotifyPathfinderTrack(itemV2.str("_uri"), itemV2["data"].asObj())
            } else {
                null
            }
            if (v2Track != null) {
                tracks.add(v2Track)
                continue
            }
            val itemV3 = entryObj["itemV3"].asObj()
            if (itemV3 != null) {
                parseSpotifyEntityV3Track(itemV3.str("_uri"), itemV3["data"].asObj())?.let(tracks::add)
            }
        }
        return SpotifyTracksPage(tracks = tracks, totalCount = totalCount)
    }

    internal fun parseSpotifyPathfinderLikedTracks(jsonText: String): SpotifyTracksPage {
        val root = runCatching { jsonParser.parseToJsonElement(jsonText).asObj() }.getOrNull()
            ?: return SpotifyTracksPage(emptyList(), 0)
        val tracksObj = root["data"].asObj()?.get("me").asObj()?.get("library").asObj()?.get("tracks").asObj()
            ?: return SpotifyTracksPage(emptyList(), 0)
        val totalCount = tracksObj.intVal("totalCount", 0)
        val items = tracksObj["items"].asArr() ?: return SpotifyTracksPage(emptyList(), totalCount)
        val tracks = mutableListOf<Track>()
        for (entry in items) {
            val trackWrapper = entry.asObj()?.get("track").asObj() ?: continue
            val fallbackUri = trackWrapper.str("_uri")
            parseSpotifyPathfinderTrack(fallbackUri, trackWrapper["data"].asObj())?.let(tracks::add)
        }
        return SpotifyTracksPage(tracks = tracks, totalCount = totalCount)
    }

    private fun httpRequestWithRetryAfter(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String? = null,
    ): Triple<Int, String, Long?> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 15_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
            }
        }
        if (body != null) {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val retryAfter = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val respBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return Triple(code, respBody, retryAfter)
    }

    private fun httpGetString(url: String, headers: Map<String, String>): Pair<Int, String> {
        val (code, body, _) = httpRequestWithRetryAfter(url, "GET", headers, null)
        return code to body
    }

    private fun refreshPathfinderHashesFromWeb(): Boolean {
        return runCatching {
            val (htmlCode, html) = httpGetString(
                "https://open.spotify.com/",
                mapOf(
                    "User-Agent" to DESKTOP_UA,
                    "Accept" to "text/html,application/xhtml+xml",
                ),
            )
            if (htmlCode !in 200..299) return@runCatching false
            val jsUrl = Regex("""https://open\.spotifycdn\.com/cdn/build/web-player/web-player\.[a-f0-9]+\.js""")
                .find(html)?.value ?: return@runCatching false
            val (jsCode, js) = httpGetString(jsUrl, mapOf("User-Agent" to DESKTOP_UA))
            if (jsCode !in 200..299 || js.isBlank()) return@runCatching false
            val extracted = extractPathfinderHashesFromJs(js)
            if (extracted.isNotEmpty()) {
                pathfinderHashes = defaultPathfinderHashes + extracted
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun fetchSpotifyClientToken(): String? {
        capturedSpotifyClientToken?.takeIf { it.isNotBlank() }?.let { return it }
        return runCatching {
            val deviceId = UUID.randomUUID().toString().replace("-", "")
            val payload = JSONObject().put(
                "client_data",
                JSONObject().apply {
                    put("client_version", "1.2.50.0")
                    put("client_id", SPOTIFY_WEB_CLIENT_ID)
                    put(
                        "js_sdk_data",
                        JSONObject().apply {
                            put("device_brand", "unknown")
                            put("device_model", "unknown")
                            put("os", "windows")
                            put("os_version", "NT 10.0")
                            put("device_id", deviceId)
                            put("device_type", "computer")
                        },
                    )
                },
            ).toString()
            val (code, body, _) = httpRequestWithRetryAfter(
                url = "https://clienttoken.spotify.com/v1/clienttoken",
                method = "POST",
                headers = mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                    "User-Agent" to DESKTOP_UA,
                ),
                body = payload,
            )
            if (code in 200..299) {
                val tok = JSONObject(body).optJSONObject("granted_token")?.optString("token").orEmpty()
                if (tok.isNotBlank()) {
                    capturedSpotifyClientToken = tok
                    return@runCatching tok
                }
            }
            null
        }.getOrNull()
    }

    private fun fetchSpotifyAccessToken(cookies: String): String {
        // Wait briefly for WebView's open.spotify.com JS to fire its Bearer request
        for (attempt in 0 until 24) {
            capturedSpotifyToken?.takeIf { it.isNotBlank() }?.let { return it }
            Thread.sleep(250L)
        }

        // 1. Try open.spotify.com HTML <script id="session">
        val (htmlCode, html) = httpGetString(
            "https://open.spotify.com/",
            mapOf(
                "Cookie" to cookies,
                "User-Agent" to DESKTOP_UA,
                "Accept" to "text/html,application/xhtml+xml",
            ),
        )
        if (htmlCode in 200..299) {
            val marker = Regex("""<script[^>]+id="session"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.getOrNull(1).orEmpty()
            val tok = runCatching { JSONObject(marker).optString("accessToken") }.getOrNull().orEmpty()
            if (tok.isNotBlank()) return tok
        }

        // 2. Legacy get_access_token endpoint
        val (code, body) = httpGetString(
            "https://open.spotify.com/get_access_token?reason=transport&productType=web-player",
            mapOf(
                "Cookie" to cookies,
                "User-Agent" to DESKTOP_UA,
                "Accept" to "application/json",
            ),
        )
        if (code in 200..299) {
            val token = runCatching { JSONObject(body).optString("accessToken") }.getOrNull().orEmpty()
            if (token.isNotBlank()) return token
        }

        throw IllegalStateException("Не удалось получить токен Spotify (HTTP $code). Подождите пару секунд на странице и нажмите «Готово».")
    }

    private fun mapSpotifyTrack(tr: JSONObject?): Track? {
        if (tr == null) return null
        val id = tr.optString("id").trim()
        val title = tr.optString("name").trim()
        if (id.isBlank() || title.isBlank()) return null
        val artistsArr = tr.optJSONArray("artists")
        val artists = buildList {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    val n = artistsArr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                    if (n.isNotEmpty()) add(n)
                }
            }
        }.joinToString(", ").ifBlank { "Unknown" }
        val imgs = tr.optJSONObject("album")?.optJSONArray("images")
        val cover = if (imgs != null && imgs.length() > 0) imgs.optJSONObject(0)?.optString("url").orEmpty() else ""
        val dur = (tr.optInt("duration_ms", 0) / 1000).coerceAtLeast(0)
        return Track(id = "sp_$id", title = title, artist = artists, cover = cover, duration = dur)
    }

    private fun queryPathfinder(
        operationName: String,
        variables: JSONObject,
        headers: Map<String, String>,
    ): Pair<Int, String> {
        var refreshedHashes = false
        var attempt = 0
        while (true) {
            val hash = pathfinderHashes[operationName]
                ?: return 400 to """{"error":"missing hash for $operationName"}"""
            val payload = JSONObject().apply {
                put("variables", variables)
                put("operationName", operationName)
                put(
                    "extensions",
                    JSONObject().put(
                        "persistedQuery",
                        JSONObject().put("version", 1).put("sha256Hash", hash),
                    ),
                )
            }.toString()

            val (code, body, retryAfter) = httpRequestWithRetryAfter(
                url = SPOTIFY_PATHFINDER_URL,
                method = "POST",
                headers = headers,
                body = payload,
            )
            if (code == 429 && attempt < 2) {
                val waitMs = ((retryAfter ?: 2L).coerceIn(1L, 8L)) * 1000L
                Thread.sleep(waitMs)
                attempt++
                continue
            }
            if (!refreshedHashes && (body.contains("PersistedQueryNotFound") || body.contains("PersistedQueryNotSupported"))) {
                refreshedHashes = true
                if (refreshPathfinderHashesFromWeb()) {
                    continue
                }
            }
            return code to body
        }
    }

    private fun extractSpotify(): ImportedExternalAccount {
        val cookies = CookieManager.getInstance().getCookie("https://open.spotify.com").orEmpty()
        if (!cookies.contains("sp_dc=")) {
            throw IllegalStateException("Сначала войдите в аккаунт Spotify")
        }
        val token = fetchSpotifyAccessToken(cookies)
        val clientToken = fetchSpotifyClientToken()
        val pathfinderHeaders = buildMap {
            put("Authorization", "Bearer $token")
            put("Content-Type", "application/json")
            put("Accept", "application/json")
            put("User-Agent", DESKTOP_UA)
            put("Origin", "https://open.spotify.com")
            put("Referer", "https://open.spotify.com/")
            clientToken?.takeIf { it.isNotBlank() }?.let { put("client-token", it) }
        }

        // 1. Fetch profile via Pathfinder (web player GraphQL, avoids api.spotify.com/v1 429)
        val (profCode, profBody) = queryPathfinder("profileAttributes", JSONObject(), pathfinderHeaders)
        var profile = if (profCode in 200..299) parseSpotifyPathfinderProfile(profBody) else null
        DiagnosticLogger.logImport("spotify profileAttributes http=$profCode parsed=${profile != null} err=${extractPathfinderErrorMessage(profBody).orEmpty()}")

        // 2. Fetch playlists via Pathfinder libraryV3
        val playlistRefs = mutableListOf<SpotifyPlaylistRef>()
        val seenPlUris = HashSet<String>()
        var usePlaylistFilter = true
        var libOffset = 0
        var libPage = 0
        while (libPage < 5 && playlistRefs.size < 40) {
            val vars = JSONObject().apply {
                put("filters", if (usePlaylistFilter) JSONArray().put("Playlists") else JSONArray())
                put("order", JSONObject.NULL)
                put("textFilter", JSONObject.NULL)
                put("features", JSONArray().put("LIKED_SONGS").put("YOUR_EPISODES_V2"))
                put("limit", 50)
                put("offset", libOffset)
                put("flatten", true)
                put("expandedFolders", JSONArray())
                put("folderUri", JSONObject.NULL)
                put("includeFoldersWhenFlattening", true)
            }
            val (libCode, libBody) = queryPathfinder("libraryV3", vars, pathfinderHeaders)
            if (libCode !in 200..299) {
                DiagnosticLogger.logImport("spotify libraryV3 http=$libCode offset=$libOffset")
                break
            }
            val parsed = parseSpotifyPathfinderLibraryPlaylists(libBody)
            if (parsed.invalidFilter && usePlaylistFilter) {
                usePlaylistFilter = false
                continue
            }
            for (pl in parsed.playlists) {
                if (seenPlUris.add(pl.uri)) playlistRefs.add(pl)
            }
            libOffset += 50
            libPage++
            if (parsed.totalCount <= libOffset) break
        }
        DiagnosticLogger.logImport("spotify libraryV3 playlistsFound=${playlistRefs.size}")

        val restHeaders = buildMap {
            put("Authorization", "Bearer $token")
            put("User-Agent", DESKTOP_UA)
            put("Accept", "application/json")
            clientToken?.takeIf { it.isNotBlank() }?.let { put("client-token", it) }
        }

        // 3. Fetch tracks for each playlist via Pathfinder fetchPlaylist (+ REST fallback)
        val playlists = mutableListOf<ImportedExternalPlaylist>()
        for (pl in playlistRefs.take(40)) {
            runCatching {
                val tracks = mutableListOf<Track>()
                var offset = 0
                var page = 0
                var lastErr: String? = null
                while (page < 10) {
                    val vars = JSONObject().apply {
                        put("uri", pl.uri)
                        put("offset", offset)
                        put("limit", 100)
                        put("enableWatchFeedEntrypoint", false)
                        put("includeEpisodeContentRatingsV2", false)
                    }
                    val (trCode, trBody) = queryPathfinder("fetchPlaylist", vars, pathfinderHeaders)
                    if (trCode !in 200..299) {
                        lastErr = "http=$trCode"
                        break
                    }
                    val gqlErr = extractPathfinderErrorMessage(trBody)
                    val parsed = parseSpotifyPathfinderPlaylistTracks(trBody)
                    if (parsed.tracks.isEmpty() && gqlErr != null) {
                        lastErr = gqlErr
                        break
                    }
                    tracks.addAll(parsed.tracks)
                    offset += 100
                    page++
                    if (parsed.tracks.isEmpty() || offset >= parsed.totalCount) break
                }
                if (tracks.isEmpty()) {
                    val plId = pl.uri.substringAfterLast(':').trim()
                    if (plId.isNotBlank()) {
                        val (rCode, rBody, _) = httpRequestWithRetryAfter(
                            url = "https://api.spotify.com/v1/playlists/$plId/tracks?limit=100",
                            method = "GET",
                            headers = restHeaders,
                        )
                        if (rCode in 200..299) {
                            val items = runCatching { JSONObject(rBody).optJSONArray("items") }.getOrNull()
                            if (items != null) {
                                for (i in 0 until items.length()) {
                                    mapSpotifyTrack(items.optJSONObject(i)?.optJSONObject("track"))?.let(tracks::add)
                                }
                            }
                        } else {
                            DiagnosticLogger.logImport("spotify rest playlist fallback http=$rCode pfErr=${lastErr.orEmpty()}")
                        }
                    }
                }
                if (tracks.isNotEmpty()) {
                    playlists.add(ImportedExternalPlaylist(pl.name, tracks))
                } else {
                    DiagnosticLogger.logImport("spotify playlist empty after fetch uri=${pl.uri} err=${lastErr.orEmpty()}")
                }
            }
        }

        // 4. Fetch liked tracks via Pathfinder fetchLibraryTracks (+ REST fallback)
        val likedTracks = mutableListOf<Track>()
        var favOffset = 0
        var favPage = 0
        var favErr: String? = null
        while (favPage < 10) {
            val vars = JSONObject().apply {
                put("offset", favOffset)
                put("limit", 50)
            }
            val (favCode, favBody) = queryPathfinder("fetchLibraryTracks", vars, pathfinderHeaders)
            if (favCode !in 200..299) {
                favErr = "http=$favCode"
                break
            }
            val gqlErr = extractPathfinderErrorMessage(favBody)
            val parsed = parseSpotifyPathfinderLikedTracks(favBody)
            if (parsed.tracks.isEmpty() && gqlErr != null) {
                favErr = gqlErr
                break
            }
            likedTracks.addAll(parsed.tracks)
            favOffset += 50
            favPage++
            if (parsed.tracks.isEmpty() || favOffset >= parsed.totalCount) break
        }
        if (likedTracks.isEmpty() && favErr != null) {
            val (rCode, rBody, _) = httpRequestWithRetryAfter(
                url = "https://api.spotify.com/v1/me/tracks?limit=50",
                method = "GET",
                headers = restHeaders,
            )
            if (rCode in 200..299) {
                val items = runCatching { JSONObject(rBody).optJSONArray("items") }.getOrNull()
                if (items != null) {
                    for (i in 0 until items.length()) {
                        mapSpotifyTrack(items.optJSONObject(i)?.optJSONObject("track"))?.let(likedTracks::add)
                    }
                }
            } else {
                DiagnosticLogger.logImport("spotify rest liked fallback http=$rCode pfErr=$favErr")
            }
        }
        DiagnosticLogger.logImport("spotify extracted playlists=${playlists.size} liked=${likedTracks.size}")

        // 5. Fallback to legacy REST API only if Pathfinder yielded nothing at all
        if (profile == null && playlists.isEmpty() && likedTracks.isEmpty()) {
            val (meCode, meBody) = httpGetString("https://api.spotify.com/v1/me", restHeaders)
            val me = if (meCode in 200..299) runCatching { JSONObject(meBody) }.getOrNull() else null
            if (me != null) {
                val rawName = me.optString("display_name").trim().ifBlank { me.optString("id").trim() }
                val rawId = me.optString("id").trim().ifBlank { rawName }
                val imgs = me.optJSONArray("images")
                val avatar = if (imgs != null && imgs.length() > 0) imgs.optJSONObject(0)?.optString("url").orEmpty() else ""
                val handleSrc = if (rawId.isNotBlank() && !isOpaqueSpotifyId(rawId)) rawId else rawName
                val cleanHandle = sanitizeSpotifyHandle(handleSrc, fallback = "spotify")
                profile = SpotifyPathfinderProfile(
                    displayName = rawName.ifBlank { "Spotify" },
                    handle = cleanHandle,
                    avatarUrl = avatar,
                )
            } else {
                throw IllegalStateException("Spotify HTTP $profCode (Pathfinder) / $meCode (/me)")
            }
        }

        return ImportedExternalAccount(
            service = ExternalService.SPOTIFY,
            displayName = profile?.displayName?.ifBlank { "Spotify" } ?: "Spotify",
            handle = profile?.handle?.ifBlank { "spotify" } ?: "spotify",
            avatarUrl = profile?.avatarUrl?.takeIf { it.startsWith("http") },
            playlists = playlists,
            likedTracks = likedTracks,
        )
    }

    // =========================================================================
    // Apply imported profile & library to RIZE
    // =========================================================================

    suspend fun applyImportedAccount(
        app: VotifyApp,
        imported: ImportedExternalAccount,
        applyProfile: Boolean = true,
    ): ExternalImportSummary = withContext(Dispatchers.IO + NonCancellable) {
        val accountBeforeImport = app.settings.account.first()
        CloudSyncAuto.suppressFor(8_000)
        var avatarUpdated = false
        var pendingExternalAccount: Triple<String, String, String>? = null
        if (applyProfile) {
            saveExternalProfile(app, imported)
            val currentAcct = app.settings.account.first()
            if (currentAcct != null && currentAcct.token.isNotBlank() && currentAcct.uid.isNotBlank()) {
                val cfg = FirebaseRest.effectiveConfig(app.settings.settings.first().firebaseConfig)
                val client = cfg?.let { FirebaseRest(it) }
                if (client != null) {
                    val token = runCatching { client.refreshIdToken(currentAcct.refreshToken) }
                        .getOrNull() ?: currentAcct.token
                    val existingProf = runCatching { client.getProfile(token, currentAcct.uid) }.getOrNull()
                    val newAvatar = imported.avatarUrl ?: existingProf?.avatar.orEmpty()
                    runCatching {
                        client.saveProfile(
                            idToken = token,
                            uid = currentAcct.uid,
                            displayName = imported.displayName,
                            handle = existingProf?.handle?.ifBlank { imported.handle } ?: imported.handle,
                            photoUrl = newAvatar,
                            bio = existingProf?.about,
                            banner = existingProf?.banner,
                            favTrack = existingProf?.favTrack,
                            status = existingProf?.status,
                            tg = existingProf?.tg,
                            ds = existingProf?.ds,
                            site = existingProf?.site,
                            color = existingProf?.color,
                        )
                    }
                    avatarUpdated = !imported.avatarUrl.isNullOrBlank()
                }
                app.library.setCurrentUserId(currentAcct.uid)
                app.settings.setAccount(
                    email = currentAcct.email,
                    username = imported.displayName,
                    token = currentAcct.token,
                    uid = currentAcct.uid,
                    refreshToken = currentAcct.refreshToken,
                )
            } else {
                val extUid = "ext_${imported.service.name.lowercase()}_${imported.handle}"
                val extEmail = "${imported.handle}@${imported.service.name.lowercase()}.rize"
                app.library.setCurrentUserId(extUid)
                pendingExternalAccount = Triple(extEmail, imported.displayName, extUid)
                avatarUpdated = !imported.avatarUrl.isNullOrBlank()
            }
        }

        var totalTracks = 0
        var playlistsCount = 0
        val existingByName = app.library.playlists.first().associateBy { it.name.trim().lowercase() }

        for (pl in imported.playlists) {
            if (pl.tracks.isEmpty()) continue
            val existing = existingByName[pl.name.trim().lowercase()]
            val pid = existing?.id ?: app.library.createPlaylist(pl.name)
            var addedAny = existing == null
            for (t in pl.tracks) {
                if (app.library.addToPlaylist(pid, t)) {
                    totalTracks++
                    addedAny = true
                }
            }
            if (addedAny) playlistsCount++
        }

        var likedAdded = 0
        val existingFavs = app.library.favoriteIds.first()
        for (t in imported.likedTracks) {
            if (t.id !in existingFavs) {
                if (app.library.toggleFavorite(t)) likedAdded++
            }
        }

        pendingExternalAccount?.let { (extEmail, displayName, extUid) ->
            app.settings.setAccount(
                email = extEmail,
                username = displayName,
                token = "",
                uid = extUid,
                refreshToken = "",
            )
        }

        if (accountBeforeImport != null && (playlistsCount > 0 || likedAdded > 0)) {
            CloudSyncAuto.uploadAfterImport(app, accountBeforeImport)
        }

        DiagnosticLogger.logImport("applyImportedAccount service=${imported.service.name} playlists=$playlistsCount tracks=$totalTracks liked=$likedAdded")

        ExternalImportSummary(
            service = imported.service,
            displayName = imported.displayName,
            avatarUpdated = avatarUpdated,
            playlistsCount = playlistsCount,
            tracksCount = totalTracks,
            likedCount = likedAdded,
        )
    }
}
