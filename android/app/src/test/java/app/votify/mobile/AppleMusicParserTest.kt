package app.votify.mobile

import app.votify.mobile.data.AppleMusicParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicParserTest {

    @Test
    fun isAppleMusicUrlDetectsAllHosts() {
        assertTrue(AppleMusicParser.isAppleMusicUrl("https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb"))
        assertTrue(AppleMusicParser.isAppleMusicUrl("https://music.apple.com/ru/album/my-dear-melancholy/1363309866"))
        assertTrue(AppleMusicParser.isAppleMusicUrl("https://itunes.apple.com/lookup?id=1440851365"))
        assertFalse(AppleMusicParser.isAppleMusicUrl("https://open.spotify.com/playlist/123"))
        assertFalse(AppleMusicParser.isAppleMusicUrl("https://music.yandex.ru/playlist/1"))
    }

    @Test
    fun parseStorefrontExtractsCountry() {
        assertEquals("us", AppleMusicParser.parseStorefront("https://music.apple.com/us/playlist/x/pl.abc"))
        assertEquals("ru", AppleMusicParser.parseStorefront("https://music.apple.com/ru/playlist/x/pl.abc"))
        assertEquals("us", AppleMusicParser.parseStorefront("https://music.apple.com/playlist/pl.abc"))
    }

    @Test
    fun parseLookupIdSupportsAlbumSongAndQueryIds() {
        assertEquals("1363310482", AppleMusicParser.parseLookupId("https://music.apple.com/us/album/call-out-my-name/1363309866?i=1363310482"))
        assertEquals("1363309866", AppleMusicParser.parseLookupId("https://music.apple.com/us/album/my-dear-melancholy/1363309866"))
        assertEquals("1363310482", AppleMusicParser.parseLookupId("https://music.apple.com/us/song/call-out-my-name/1363310482"))
        assertEquals("1440851365", AppleMusicParser.parseLookupId("https://itunes.apple.com/lookup?id=1440851365&entity=song"))
    }

    @Test
    fun expandArtworkUrlProducesConcreteSizes() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/a.jpg/600x600bb.jpg",
            AppleMusicParser.expandArtworkUrl("https://is1-ssl.mzstatic.com/image/thumb/Music/a.jpg/{w}x{h}bb.{f}"),
        )
        assertEquals(
            "https://is1-ssl.mzstatic.com/x/600x600bb.jpg",
            AppleMusicParser.expandArtworkUrl("https://is1-ssl.mzstatic.com/x/{w}x{h}{c}.{f}"),
        )
        assertEquals("", AppleMusicParser.expandArtworkUrl(null))
        assertEquals("", AppleMusicParser.expandArtworkUrl(""))
    }

    @Test
    fun extractServerDataJsonFindsEmbeddedPayload() {
        val html = """
            <html><head><title>Today's Hits</title></head><body>
            <script type="application/json" id="serialized-server-data">{"data":[]}</script>
            </body></html>
        """.trimIndent()
        assertEquals("{\"data\":[]}", AppleMusicParser.extractServerDataJson(html))
        assertNull(AppleMusicParser.extractServerDataJson("<html><body>No data</body></html>"))
    }

    @Test
    fun parseServerDataReadsPlaylistTracksAndHeader() {
        // Mirrors the real music.apple.com playlist payload (trimmed).
        val json = """
            {"data":[{"data":{"sections":[
              {"itemKind":"containerDetailHeaderLockup","items":[{"title":"Today’s Hits","artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/img/cover.png/{w}x{h}bb.{f}"}}}]},
              {"itemKind":"trackLockup","items":[
                {"title":"VOGUE (feat. Tame Impala & FKA twigs)","artistName":"Don Toliver","duration":187907,
                 "artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/img/t1.jpg/{w}x{h}bb.{f}"}}},
                {"title":"Housewife","duration":208810,
                 "subtitleLinks":[{"title":"Tate McRae"},{"title":"Tate McRae"}],
                 "artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/img/t2.jpg/{w}x{h}bb.{f}"}}}
              ]},
              {"itemKind":"spacer","items":[]}
            ]}}]}
        """.trimIndent()

        val result = AppleMusicParser.parseServerData(json)
        assertNotNull(result)
        assertEquals("Today’s Hits", result!!.name)
        assertEquals("https://is1-ssl.mzstatic.com/img/cover.png/600x600bb.jpg", result.coverTemplate)
        assertEquals(2, result.tracks.size)

        assertEquals("VOGUE (feat. Tame Impala & FKA twigs)", result.tracks[0].title)
        assertEquals("Don Toliver", result.tracks[0].artist)
        assertEquals(187907, result.tracks[0].durationMs)
        assertEquals("https://is1-ssl.mzstatic.com/img/t1.jpg/600x600bb.jpg", result.tracks[0].coverTemplate)

        // No artistName field — artists are taken from subtitleLinks.
        assertEquals("Tate McRae, Tate McRae", result.tracks[1].artist)
        assertEquals(208810, result.tracks[1].durationMs)
    }

    @Test
    fun parseServerDataReadsSongAndArtistPages() {
        val songJson = """
            {"data":[{"data":{"sections":[
              {"itemKind":"songDetailHeader","items":[{"title":"Call Out My Name","artists":"The Weeknd",
                "artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/img/s.jpg/{w}x{h}bb.{f}"}}}]}
            ]}}]}
        """.trimIndent()
        val song = AppleMusicParser.parseServerData(songJson)
        assertNotNull(song)
        assertEquals("Call Out My Name", song!!.name)
        assertEquals(1, song.tracks.size)
        assertEquals("The Weeknd", song.tracks[0].artist)

        val artistJson = """
            {"data":[{"data":{"sections":[
              {"itemKind":"artistFeaturedContentAndTracks","items":[{"tracks":[
                {"title":"Wicked Games","artwork":{"dictionary":{"url":"https://is1-ssl.mzstatic.com/img/w.jpg/{w}x{h}bb.{f}"}}},
                {"title":"Call Out My Name"}
              ]}]}
            ]}}]}
        """.trimIndent()
        val artist = AppleMusicParser.parseServerData(artistJson, "The Weeknd")
        assertNotNull(artist)
        assertEquals(2, artist!!.tracks.size)
        assertEquals("The Weeknd", artist.tracks[0].artist)
        assertEquals("The Weeknd", artist.tracks[1].artist)
    }

    @Test
    fun parseServerDataReturnsNullForGarbage() {
        assertNull(AppleMusicParser.parseServerData("not json"))
        assertNull(AppleMusicParser.parseServerData("{\"data\":[]}"))
        assertNull(AppleMusicParser.parseServerData("{\"data\":[{\"data\":{\"sections\":[{\"itemKind\":\"spacer\",\"items\":[]}]}}]}"))
    }

    @Test
    fun parseJsonLdReadsPlaylistFallback() {
        val json = """
            {"@type":"MusicPlaylist","name":"Today’s Hits",
             "image":"https://is1-ssl.mzstatic.com/img/cover/1200x630bb.jpg",
             "track":{"itemListElement":[
               {"item":{"@type":"MusicRecording","name":"VOGUE","byArtist":{"name":"Don Toliver"}}},
               {"item":{"@type":"MusicRecording","name":"Housewife","byArtist":{"name":"Tate McRae"}}}
             ]}}
        """.trimIndent()
        val result = AppleMusicParser.parseJsonLd(json)
        assertNotNull(result)
        assertEquals("Today’s Hits", result!!.name)
        assertEquals(2, result.tracks.size)
        assertEquals("Don Toliver", result.tracks[0].artist)
    }
}
