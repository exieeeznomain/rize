package app.votify.mobile

import app.votify.mobile.data.ArtistStat
import app.votify.mobile.data.CloudStatsSnapshot
import app.votify.mobile.data.ListeningStats
import app.votify.mobile.data.ProfileInfo
import app.votify.mobile.data.Track
import app.votify.mobile.data.WrappedSchedule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class WrappedScheduleTest {

    private fun ms(year: Int, month: Int, day: Int, hour: Int, min: Int): Long =
        LocalDateTime.of(year, month, day, hour, min).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun newYearWrappedWindowOpensAtNoonDec31ThroughJan10() {
        val zone = ZoneOffset.UTC
        assertFalse(WrappedSchedule.isNewYearWrappedActive(ms(2026, 12, 3, 19, 0), zone))
        assertFalse(WrappedSchedule.isNewYearWrappedActive(ms(2026, 12, 31, 11, 59), zone))
        assertTrue(WrappedSchedule.isNewYearWrappedActive(ms(2026, 12, 31, 12, 0), zone))
        assertTrue(WrappedSchedule.isNewYearWrappedActive(ms(2026, 12, 31, 23, 59), zone))
        assertTrue(WrappedSchedule.isNewYearWrappedActive(ms(2027, 1, 1, 0, 10), zone))
        assertTrue(WrappedSchedule.isNewYearWrappedActive(ms(2027, 1, 10, 23, 59), zone))
        assertFalse(WrappedSchedule.isNewYearWrappedActive(ms(2027, 1, 11, 0, 0), zone))

        assertEquals(2026, WrappedSchedule.activeWrappedYear(ms(2026, 12, 31, 12, 0), zone))
        assertEquals(2026, WrappedSchedule.activeWrappedYear(ms(2027, 1, 2, 15, 0), zone))
    }

    @Test
    fun buildWrappedJsonIncludesTracksArtistsRaceAndDoppelganger() {
        val zone = ZoneOffset.UTC
        val t1 = Track(id = "t1", title = "Midnight Signal", artist = "Saluki", cover = "https://img/1.jpg", duration = 210)
        var snap = CloudStatsSnapshot()
        snap = snap.recordPlay(t1, ms(2026, 6, 15, 22, 30), zone)
        snap = snap.recordPlay(t1, ms(2026, 11, 20, 22, 45), zone)

        val raw = WrappedSchedule.buildWrappedJson(
            year = 2026,
            displayName = "Exieeez",
            snapshot = snap,
            nowMillis = ms(2026, 12, 31, 13, 0),
            zoneId = zone,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals(2026, obj["year"]?.jsonPrimitive?.int)
        assertEquals("Exieeez", obj["displayName"]?.jsonPrimitive?.content)
        val summary = obj["summary"]!!.jsonObject
        assertEquals(2, summary["totalPlays"]?.jsonPrimitive?.int)
        assertEquals(7, summary["totalMinutes"]?.jsonPrimitive?.int)
        assertEquals(22, obj["peakHour"]?.jsonPrimitive?.int)
        assertEquals("Вечерняя волна", obj["club"]!!.jsonObject["name"]?.jsonPrimitive?.content)
        assertEquals(12, obj["artistRace"]!!.jsonArray.size)
        val firstTrack = obj["topTracks"]!!.jsonArray[0].jsonObject
        assertEquals("Midnight Signal", firstTrack["title"]?.jsonPrimitive?.content)
        assertEquals("https://img/1.jpg", firstTrack["cover"]?.jsonPrimitive?.content)
        assertEquals(4, obj["seasons"]!!.jsonArray.size)
        assertTrue(obj["doppelganger"].toString() == "null")
    }

    @Test
    fun findRealDoppelgangerMatchesOnlyPublicProfilesWithRealOverlap() {
        val snap = CloudStatsSnapshot(
            artists = listOf(ArtistStat("Saluki", 20), ArtistStat("Kavinsky", 10)),
        )
        val privateCand = ProfileInfo(
            uid = "u_priv",
            name = "Private",
            handle = "@priv",
            statsPublic = false,
            publicStats = ListeningStats(topArtists = listOf(ArtistStat("Saluki", 50))),
        )
        val noOverlapCand = ProfileInfo(
            uid = "u_other",
            name = "Other",
            handle = "@other",
            statsPublic = true,
            publicStats = ListeningStats(topArtists = listOf(ArtistStat("Mozart", 50))),
        )
        val realTwin = ProfileInfo(
            uid = "u_twin",
            name = "Marina",
            handle = "@marina",
            statsPublic = true,
            publicStats = ListeningStats(topArtists = listOf(ArtistStat("Saluki", 30), ArtistStat("Kavinsky", 12))),
        )

        assertEquals(null, WrappedSchedule.findRealDoppelganger(snap, listOf(privateCand, noOverlapCand)))
        val match = WrappedSchedule.findRealDoppelganger(snap, listOf(privateCand, noOverlapCand, realTwin))
        assertTrue(match != null)
        assertEquals("u_twin", match!!.uid)
        assertEquals("@marina", match.handle)
        assertTrue(match.matchPercent in 80..99)
        assertTrue(match.sharedArtists.contains("Saluki"))
    }
}
