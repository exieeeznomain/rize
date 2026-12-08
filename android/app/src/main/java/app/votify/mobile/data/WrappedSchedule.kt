package app.votify.mobile.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DoppelgangerMatch(
    val uid: String,
    val displayName: String,
    val handle: String,
    val matchPercent: Int,
    val sharedArtists: List<String>,
    val source: String,
)

/**
 * Controls the New Year release schedule for RIZE Wrapped and transforms a
 * [CloudStatsSnapshot] into the JSON schema consumed by `assets/wrapped_2026.html`.
 */
object WrappedSchedule {

    private val monthNames = listOf("Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек")

    /**
     * Returns true starting December 31 at 12:00 local time through January 10 at 23:59:59.
     */
    fun isNewYearWrappedActive(
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val dt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val month = dt.monthValue
        val day = dt.dayOfMonth
        val hour = dt.hour
        return (month == 12 && day == 31 && hour >= 12) || (month == 1 && day in 1..10)
    }

    /**
     * Resolves the Wrapped summary year: during January 1..10 it summarizes the year that just ended.
     */
    fun activeWrappedYear(
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int {
        val dt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        return if (dt.monthValue == 1) dt.year - 1 else dt.year
    }

    /**
     * Finds the closest real musical twin from public Firestore [ProfileInfo] entries.
     * Returns null when no other user has public artist stats with real overlap.
     */
    fun findRealDoppelganger(
        snapshot: CloudStatsSnapshot,
        candidates: List<ProfileInfo>,
    ): DoppelgangerMatch? {
        if (snapshot.artists.isEmpty()) return null
        val targetArtists = snapshot.artists.associate { it.name.trim().lowercase() to it.plays.toDouble() }
        val normA = sqrt(targetArtists.values.sumOf { it * it })
        if (normA <= 0.0) return null

        var bestCandidate: ProfileInfo? = null
        var bestScore = 0.0
        var bestShared = emptyList<String>()

        for (cand in candidates) {
            if (!cand.statsPublic) continue
            val pub = cand.publicStats ?: continue
            if (pub.topArtists.isEmpty()) continue

            val candArtists = pub.topArtists.associate { it.name.trim().lowercase() to it.plays.toDouble() }
            val normB = sqrt(candArtists.values.sumOf { it * it })
            if (normB <= 0.0) continue

            var dot = 0.0
            for ((name, playsA) in targetArtists) {
                val playsB = candArtists[name] ?: continue
                dot += playsA * playsB
            }
            if (dot <= 0.0) continue

            val sim = dot / (normA * normB)
            val shared = snapshot.artists
                .filter { candArtists.containsKey(it.name.trim().lowercase()) }
                .take(4)
                .map { it.name }

            if (sim > bestScore && shared.isNotEmpty()) {
                bestScore = sim
                bestCandidate = cand
                bestShared = shared
            }
        }

        val winner = bestCandidate ?: return null
        val matchPct = (50 + (bestScore * 49.0).roundToInt()).coerceIn(50, 99)
        return DoppelgangerMatch(
            uid = winner.uid,
            displayName = winner.name.ifBlank { winner.handle.ifBlank { "Слушатель RIZE" } },
            handle = winner.handle.ifBlank { "@${winner.uid.take(10)}" },
            matchPercent = matchPct,
            sharedArtists = bestShared,
            source = "firestore",
        )
    }

    fun buildWrappedJson(
        year: Int,
        displayName: String,
        snapshot: CloudStatsSnapshot,
        doppelganger: DoppelgangerMatch? = null,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val stats = snapshot.toListeningStats(
            favoritesCount = 0,
            playlistsCount = 0,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )

        val hours = List(24) { idx -> snapshot.hourlyPlays.getOrElse(idx) { 0 }.coerceAtLeast(0) }
        val hasHours = hours.any { it > 0 }
        val peakHour = if (hasHours) (hours.indices.maxByOrNull { hours[it] } ?: 0) else -1

        val totalMinutes = (snapshot.totalDurationSeconds / 60L).toInt().coerceAtLeast(0)
        val diversityScore = (snapshot.uniqueTrackCount / 25).coerceIn(0, 20)
        val listeningAge = (21 + diversityScore + (if (peakHour in 0..5) 2 else 0) - (if (snapshot.artists.size < 5) 2 else 0))
            .coerceIn(18, 44)

        val uniqueRatio = if (snapshot.totalPlays > 0) snapshot.uniqueTrackCount.toDouble() / snapshot.totalPlays else 0.0
        val clubName = when (peakHour) {
            in 0..5 -> "Полуночный эфир"
            in 6..11 -> "Утренний резонанс"
            in 12..17 -> "Дневной сигнал"
            in 18..23 -> "Вечерняя волна"
            else -> "Личный эфир"
        }
        val role = when {
            snapshot.totalPlays == 0 -> "Старт коллекции"
            uniqueRatio >= 0.65 -> "Первооткрыватель"
            uniqueRatio <= 0.25 && snapshot.totalPlays >= 10 -> "Лоялист"
            snapshot.artists.size >= 20 -> "Куратор миксов"
            else -> "Коллекционер"
        }

        val topTracks = snapshot.tracks.take(5)
        val topArtists = snapshot.artists.take(5)

        val root = buildJsonObject {
            put("year", year)
            put("displayName", displayName.ifBlank { "RIZE USER" })
            put("sourceLabel", "REAL")
            put("summary", buildJsonObject {
                put("totalMinutes", totalMinutes)
                put("totalPlays", snapshot.totalPlays)
                put("uniqueTracks", stats.uniqueTracks)
                put("uniqueArtists", snapshot.artists.size)
                put("activeDays", stats.activeDays)
                put("streakDays", stats.streakDays)
            })
            put("topTracks", buildJsonArray {
                topTracks.forEach { t ->
                    addJsonObject {
                        put("id", t.id)
                        put("title", t.title)
                        put("artist", t.artist)
                        put("cover", t.cover)
                        put("plays", t.plays)
                    }
                }
            })
            put("topArtists", buildJsonArray {
                topArtists.forEach { a ->
                    addJsonObject {
                        put("name", a.name)
                        put("plays", a.plays)
                        put("cover", a.cover)
                    }
                }
            })
            put("artistRace", buildArtistRaceArray(year, snapshot))
            put("hourlyPlays", buildJsonArray {
                hours.forEach { h -> add(h) }
            })
            put("peakHour", peakHour)
            put("listeningAge", listeningAge)
            put("club", buildJsonObject {
                put("name", clubName)
                put("role", role)
                put("peakHour", peakHour)
            })
            put("seasons", buildSeasonsArray(year, snapshot))
            if (doppelganger != null) {
                put("doppelganger", buildJsonObject {
                    put("uid", doppelganger.uid)
                    put("displayName", doppelganger.displayName)
                    put("handle", doppelganger.handle)
                    put("matchPercent", doppelganger.matchPercent)
                    put("sharedArtists", buildJsonArray {
                        doppelganger.sharedArtists.forEach { add(it) }
                    })
                    put("source", doppelganger.source)
                })
            } else {
                put("doppelganger", JsonNull)
            }
        }
        return root.toString()
    }

    private fun buildArtistRaceArray(year: Int, snapshot: CloudStatsSnapshot): JsonArray {
        val topArtists = snapshot.artists.take(5)
        if (topArtists.isEmpty()) return buildJsonArray { }

        val monthly = snapshot.monthlyArtistPlays
        val hasMonthlyData = (1..12).any { m ->
            val key = "%04d-%02d".format(year, m)
            !monthly[key].isNullOrEmpty()
        }
        if (!hasMonthlyData) return buildJsonArray { }

        val cumulative = LinkedHashMap<String, Int>(topArtists.size)
        topArtists.forEach { cumulative[it.name] = 0 }

        return buildJsonArray {
            for (m in 1..12) {
                val key = "%04d-%02d".format(year, m)
                val bucket = monthly[key].orEmpty()
                topArtists.forEach { artist ->
                    val delta = bucket.entries.firstOrNull { it.key.equals(artist.name, ignoreCase = true) }?.value ?: 0
                    cumulative[artist.name] = (cumulative[artist.name] ?: 0) + delta
                }
                addJsonObject {
                    put("monthLabel", monthNames[m - 1])
                    put("standings", buildJsonArray {
                        cumulative.entries.sortedByDescending { it.value }.forEach { (name, plays) ->
                            addJsonObject {
                                put("name", name)
                                put("plays", plays)
                            }
                        }
                    })
                }
            }
        }
    }

    private fun buildSeasonsArray(year: Int, snapshot: CloudStatsSnapshot): JsonArray {
        val spec = listOf(
            Triple("winter", "Зима", listOf("12", "01", "02")),
            Triple("spring", "Весна", listOf("03", "04", "05")),
            Triple("summer", "Лето", listOf("06", "07", "08")),
            Triple("autumn", "Осень", listOf("09", "10", "11")),
        )
        val monthly = snapshot.monthlyArtistPlays

        return buildJsonArray {
            spec.forEach { (id, name, months) ->
                val totals = linkedMapOf<String, Int>()
                var sumPlays = 0
                months.forEach { mm ->
                    monthly["%04d-%s".format(year, mm)]?.forEach { (artist, plays) ->
                        sumPlays += plays
                        totals[artist] = (totals[artist] ?: 0) + plays
                    }
                }
                val topArtist = totals.maxByOrNull { it.value }?.key ?: "Нет прослушиваний"
                addJsonObject {
                    put("id", id)
                    put("name", name)
                    put("plays", sumPlays)
                    put("topArtist", topArtist)
                }
            }
        }
    }
}
