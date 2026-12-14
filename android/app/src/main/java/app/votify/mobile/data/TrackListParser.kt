package app.votify.mobile.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Pure parser for "no link" imports: a pasted list (`Исполнитель — Название`, one per
 * line) or exported files (TXT / CSV / JSON, including Apple Music "Export Library" text
 * exports — same formats the PC client accepts).
 */
object TrackListParser {

    /** Metadata-only track; resolved to a playable track later by [EmbeddedMusicSource]. */
    data class Candidate(
        val title: String,
        val artist: String = "",
        val durationSec: Int = 0,
        val cover: String = "",
    )

    /** A named group of tracks — one future playlist. */
    data class Batch<T>(val name: String, val tracks: List<T>)

    data class ParsedExport(val likes: List<Candidate>, val playlists: List<Batch<Candidate>>)

    private const val MAX_TRACKS_PER_BATCH = 1000

    // ------------------------------------------------------------------ plain lines

    /**
     * `Исполнитель — Название`, one track per line. Tolerates numbering (`1.`, `01)`),
     * trailing durations (`3:45`, `(3:45)`) and all dash styles (—, –, -, •).
     * Lines that look like URLs are skipped (they belong to the link field).
     */
    fun parsePlainLines(text: String): List<Candidate> {
        val out = mutableListOf<Candidate>()
        for (rawLine in text.lines()) {
            var line = rawLine.trim()
            if (line.isEmpty() || "http://" in line.lowercase() || "https://" in line.lowercase()) continue
            // Strip common list decorations.
            line = line.replace(Regex("""^\s*\d{1,3}\s*[.)\]]\s*"""), "")      // "1. ", "01) "
            line = line.replace(Regex("""^\s*[-–—•]\s*"""), "")                 // leading bullet
            // Trailing duration "(3:45)" or " — 3:45".
            val duration = Regex("""\((\d{1,2}:\d{2}(?::\d{2})?)\)\s*$""").find(line)?.let { m ->
                line = line.removeRange(m.range).trim()
                parseDuration(m.groupValues[1])
            } ?: 0

            val (artist, title) = splitArtistTitle(line)
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) continue
            out.add(
                Candidate(
                    title = cleanTitle,
                    artist = artist.trim(),
                    durationSec = duration,
                ),
            )
            if (out.size >= MAX_TRACKS_PER_BATCH) break
        }
        return out
    }

    /**
     * Splits "Artist - Title" (any dash style) on the first separator that has spaces on
     * both sides, so titles with dashes inside ("Song - Remix" → artist "Song") still
     * degrade gracefully. Returns (artist, title).
     */
    fun splitArtistTitle(line: String): Pair<String, String> {
        val match = Regex("""^(.+?)\s+[-–—]\s+(.+)$""").find(line) ?: return "" to line
        return match.groupValues[1].trim() to match.groupValues[2].trim()
    }

    /** "3:45" → 225, "1:02:03" → 3723; plain numbers → as-is seconds. */
    fun parseDuration(value: String): Int {
        val s = value.trim()
        if (s.isBlank()) return 0
        if (':' in s) {
            val parts = s.split(':').map { it.trim().toIntOrNull() ?: 0 }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> 0
            }
        }
        val n = s.toIntOrNull() ?: return 0
        return n.coerceAtLeast(0)
    }

    // ------------------------------------------------------------------ file exports

    /**
     * Parses an exported file's text: JSON (desktop export / Apple Library export) or
     * CSV/TXT with a header row. Returns null when nothing recognizable was found —
     * the caller then falls back to [parsePlainLines].
     */
    fun parseExport(text: String): ParsedExport? {
        val trimmed = text.trim()
        if (trimmed.length > 2 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
            return runCatching { parseJsonExport(trimmed) }.getOrNull()
        }
        val csv = parseCsvExport(text)
        return if (csv.likes.isEmpty() && csv.playlists.isEmpty()) null else csv
    }

    /** CSV/TXT with a header row (`Title`, `Artist`, `Duration`, `Playlist Name`…). */
    fun parseCsvExport(text: String): ParsedExport {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return ParsedExport(emptyList(), emptyList())
        val first = lines[0]
        val delim = when {
            '\t' in first -> '\t'
            ';' in first && ',' !in first -> ';'
            else -> ','
        }
        val headers = splitCsvRow(first, delim).map { it.lowercase().replace("'", "").replace("\"", "") }
        if (headers.none { it.isNotBlank() }) return ParsedExport(emptyList(), emptyList())

        val titleCol = headers.indexOfFirst { it.matches(Regex("^(title|name|track\\s*name|song(\\s*name)?|track\\s*description)$")) }
            .let { if (it >= 0) it else headers.indexOfFirst { h -> h.contains("title") || h.contains("song") || h.contains("track") } }
        val artistCol = headers.indexOfFirst { it.matches(Regex("^(artist(\\s*name)?|artist\\(s\\)|creator|uploader)$")) }
            .let { if (it >= 0) it else headers.indexOfFirst { h -> h.contains("artist") } }
        val durCol = headers.indexOfFirst { it.contains("duration") || it.contains("time") || it.contains("length") }
        val plCol = headers.indexOfFirst { it.contains("playlist") || it.contains("container") }

        if (titleCol < 0 && artistCol < 0) return ParsedExport(emptyList(), emptyList())

        val likes = mutableListOf<Candidate>()
        val playlists = LinkedHashMap<String, MutableList<Candidate>>()
        for (i in 1 until lines.size) {
            val cols = splitCsvRow(lines[i], delim)
            fun cell(col: Int) = if (col in cols.indices) cols[col].trim() else ""
            val title = cell(titleCol)
            val artist = cell(artistCol)
            if (title.isBlank() && artist.isBlank()) continue
            val duration = if (durCol >= 0) parseDuration(cell(durCol)) else 0
            val candidate = Candidate(
                title = title.ifBlank { artist },
                artist = artist,
                durationSec = duration,
            )
            val playlistName = if (plCol >= 0) cell(plCol).trim() else ""
            if (playlistName.isNotBlank()) {
                playlists.getOrPut(playlistName) { mutableListOf() }.add(candidate)
            } else {
                likes.add(candidate)
            }
        }
        return ParsedExport(likes = likes, playlists = playlists.map { (name, tracks) -> Batch(name, tracks) })
    }

    /** Recursive JSON walk (same spirit as the PC client's parseAppleExportJSON). */
    fun parseJsonExport(text: String): ParsedExport {
        val root = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(text)
        }.getOrNull() ?: return ParsedExport(emptyList(), emptyList())

        val likes = mutableListOf<Candidate>()
        val playlists = LinkedHashMap<String, MutableList<Candidate>>()

        fun walk(node: kotlinx.serialization.json.JsonElement?, playlist: String) {
            when (node) {
                is kotlinx.serialization.json.JsonArray -> node.forEach { walk(it, playlist) }
                is JsonObject -> {
                    var pl = playlist
                    for (key in listOf("playlistName", "playlist", "playlist name", "name", "title")) {
                        val value = (node[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                        if (value != null && value.isNotBlank() && nodeHasTracks(node)) {
                            pl = value
                            break
                        }
                    }
                    // Container with a tracks/items array: keep its name, walk children into it.
                    for (key in listOf("tracks", "items", "songs")) {
                        val arr = node[key] as? kotlinx.serialization.json.JsonArray
                        if (arr != null && (node["name"] != null || node["title"] != null)) {
                            arr.forEach { walk(it, pl) }
                            return
                        }
                    }
                    val candidate = candidateFromJson(node)
                    if (candidate != null) {
                        if (pl.isNotBlank()) playlists.getOrPut(pl) { mutableListOf() }.add(candidate)
                        else likes.add(candidate)
                        return
                    }
                    node.values.forEach { walk(it, pl) }
                }
                else -> Unit
            }
        }

        walk(root, "")
        return ParsedExport(likes = likes, playlists = playlists.map { (name, tracks) -> Batch(name, tracks) })
    }

    // ------------------------------------------------------------------ internals

    private fun nodeHasTracks(node: JsonObject): Boolean =
        listOf("tracks", "items", "songs").any { node[it] is kotlinx.serialization.json.JsonArray }

    private fun candidateFromJson(node: JsonObject): Candidate? {
        val title = firstString(node, "title", "trackName", "name", "song", "track name", "song name").trim()
        val artist = firstString(node, "artistName", "artist", "artist_name", "artist name").trim()
        if (title.isBlank() || artist.isBlank()) return null
        val durationRaw = firstString(node, "durationInMillis", "duration", "duration_ms", "time", "trackDuration")
        val duration = when {
            durationRaw.isBlank() -> 0
            durationRaw.contains(':') -> parseDuration(durationRaw)
            else -> (durationRaw.toLongOrNull() ?: 0L).let { if (it > 1000) (it / 1000).toInt() else it.toInt() }
        }
        val cover = firstString(node, "artworkUrl100", "artwork", "cover", "image")
        return Candidate(
            title = title,
            artist = artist,
            durationSec = duration,
            cover = cover.replace("100x100", "600x600"),
        )
    }

    private fun firstString(node: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val value = (node[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    /** CSV row splitter with quoted-field support (`"a, b",c` → [a, b] [c]). */
    private fun splitCsvRow(row: String, delim: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val c = row[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < row.length && row[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delim && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }
}
