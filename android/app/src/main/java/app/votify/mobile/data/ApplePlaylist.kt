package app.votify.mobile.data

import java.text.Normalizer
import java.util.UUID

/** Import identity belongs to Apple, not to the first result of a video search. */
internal object ApplePlaylist {
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val accents = Regex("""\p{M}+""")
    private fun normalized(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD)
            .replace(accents, "")
            .replace(separators, " ")
            .trim()

    data class CatalogSource(
        val title: String,
        val artist: String,
        val videoIds: List<String> = emptyList(),
    )

    // Publisher-supplied recordings verified against the Apple catalog entries.
    private val verifiedSources = mapOf(
        "925700955" to CatalogSource("Dirty Cash (Money Talks) (Sold Out 7 Inch Mix)", "Adventures Of Stevie V", listOf("BlaWhtHmUw4")),
        "1807386689" to CatalogSource("Ход конем", "Комбинация", listOf("NFKTXuykXBI")),
        "1440771762" to CatalogSource("Adios", "Rammstein", listOf("rvwftBpqiiw")),
        "1674527613" to CatalogSource("Arlekino (Geoffrey Day Remix)", "Geoffplaysguitar", listOf("QWsTDB3gZ0A")),
        "1812961432" to CatalogSource("Something Going On (Kompa Gouyad Solo Slowed Down Edit)", "Kaysha", listOf("t86qjgFCanE")),
        "1804983370" to CatalogSource("Bimbo Doll", "Tila Tsoli", listOf("y49lmAED7cQ")),
        "1608460843" to CatalogSource("They Wanna Fuck", "Kim Petras", listOf("xCx0J1XyW6c")),
        "1500836583" to CatalogSource("Fly Me To the Moon (Yoko Takahashi Acid Bossa Version)", "Yoko Takahashi",
            listOf("7hPtMXyHFQw", "mXIvFcU8o8g")),
        "313807420" to CatalogSource("残酷な天使のテーゼ 2009VERSION", "Yoko Takahashi",
            listOf("wMW-5ZjMv1g", "1lgWcwaxZHQ")),
        "159294485" to CatalogSource("Dirty Diana", "Michael Jackson", listOf("yUi_S6YWjZw", "1R4pJc6vNn8")),
        "1824602992" to CatalogSource("Fuck My Computer", "Ninajirachi", listOf("HWl1Tu9oZmY")),
        // The original EP and its reissue use slightly different titles for the same radio edit.
        "1650927860" to CatalogSource("Caliente (Miss Kailly Radio Edit)", "Inna"),
    )

    fun verifiedSource(trackId: String): CatalogSource? {
        if (!trackId.startsWith("am_")) return null
        return verifiedSources[trackId.removePrefix("am_").substringBefore('_')]
    }

    private val remasterSuffix = Regex(
        """(?i)\s*(?:[\[(]|[-–—]\s*)(?:(?:19|20)\d{2}\s+)?remaster(?:ed)?(?:\s+version)?(?:\s+(?:19|20)\d{2})?[\])]?\s*$"""
    )

    private val radioEditRemix = Regex("""(?i)\bradio edit remix\b""")
    private val featuredCredits = Regex("""(?i)\s*[\[(](?:feat|ft)\.?\s+[^\])]+[\])]""")

    fun searchTitle(title: String): String = title.replace(remasterSuffix, "")
        .replace(featuredCredits, "")
        .replace(radioEditRemix, "Radio Edit")
        .trim()
        .ifBlank { title }

    // Use the most complete ordered list. Enrich it with data missing from JSON-LD.
    fun combine(primary: AppleParseResult?, secondary: AppleParseResult?): AppleParseResult? {
        if (primary == null) return secondary
        if (secondary == null) return primary
        val (base, extra) = if (primary.tracks.size >= secondary.tracks.size) primary to secondary else secondary to primary
        val byId = extra.tracks.filter { it.catalogId.isNotBlank() }.associateBy { it.catalogId }
        val byTitle = extra.tracks.groupBy { normalized(it.title) }
        val tracks = base.tracks.map { entry ->
            val match = byId[entry.catalogId] ?: byTitle[normalized(entry.title)]?.singleOrNull()?.takeIf {
                (it.catalogId.isBlank() || entry.catalogId.isBlank()) &&
                    (it.artist.isBlank() || entry.artist.isBlank() || normalized(it.artist) == normalized(entry.artist))
            } ?: return@map entry
            entry.copy(
                catalogId = entry.catalogId.ifBlank { match.catalogId },
                artist = entry.artist.ifBlank { match.artist },
                durationMs = entry.durationMs.takeIf { it > 0 } ?: match.durationMs,
                coverTemplate = entry.coverTemplate.ifBlank { match.coverTemplate },
            )
        }
        return AppleParseResult(
            primary.name.takeUnless { it.isBlank() || it == "Apple Music" } ?: secondary.name,
            primary.coverTemplate.ifBlank { secondary.coverTemplate },
            tracks,
        )
    }

    fun materialize(result: AppleParseResult): List<Track> {
        val occurrences = mutableMapOf<String, Int>()
        return result.tracks.map { item ->
            val identity = item.catalogId.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
                ?: UUID.nameUUIDFromBytes(listOf(item.artist, item.title, item.durationMs).joinToString("\u0000").toByteArray()).toString()
            val n = occurrences.getOrDefault(identity, 0) + 1
            occurrences[identity] = n
            Track(
                id = if (n == 1) "am_$identity" else "am_${identity}_$n",
                title = item.title,
                artist = item.artist.ifBlank { "Unknown" },
                duration = item.durationMs / 1000,
                cover = AppleMusicParser.expandArtworkUrl(item.coverTemplate.ifBlank { result.coverTemplate }),
            )
        }
    }

    fun sameLabel(a: String?, b: String): Boolean =
        !a.isNullOrBlank() && normalized(a) == normalized(b)

    fun match(title: String, artist: String, duration: Int, results: List<Track>): Track? =
        matches(title, artist, duration, results).firstOrNull()

    fun matches(
        title: String,
        artist: String,
        duration: Int,
        results: List<Track>,
        requireCloseDuration: Boolean = false,
    ): List<Track> {
        val original = normalized(title).ifBlank { return emptyList() }
        val name = normalized(searchTitle(title))
        val versions = listOf("remix", "slowed", "sped up", "nightcore", "karaoke", "instrumental", "live", "cover", "acoustic", "demo")
        val performer = normalized(artist.substringBefore(',').substringBefore(" & ")).removePrefix("the ").takeUnless { it == "unknown" }.orEmpty()
        return results.mapNotNull { hit ->
            val label = normalized(searchTitle(hit.title))
            val author = normalized(hit.artist)
            val delta = if (duration > 0 && hit.duration > 0) kotlin.math.abs(duration - hit.duration) else null
            val normalizedVersionLabel = original != name || normalized(hit.title) != label
            val strictDuration = requireCloseDuration || normalizedVersionLabel
            val tolerance = if (strictDuration) maxOf(5, duration / 20) else maxOf(30, duration / 5)
            if (strictDuration && duration > 0 && delta == null) return@mapNotNull null
            if (delta != null && delta > tolerance) return@mapNotNull null
            if (!" $label ".contains(" $name ")) return@mapNotNull null
            val sameArtist = performer.isNotBlank() && " $author $label ".contains(" $performer ")
            if (performer.isNotBlank() && !sameArtist) return@mapNotNull null
            if (versions.any { " $name ".contains(" $it ") != " $label ".contains(" $it ") }) return@mapNotNull null
            val score = (if (label == name) 40 else 0) + (if (sameArtist) 60 else 0) +
                (if (normalized(hit.title) == original) 15 else 0) - (delta ?: 10)
            hit to score
        }.sortedByDescending { it.second }.map { it.first }
    }
}
