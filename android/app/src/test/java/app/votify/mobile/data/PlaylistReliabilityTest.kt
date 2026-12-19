package app.votify.mobile.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class PlaylistReliabilityTest {
    @Test fun offlineCatalogPreservesAllEntriesAndRepeats() {
        val rows = (1..636).joinToString(",") {
            """["Song $it","Artist",123000,"","${it % 622}"]"""
        }
        val export = """{"rizeApplePlaylist":1,"name":"Mix","tracks":[$rows]}"""
        val tracks = ApplePlaylist.materialize(requireNotNull(AppleCatalog.readExport(export)))
        assertEquals(636, tracks.map { it.id }.toSet().size)
        assertEquals("Song 636", tracks.last().title)
        assertEquals(123, tracks.last().duration)
        assertNull(AppleCatalog.readExport("""{"tracks":[]}"""))
    }

    @Test fun importFullPlaylistWhenFirstSourceIsShort() {
        val items = (1..611).joinToString(",") {
            """{"name":"Song $it","byArtist":{"name":"Artist"},"url":"https://music.apple.com/us/song/example/$it","duration":"PT3M10S"}"""
        }
        val page = AppleMusicParser.parseJsonLd("""{"name":"Music","track":[$items]}""")!!
        val partial = AppleMusicParser.parseServerData(
            """{"data":[{"data":{"sections":[{"itemKind":"trackLockup","items":[{"title":"Song 1","artistName":"Artist","contentDescriptor":{"identifiers":{"storeAdamID":"1"}},"artwork":{"dictionary":{"url":"art"}}}]}]}}]}""",
        )
        val tracks = ApplePlaylist.materialize(ApplePlaylist.combine(partial, page)!!)
        assertEquals(611, tracks.size)
        assertEquals(611, tracks.distinctBy { it.id }.size)
        assertEquals("am_611", tracks.last().id)
        assertEquals("art", tracks.first().cover)
        assertEquals(190, tracks.last().duration)
    }

    @Test fun repeatedSongsAndDistinctRecordingsKeepTheirOwnPositions() {
        val item = AppleTrackCandidate("Song", "Artist", catalogId = "42")
        val result = AppleParseResult("Mix", "", listOf(item, item, item.copy(catalogId = "43"), item.copy(catalogId = "")))
        val tracks = ApplePlaylist.materialize(result)
        assertEquals(4, tracks.distinctBy { it.id }.size)
        assertEquals(tracks, ApplePlaylist.materialize(result))
        val hits = listOf(Track("1", "Unrelated", "Artist"), Track("2", "Song", "Artist", duration = 190))
        assertEquals("2", ApplePlaylist.match("Song", "Artist", 191, hits)?.id)
        assertNull(ApplePlaylist.match("Song", "Artist", 191, hits.take(1)))
    }

    @Test fun queueContinuesAfterFailuresAndRetriesOnlyFailedItems() = runBlocking {
        val queue = DownloadQueue<Int>()
        (1..611).forEach(queue::add)
        val attempts = IntArray(612)
        val errors = mutableListOf<Int>()
        queue.drain({ item, _ -> errors += item }) { item ->
            yield()
            retryDownload(wait = {}) { attempt ->
                attempts[item]++
                if (item == 35 || (item % 7 == 0 && attempt == 0)) throw IOException("temporary")
            }
            item != 8 // Export failure
        }
        assertEquals(611, queue.completed)
        assertEquals(609, queue.done)
        assertEquals(2, queue.failed)
        assertEquals(listOf(35), errors)
        assertEquals(3, attempts[35])
        assertEquals(2, attempts[7])
        assertEquals(1, attempts[611])
    }

    @Test fun concurrentCompletionsDoNotLoseStoredTracks() = runBlocking {
        val ids = (1..611).map { "test-$it" }
        kotlinx.coroutines.coroutineScope {
            ids.forEach { id -> launch(Dispatchers.Default) {
                DownloadTracker.start(id)
                DownloadTracker.update(id, 9, 10)
                DownloadTracker.finish(id, true)
            } }
        }
        assertTrue(DownloadTracker.downloaded.value.containsAll(ids))
        assertTrue(DownloadTracker.progress.value.isEmpty())
        ids.forEach(DownloadTracker::removeDownloaded)
    }

    @Test fun rejectsTruncatedFilesAndHlsManifests() {
        fun copy(body: String, size: Long) = ByteArrayOutputStream().also { output ->
            copyDownload(body.byteInputStream(), output, size) { _, _ -> }
        }
        assertTrue(runCatching { copy("short", 12) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { copy("#EXTM3U\n", -1) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { copy("", -1) }.exceptionOrNull() is IOException)
        assertEquals("complete", copy("complete", 8).toString())
    }
}
