package app.votify.mobile

import app.votify.mobile.data.YandexMusicParser
import app.votify.mobile.data.YandexTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YandexMusicParserTest {

    @Test
    fun isYandexMusicUrlDetectsAllDomains() {
        assertTrue(YandexMusicParser.isYandexMusicUrl("https://music.yandex.ru/playlists/lk.abc-123"))
        assertTrue(YandexMusicParser.isYandexMusicUrl("https://music.yandex.by/album/12345"))
        assertTrue(YandexMusicParser.isYandexMusicUrl("https://music.yandex.kz/users/ivan/playlists/1003"))
        assertTrue(YandexMusicParser.isYandexMusicUrl("https://yandex.ru/music/album/99"))
        assertFalse(YandexMusicParser.isYandexMusicUrl("https://open.spotify.com/playlist/123"))
    }

    @Test
    fun parseUrlRecognizesAllYandexFormats() {
        assertEquals(
            YandexTarget.UuidPlaylist("lk.f1234567-89ab-cdef"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/playlists/lk.f1234567-89ab-cdef?utm_source=web"),
        )
        assertEquals(
            YandexTarget.UserPlaylist("exieeez", "1004"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/users/exieeez/playlists/1004"),
        )
        assertEquals(
            YandexTarget.UserPlaylist("ya-curator", "55"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/iframe/playlist/ya-curator/55"),
        )
        assertEquals(
            YandexTarget.Album("445566"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/album/445566"),
        )
        assertEquals(
            YandexTarget.SingleTrack("998877"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/album/445566/track/998877"),
        )
        assertEquals(
            YandexTarget.SingleTrack("112233"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/playlists/lk.abc?trackId=112233"),
        )
        assertEquals(
            YandexTarget.Artist("777111"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/artist/777111"),
        )
        assertEquals(
            YandexTarget.UserProfile("exieeez"),
            YandexMusicParser.parseUrl("https://music.yandex.ru/users/exieeez/tracks"),
        )
    }

    @Test
    fun parsePlaylistJsonSupportsModernApiAndLegacyJsx() {
        val modernApi = """
            {
              "result": {
                "title": "Ночной вайб",
                "tracks": [
                  {
                    "track": {
                      "title": "Blinding Lights",
                      "durationMs": 200000,
                      "coverUri": "avatars.yandex.net/get-music-content/123/abc/%%",
                      "artists": [{"name": "The Weeknd"}]
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedModern = YandexMusicParser.parsePlaylistJson(modernApi, "Fallback")
        assertNotNull(parsedModern)
        assertEquals("Ночной вайб", parsedModern!!.name)
        assertEquals(1, parsedModern.tracks.size)
        assertEquals("Blinding Lights", parsedModern.tracks.first().title)
        assertEquals("The Weeknd", parsedModern.tracks.first().artist)
        assertEquals("https://avatars.yandex.net/get-music-content/123/abc/400x400", parsedModern.tracks.first().cover)
        assertEquals(200, parsedModern.tracks.first().durationSec)

        val legacyJsx = """
            {
              "playlist": {
                "title": "Старый плейлист",
                "tracks": [
                  {
                    "title": "Numb",
                    "durationMs": 185000,
                    "artists": [{"name": "Linkin Park"}]
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedLegacy = YandexMusicParser.parsePlaylistJson(legacyJsx, "Fallback")
        assertNotNull(parsedLegacy)
        assertEquals("Старый плейлист", parsedLegacy!!.name)
        assertEquals("Linkin Park", parsedLegacy.tracks.first().artist)
    }

    @Test
    fun parseAlbumAndTrackJsonWorkCorrectly() {
        val albumJson = """
            {
              "result": {
                "title": "After Hours",
                "coverUri": "avatars.yandex.net/get-music/album/%%",
                "artists": [{"name": "The Weeknd"}],
                "volumes": [
                  [
                    {"title": "Alone Again", "durationMs": 250000},
                    {"title": "Hardest To Love", "durationMs": 211000, "artists": [{"name": "The Weeknd"}]}
                  ]
                ]
              }
            }
        """.trimIndent()
        val album = YandexMusicParser.parseAlbumJson(albumJson, "Album")
        assertNotNull(album)
        assertEquals("After Hours", album!!.name)
        assertEquals(2, album.tracks.size)
        assertEquals("The Weeknd", album.tracks.first().artist)
        assertEquals("https://avatars.yandex.net/get-music/album/400x400", album.tracks.first().cover)

        val trackJson = """
            {
              "result": [
                {
                  "title": "Starboy",
                  "durationMs": 230000,
                  "artists": [{"name": "The Weeknd"}, {"name": "Daft Punk"}]
                }
              ]
            }
        """.trimIndent()
        val single = YandexMusicParser.parseTrackJson(trackJson)
        assertNotNull(single)
        assertEquals("Starboy", single!!.name)
        assertEquals("The Weeknd, Daft Punk", single.tracks.first().artist)
    }
}
