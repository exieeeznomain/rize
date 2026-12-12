package app.votify.mobile

import app.votify.mobile.data.TrackListParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackListParserTest {

    // ------------------------------------------------------------------ plain lines

    @Test
    fun plainLinesSplitArtistAndTitle() {
        val tracks = TrackListParser.parsePlainLines(
            """
            Deftones — Change
            Кино - Группа крови
            Rat Boy – One in a Million
            """
        )
        assertEquals(3, tracks.size)
        assertEquals("Deftones", tracks[0].artist)
        assertEquals("Change", tracks[0].title)
        assertEquals("Кино", tracks[1].artist)
        assertEquals("Группа крови", tracks[1].title)
        assertEquals("Rat Boy", tracks[2].artist)
        assertEquals("One in a Million", tracks[2].title)
    }

    @Test
    fun plainLinesStripNumberingAndDurations() {
        val tracks = TrackListParser.parsePlainLines(
            """
            1. Radiohead — Weird Fishes (5:12)
            02) Burial — Archangel
            3 Daft Punk — Around the World
            """
        )
        assertEquals(3, tracks.size)
        assertEquals("Radiohead", tracks[0].artist)
        assertEquals("Weird Fishes", tracks[0].title)
        assertEquals(312, tracks[0].durationSec)
        assertEquals("Burial", tracks[1].artist)
        assertEquals("Archangel", tracks[1].title)
        // "3 Daft Punk — ..." has no "N." decoration: the 3 is part of the artist text.
        assertEquals("3 Daft Punk", tracks[2].artist)
    }

    @Test
    fun plainLinesSkipUrlsAndBlanks() {
        val tracks = TrackListParser.parsePlainLines(
            """
            
            Just A Title
            https://music.apple.com/us/playlist/x/pl.abc
            http://example.com
            """
        )
        assertEquals(1, tracks.size)
        assertEquals("Just A Title", tracks[0].title)
        assertEquals("", tracks[0].artist)
    }

    @Test
    fun durationParsesClockAndPlainSeconds() {
        assertEquals(225, TrackListParser.parseDuration("3:45"))
        assertEquals(3723, TrackListParser.parseDuration("1:02:03"))
        assertEquals(45, TrackListParser.parseDuration("45"))
        assertEquals(0, TrackListParser.parseDuration(""))
        assertEquals(0, TrackListParser.parseDuration("abc"))
    }

    // ------------------------------------------------------------------ CSV export

    @Test
    fun csvExportSplitsLikesAndPlaylists() {
        val csv = """
            "Title","Artist","Time","Playlist Name"
            "Weird Fishes","Radiohead","5:12",
            "Archangel","Burial","3:28","Night Drive"
            "Songs From Behind The Wall","Кино","4:02","Night Drive"
        """.trimIndent()
        val parsed = TrackListParser.parseExport(csv)
        assertTrue(parsed != null)
        assertEquals(1, parsed!!.likes.size)
        assertEquals("Weird Fishes", parsed.likes[0].title)
        assertEquals("Radiohead", parsed.likes[0].artist)
        assertEquals(312, parsed.likes[0].durationSec)
        assertEquals(1, parsed.playlists.size)
        assertEquals("Night Drive", parsed.playlists[0].name)
        assertEquals(2, parsed.playlists[0].tracks.size)
    }

    @Test
    fun csvExportHandlesQuotedCommasAndTabs() {
        val csv = "Title\tArtist\tContainer\n\"Hello, World\" \tTest\tMy List\nPlain\tX\tMy List"
        val parsed = TrackListParser.parseCsvExport(csv)
        assertEquals(0, parsed.likes.size)
        assertEquals(1, parsed.playlists.size)
        assertEquals("My List", parsed.playlists[0].name)
        assertEquals(2, parsed.playlists[0].tracks.size)
        assertEquals("Hello, World", parsed.playlists[0].tracks[0].title)
    }

    @Test
    fun csvWithoutRecognizedColumnsFallsBackToNull() {
        val parsed = TrackListParser.parseExport("Foo,Bar\n1,2")
        assertNull(parsed)
    }

    // ------------------------------------------------------------------ JSON export

    @Test
    fun jsonExportWalksLikesAndPlaylists() {
        val json = """
            {"playlists":[
              {"name":"Top 2025","tracks":[
                 {"trackName":"VOGUE","artistName":"Don Toliver","durationInMillis":187907},
                 {"name":"Housewife","artist":"Tate McRae","duration":208}
              ]},
              {"name":"Chill","tracks":[{"title":"Numb","artist":"Linkin Park","duration":"3:07"}]}
            ]}
        """.trimIndent()
        val parsed = TrackListParser.parseExport(json)
        assertTrue(parsed != null)
        assertEquals(0, parsed!!.likes.size)
        assertEquals(2, parsed.playlists.size)
        assertEquals("Top 2025", parsed.playlists[0].name)
        assertEquals(2, parsed.playlists[0].tracks.size)
        assertEquals("VOGUE", parsed.playlists[0].tracks[0].title)
        assertEquals("Don Toliver", parsed.playlists[0].tracks[0].artist)
        assertEquals(187, parsed.playlists[0].tracks[0].durationSec) // ms → s
        assertEquals(208, parsed.playlists[0].tracks[1].durationSec) // plain seconds kept
        assertEquals("Chill", parsed.playlists[1].name)
        assertEquals(187, parsed.playlists[1].tracks[0].durationSec) // "3:07" → 187
    }

    @Test
    fun jsonExportCollectsBareLikedSongs() {
        val json = """
            [{"trackName":"Die For You","artistName":"The Weeknd","artworkUrl100":"https://a/100x100bb.jpg"}]
        """.trimIndent()
        val parsed = TrackListParser.parseExport(json)
        assertTrue(parsed != null)
        assertEquals(1, parsed!!.likes.size)
        assertEquals("Die For You", parsed.likes[0].title)
        assertEquals("https://a/600x600bb.jpg", parsed.likes[0].cover)
    }
}
