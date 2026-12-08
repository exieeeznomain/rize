package app.votify.mobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

@Serializable
data class ArtistStat(
    val name: String,
    val plays: Int,
    val cover: String = "",
)

@Serializable
data class GenreStat(
    val name: String,
    val share: Int, // 0..100 %
)

@Serializable
data class TopTrackStat(
    val id: String,
    val title: String,
    val artist: String,
    val cover: String = "",
    val duration: Int = 0,
    val plays: Int = 0,
)

@Serializable
data class ListeningStats(
    val totalPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val totalDurationSeconds: Long = 0L,
    val favoritesCount: Int = 0,
    val playlistsCount: Int = 0,
    val activeDays: Int = 0,
    val streakDays: Int = 0,
    val topGenres: List<GenreStat> = emptyList(),
    val topArtists: List<ArtistStat> = emptyList(),
    val topTrack: TopTrackStat? = null,
) {
    fun toPublicJson(): String = statsJson.encodeToString(serializer(), this)

    companion object {
        private val statsJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromPublicJson(raw: String): ListeningStats? {
            val clean = raw.trim()
            if (clean.isBlank() || !clean.startsWith("{")) return null
            return runCatching { statsJson.decodeFromString(serializer(), clean) }.getOrNull()
        }
    }
}

@Serializable
data class CloudStatsSnapshot(
    val totalPlays: Int = 0,
    val totalDurationSeconds: Long = 0L,
    val uniqueTrackIds: List<String> = emptyList(),
    val uniqueTrackCount: Int = 0,
    val activeEpochDays: List<Long> = emptyList(),
    val artists: List<ArtistStat> = emptyList(),
    val tracks: List<TopTrackStat> = emptyList(),
    val hourlyPlays: List<Int> = List(24) { 0 },
    val monthlyArtistPlays: Map<String, Map<String, Int>> = emptyMap(),
) {
    fun recordPlay(
        track: Track,
        playedAtMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CloudStatsSnapshot {
        val addDuration = if (track.duration > 0) track.duration.toLong() else 180L
        val cleanId = track.id.trim()
        val nextUniqueIds = if (cleanId.isNotBlank()) {
            (uniqueTrackIds + cleanId).distinct().takeLast(1000)
        } else {
            uniqueTrackIds
        }
        val nextUniqueCount = maxOf(uniqueTrackCount, nextUniqueIds.size)

        val zoned = Instant.ofEpochMilli(playedAtMillis).atZone(zoneId)
        val epochDay = zoned.toLocalDate().toEpochDay()
        val nextDays = (activeEpochDays + epochDay).distinct().sortedDescending().take(730)

        val nextHourly = MutableList(24) { idx -> hourlyPlays.getOrElse(idx) { 0 }.coerceAtLeast(0) }
        val hour = zoned.hour
        if (hour in 0..23) {
            nextHourly[hour] = nextHourly[hour] + 1
        }

        val rawArtist = track.artist.trim()
        val validArtist = rawArtist.isNotBlank() &&
            !rawArtist.equals("Unknown", ignoreCase = true) &&
            !rawArtist.equals("Неизвестный исполнитель", ignoreCase = true)

        val nextArtists = if (validArtist) {
            val map = linkedMapOf<String, ArtistStat>()
            artists.forEach { a -> map[a.name.trim().lowercase()] = a }
            val key = rawArtist.lowercase()
            val prev = map[key]
            map[key] = ArtistStat(
                name = prev?.name ?: rawArtist,
                plays = (prev?.plays ?: 0) + 1,
                cover = track.cover.ifBlank { prev?.cover.orEmpty() },
            )
            map.values.sortedByDescending { it.plays }.take(60)
        } else {
            artists
        }

        val nextMonthly = if (validArtist) {
            val monthKey = "%04d-%02d".format(zoned.year, zoned.monthValue)
            val mutableMonths = monthlyArtistPlays.toMutableMap()
            val currentBucket = (mutableMonths[monthKey] ?: emptyMap()).toMutableMap()
            val existingArtistKey = currentBucket.keys.firstOrNull { it.equals(rawArtist, ignoreCase = true) }
            val canonName = existingArtistKey ?: rawArtist
            currentBucket[canonName] = (currentBucket[canonName] ?: 0) + 1
            mutableMonths[monthKey] = currentBucket.entries
                .sortedByDescending { it.value }
                .take(25)
                .associate { it.key to it.value }
            val keepKeys = mutableMonths.keys.sorted().takeLast(24)
            keepKeys.associateWith { mutableMonths[it].orEmpty() }
        } else {
            monthlyArtistPlays
        }

        val nextTracks = if (cleanId.isNotBlank() && track.title.isNotBlank()) {
            val map = linkedMapOf<String, TopTrackStat>()
            tracks.forEach { t -> map[t.id] = t }
            val prev = map[cleanId]
            map[cleanId] = TopTrackStat(
                id = cleanId,
                title = track.title.ifBlank { prev?.title.orEmpty() },
                artist = rawArtist.ifBlank { prev?.artist.orEmpty() },
                cover = track.cover.ifBlank { prev?.cover.orEmpty() },
                duration = if (track.duration > 0) track.duration else (prev?.duration ?: 0),
                plays = (prev?.plays ?: 0) + 1,
            )
            map.values.sortedByDescending { it.plays }.take(60)
        } else {
            tracks
        }

        return copy(
            totalPlays = totalPlays + 1,
            totalDurationSeconds = totalDurationSeconds + addDuration,
            uniqueTrackIds = nextUniqueIds,
            uniqueTrackCount = nextUniqueCount,
            activeEpochDays = nextDays,
            artists = nextArtists,
            tracks = nextTracks,
            hourlyPlays = nextHourly,
            monthlyArtistPlays = nextMonthly,
        )
    }

    fun mergeWith(other: CloudStatsSnapshot): CloudStatsSnapshot {
        val mergedIds = (uniqueTrackIds + other.uniqueTrackIds).distinct().takeLast(1000)
        val mergedDays = (activeEpochDays + other.activeEpochDays).distinct().sortedDescending().take(730)

        val artistMap = linkedMapOf<String, ArtistStat>()
        for (a in (artists + other.artists)) {
            val key = a.name.trim().lowercase()
            if (key.isBlank()) continue
            val prev = artistMap[key]
            if (prev == null) {
                artistMap[key] = a
            } else {
                artistMap[key] = ArtistStat(
                    name = if (prev.name.isNotBlank()) prev.name else a.name,
                    plays = maxOf(prev.plays, a.plays),
                    cover = prev.cover.ifBlank { a.cover },
                )
            }
        }

        val trackMap = linkedMapOf<String, TopTrackStat>()
        for (t in (tracks + other.tracks)) {
            if (t.id.isBlank()) continue
            val prev = trackMap[t.id]
            if (prev == null) {
                trackMap[t.id] = t
            } else {
                trackMap[t.id] = TopTrackStat(
                    id = t.id,
                    title = prev.title.ifBlank { t.title },
                    artist = prev.artist.ifBlank { t.artist },
                    cover = prev.cover.ifBlank { t.cover },
                    duration = if (prev.duration > 0) prev.duration else t.duration,
                    plays = maxOf(prev.plays, t.plays),
                )
            }
        }

        val mergedHourly = List(24) { idx ->
            maxOf(
                hourlyPlays.getOrElse(idx) { 0 }.coerceAtLeast(0),
                other.hourlyPlays.getOrElse(idx) { 0 }.coerceAtLeast(0),
            )
        }

        val allMonths = (monthlyArtistPlays.keys + other.monthlyArtistPlays.keys)
            .distinct()
            .sorted()
            .takeLast(24)
        val mergedMonthly = allMonths.associateWith { month ->
            val combined = linkedMapOf<String, Pair<String, Int>>()
            val entries = (monthlyArtistPlays[month].orEmpty().entries + other.monthlyArtistPlays[month].orEmpty().entries)
            for ((name, plays) in entries) {
                val clean = name.trim()
                val key = clean.lowercase()
                if (key.isBlank() || plays <= 0) continue
                val prev = combined[key]
                combined[key] = if (prev == null) {
                    clean to plays
                } else {
                    (prev.first.ifBlank { clean }) to maxOf(prev.second, plays)
                }
            }
            combined.values
                .sortedByDescending { it.second }
                .take(25)
                .associate { it.first to it.second }
        }

        return CloudStatsSnapshot(
            totalPlays = maxOf(totalPlays, other.totalPlays),
            totalDurationSeconds = maxOf(totalDurationSeconds, other.totalDurationSeconds),
            uniqueTrackIds = mergedIds,
            uniqueTrackCount = maxOf(uniqueTrackCount, other.uniqueTrackCount, mergedIds.size),
            activeEpochDays = mergedDays,
            artists = artistMap.values.sortedByDescending { it.plays }.take(60),
            tracks = trackMap.values.sortedByDescending { it.plays }.take(60),
            hourlyPlays = mergedHourly,
            monthlyArtistPlays = mergedMonthly,
        )
    }

    fun toListeningStats(
        favoritesCount: Int,
        playlistsCount: Int,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ListeningStats {
        val distinctDays = activeEpochDays.distinct().sortedDescending()
        val streak = if (distinctDays.isEmpty()) {
            0
        } else {
            val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
            val latest = distinctDays.first()
            if (latest < today - 1L) {
                0
            } else {
                var count = 1
                var expected = latest - 1L
                for (i in 1 until distinctDays.size) {
                    if (distinctDays[i] == expected) {
                        count++
                        expected--
                    } else {
                        break
                    }
                }
                count
            }
        }
        return ListeningStats(
            totalPlays = totalPlays,
            uniqueTracks = maxOf(uniqueTrackCount, uniqueTrackIds.size),
            totalDurationSeconds = totalDurationSeconds,
            favoritesCount = favoritesCount,
            playlistsCount = playlistsCount,
            activeDays = distinctDays.size,
            streakDays = streak,
            topGenres = emptyList(),
            topArtists = artists.take(5),
            topTrack = tracks.firstOrNull(),
        )
    }

    fun toJson(): String = snapJson.encodeToString(serializer(), this)

    companion object {
        private val snapJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromJson(raw: String): CloudStatsSnapshot? {
            val clean = raw.trim()
            if (clean.isBlank() || !clean.startsWith("{")) return null
            return runCatching { snapJson.decodeFromString(serializer(), clean) }.getOrNull()
        }
    }
}

/**
 * Pure calculation & formatting utilities for user listening statistics.
 */
object ListeningStatsCalculator {

    /**
     * Formats total listening time in seconds into a compact human-readable Russian string.
     * Examples: "0 мин", "< 1 мин", "42 мин", "3 ч", "12 ч 18 мин".
     */
    fun formatDuration(totalSeconds: Long): String {
        if (totalSeconds <= 0L) return "0 мин"
        if (totalSeconds < 60L) return "< 1 мин"
        val totalMinutes = totalSeconds / 60L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours == 0L -> "$minutes мин"
            minutes == 0L -> "$hours ч"
            else -> "$hours ч $minutes мин"
        }
    }

    /**
     * Computes (streakDays, activeDays) from a list of epoch-millisecond play timestamps.
     * Streak counts consecutive calendar days ending today or yesterday.
     */
    fun computeStreakAndActiveDays(
        playedAtMillis: List<Long>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Pair<Int, Int> {
        if (playedAtMillis.isEmpty()) return 0 to 0
        val distinctDays = playedAtMillis
            .asSequence()
            .filter { it > 0L }
            .map { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate().toEpochDay() }
            .distinct()
            .sortedDescending()
            .toList()
        if (distinctDays.isEmpty()) return 0 to 0

        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()
        val latest = distinctDays.first()
        val streak = if (latest < today - 1L) {
            0
        } else {
            var count = 1
            var expected = latest - 1L
            for (i in 1 until distinctDays.size) {
                if (distinctDays[i] == expected) {
                    count++
                    expected--
                } else {
                    break
                }
            }
            count
        }
        return streak to distinctDays.size
    }

    private val genreRules: List<Pair<String, List<String>>> = listOf(
        "Хип-хоп и рэп" to listOf(
            "kanye", "ye", "travis scott", "playboi carti", "kendrick", "drake", "future",
            "metro boomin", "21 savage", "eminem", "lil uzi", "lil peep", "xxxtentacion",
            "juice wrld", "tyler, the creator", "a\$ap", "asap", "yeat", "don toliver",
            "gunna", "lil baby", "post malone", "morgenshtern", "скриптонит", "oxxxymiron",
            "kizaru", "big baby tape", "friendly thug", "alblak", "og buda", "mayot",
            "pharaoh", "boulevard depo", "saluki", "lizer", "face", "markul", "miyagi",
            "эндшпиль", "andy panda", "basta", "баста", "гуф", "guf", "feduk", "t-fest",
            "obladaet", "soda luv", "bushido zho", "toxi\$", "icegergert", "macan", "rap",
            "hip-hop", "trap", "drill", "freestyle",
        ),
        "Фонк и электроника" to listOf(
            "phonk", "kordhell", "playaphonk", "ghostface playa", "dvrst", "interworld",
            "kslv", "sxmpra", "freddie dredd", "daft punk", "skrillex", "fred again",
            "calvin harris", "david guetta", "martin garrix", "avicii", "alan walker",
            "marshmello", "deadmau5", "aphex twin", "crystal castles", "pastel ghost",
            "sidewalks and skeletons", "mareux", "mr.kitty", "gesaffelstein", "kavinsky",
            "flume", "odesza", "illenium", "sub focus", "pendulum", "prodigy", "drum",
            "dnb", "edm", "techno", "house", "synthwave", "remix", "sped up", "slowed",
        ),
        "Поп" to listOf(
            "the weeknd", "weeknd", "taylor swift", "billie eilish", "dua lipa", "ariana grande",
            "sabrina carpenter", "olivia rodrigo", "lana del rey", "doja cat", "sza",
            "harry styles", "ed sheeran", "justin bieber", "lady gaga", "rihanna", "beyonce",
            "katy perry", "bruno mars", "charli xcx", "troye sivan", "miley cyrus", "adele",
            "sia", "zivert", "anna asti", "инстасамка", "instasamka", "jony", "mot", "мот",
            "егор крид", "клава кока", "мари краймбрери", "руки вверх", "лобода", "полина гагарина",
            "ваня дмитриенко", "дора", "dora", "мейби бэйби", "dead blonde", "pop",
        ),
        "Рок и альтернатива" to listOf(
            "linkin park", "nirvana", "radiohead", "arctic monkeys", "the neighbourhood",
            "neighbourhood", "chase atlantic", "deftones", "system of a down", "metallica",
            "rammstein", "slipknot", "bring me the horizon", "bmth", "muse", "coldplay",
            "imagine dragons", "twenty one pilots", "green day", "red hot chili peppers",
            "queen", "ac/dc", "pink floyd", "gorillaz", "tame impala", "cigarettes after sex",
            "the smiths", "the cure", "joy division", "кино", "цой", "король и шут", "киш",
            "земфира", "мумий тролль", "би-2", "сплин", "ддт", "ария", "нервы", "пошлая молли",
            "три дня дождя", "монеточка", "лсп", "валентин стрыкало", "молчат дома", "molchat doma",
            "буерак", "ssshhhiiittt", "rock", "metal", "punk", "alt",
        ),
        "R&B и соул" to listOf(
            "frank ocean", "daniel caesar", "brent faiyaz", "giveon", "summer walker",
            "steve lacy", "kali uchis", "bryson tiller", "partynextdoor", "khalid",
            "h.e.r.", "alicia keys", "usher", "chris brown", "john legend", "r&b", "soul",
        ),
        "Инди и лоу-фай" to listOf(
            "mac demarco", "clairo", "beabadoobee", "laufey", "mitski", "phoebe bridgers",
            "tv girl", "alex g", "d4vd", "joji", "keshi", "boywithuke", "beach house",
            "men i trust", "lofi", "lo-fi", "chill", "ambient", "indie", "acoustic", "piano",
        ),
        "K-Pop" to listOf(
            "bts", "blackpink", "stray kids", "newjeans", "twice", "exo", "seventeen",
            "aespa", "le sserafim", "ive", "txt", "enhypen", "jung kook", "jimin", "lisa",
            "jennie", "k-pop", "kpop",
        ),
    )

    /**
     * Infers top listening genres weighted by artist play counts (and recent track titles).
     * Returns up to 4 genres with percentage shares summing to 100.
     */
    fun inferFavoriteGenres(
        artists: List<ArtistStat>,
        recentTitles: List<String> = emptyList(),
        maxGenres: Int = 4,
    ): List<GenreStat> {
        if (artists.isEmpty() && recentTitles.isEmpty()) return emptyList()

        val scores = linkedMapOf<String, Int>()

        for (artist in artists) {
            val lower = artist.name.lowercase()
            val weight = artist.plays.coerceAtLeast(1)
            var matched = false
            for ((genre, keywords) in genreRules) {
                if (keywords.any { kw -> lower.contains(kw) }) {
                    scores[genre] = (scores[genre] ?: 0) + weight * 2
                    matched = true
                    break
                }
            }
            if (!matched) {
                // Light Cyrillic vs Latin fallback so unknown artists still contribute cleanly
                val hasCyrillic = lower.any { it in 'а'..'я' || it == 'ё' }
                val fallbackGenre = if (hasCyrillic) "Русская музыка" else "Зарубежная музыка"
                scores[fallbackGenre] = (scores[fallbackGenre] ?: 0) + weight
            }
        }

        for (title in recentTitles) {
            val lower = title.lowercase()
            for ((genre, keywords) in genreRules) {
                if (keywords.any { kw -> kw.length >= 4 && lower.contains(kw) }) {
                    scores[genre] = (scores[genre] ?: 0) + 1
                    break
                }
            }
        }

        val top = scores.entries
            .sortedByDescending { it.value }
            .take(maxGenres)
        val total = top.sumOf { it.value }.coerceAtLeast(1)

        val rawShares = top.map { (name, value) ->
            name to ((value.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceAtLeast(1)
        }.toMutableList()

        // Normalize rounding drift so shares sum to 100
        if (rawShares.isNotEmpty()) {
            val sum = rawShares.sumOf { it.second }
            val diff = 100 - sum
            if (diff != 0) {
                rawShares[0] = rawShares[0].first to (rawShares[0].second + diff).coerceAtLeast(1)
            }
        }

        return rawShares.map { (name, share) -> GenreStat(name = name, share = share) }
    }
}
