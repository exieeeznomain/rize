package app.votify.mobile

import app.votify.mobile.data.ArtistStat
import app.votify.mobile.data.CloudStatsSnapshot
import app.votify.mobile.data.CustomPrefs
import app.votify.mobile.data.GenreStat
import app.votify.mobile.data.ListeningStats
import app.votify.mobile.data.ListeningStatsCalculator
import app.votify.mobile.data.TopTrackStat
import app.votify.mobile.data.Track
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.data.toJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ListeningStatsTest {

    @Test
    fun formatDurationHandlesAllRanges() {
        assertEquals("0 мин", ListeningStatsCalculator.formatDuration(0))
        assertEquals("0 мин", ListeningStatsCalculator.formatDuration(-50))
        assertEquals("< 1 мин", ListeningStatsCalculator.formatDuration(45))
        assertEquals("1 мин", ListeningStatsCalculator.formatDuration(60))
        assertEquals("42 мин", ListeningStatsCalculator.formatDuration(42 * 60L + 15L))
        assertEquals("2 ч", ListeningStatsCalculator.formatDuration(2 * 3600L))
        assertEquals("12 ч 34 мин", ListeningStatsCalculator.formatDuration(12 * 3600L + 34 * 60L))
    }

    @Test
    fun computeStreakAndActiveDaysCountsConsecutiveDays() {
        val zone = ZoneOffset.UTC
        fun dayMs(daysAgo: Long): Long =
            LocalDate.of(2026, 6, 15).minusDays(daysAgo)
                .atTime(14, 0)
                .toInstant(zone)
                .toEpochMilli()

        val now = dayMs(0)
        // Played today, yesterday, 2 days ago, then gap, then 5 days ago
        val timestamps = listOf(dayMs(0), dayMs(0) + 1000L, dayMs(1), dayMs(2), dayMs(5))
        val (streak, activeDays) = ListeningStatsCalculator.computeStreakAndActiveDays(timestamps, now, zone)
        assertEquals(3, streak)
        assertEquals(4, activeDays)

        // Broken streak (latest play was 3 days ago)
        val (brokenStreak, brokenDays) = ListeningStatsCalculator.computeStreakAndActiveDays(listOf(dayMs(3), dayMs(4)), now, zone)
        assertEquals(0, brokenStreak)
        assertEquals(2, brokenDays)
    }

    @Test
    fun inferFavoriteGenresWeightsPlaysAndNormalizesSharesTo100() {
        val artists = listOf(
            ArtistStat("Playboi Carti", plays = 12),
            ArtistStat("Travis Scott", plays = 8),
            ArtistStat("The Weeknd", plays = 6),
            ArtistStat("DVRST", plays = 4),
        )
        val genres = ListeningStatsCalculator.inferFavoriteGenres(artists)
        assertTrue(genres.isNotEmpty())
        assertEquals("Хип-хоп и рэп", genres.first().name)
        assertEquals(100, genres.sumOf { it.share })
    }

    @Test
    fun listeningStatsPublicJsonRoundTrip() {
        val original = ListeningStats(
            totalPlays = 148,
            uniqueTracks = 62,
            totalDurationSeconds = 27_900L,
            favoritesCount = 31,
            playlistsCount = 4,
            activeDays = 19,
            streakDays = 5,
            topGenres = listOf(GenreStat("Хип-хоп и рэп", 60), GenreStat("Поп", 40)),
            topArtists = listOf(ArtistStat("Kanye West", 22, "https://example.com/a.jpg")),
            topTrack = TopTrackStat("t1", "Runaway", "Kanye West", "https://example.com/c.jpg", 548, 11),
        )
        val encoded = original.toPublicJson()
        val decoded = ListeningStats.fromPublicJson(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
        assertNull(ListeningStats.fromPublicJson(""))
        assertNull(ListeningStats.fromPublicJson("not-json"))
    }

    @Test
    fun customPrefsStatsPublicDefaultsPrivateAndRoundTrips() {
        val def = CustomPrefs()
        assertFalse(def.statsPublic)
        val updated = def.copy(statsPublic = true)
        val parsed = parseCustomPrefs(updated.toJson())
        assertTrue(parsed.statsPublic)
    }

    @Test
    fun cloudStatsSnapshotRecordsAndMergesAcrossDevices() {
        val zone = ZoneOffset.UTC
        val day1 = LocalDate.of(2026, 6, 14).atTime(12, 0).toInstant(zone).toEpochMilli()
        val day2 = LocalDate.of(2026, 6, 15).atTime(12, 0).toInstant(zone).toEpochMilli()

        val track1 = Track(id = "t1", title = "Starboy", artist = "The Weeknd", cover = "c1", duration = 230)
        val track2 = Track(id = "t2", title = "After Hours", artist = "The Weeknd", cover = "c2", duration = 360)

        var deviceA = CloudStatsSnapshot()
        deviceA = deviceA.recordPlay(track1, day1, zone)
        deviceA = deviceA.recordPlay(track1, day2, zone)

        var deviceB = CloudStatsSnapshot()
        deviceB = deviceB.recordPlay(track2, day2, zone)
        deviceB = deviceB.recordPlay(track2, day2 + 1000L, zone)

        val merged = deviceA.mergeWith(deviceB)
        assertEquals(2, merged.totalPlays)
        assertEquals(720L, merged.totalDurationSeconds)
        assertEquals(2, merged.uniqueTrackCount)
        assertEquals(2, merged.activeEpochDays.size)
        assertEquals("The Weeknd", merged.artists.first().name)
        assertEquals(2, merged.artists.first().plays)
        assertEquals(2, merged.tracks.size)

        val roundTrip = CloudStatsSnapshot.fromJson(merged.toJson())
        assertEquals(merged, roundTrip)
        assertEquals(24, merged.hourlyPlays.size)
        assertEquals(2, merged.hourlyPlays[12])
        assertEquals(2, merged.monthlyArtistPlays["2026-06"]?.get("The Weeknd"))

        val stats = merged.toListeningStats(favoritesCount = 5, playlistsCount = 2, nowMillis = day2, zoneId = zone)
        assertEquals(2, stats.streakDays)
        assertEquals(2, stats.activeDays)
        assertEquals(5, stats.favoritesCount)
        assertEquals(2, stats.playlistsCount)
    }
}
