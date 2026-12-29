package com.zerowaste.music.data.online

import com.zerowaste.music.core.db.DownloadedTrackEntity
import com.zerowaste.music.domain.enrichment.OnlineArtworkEnricher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineTrackDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeStore : DownloadedTrackStore {
        val tracks = mutableMapOf<String, DownloadedTrackEntity>()
        var upsertCount = 0

        override suspend fun getDownloadedByVideoId(videoId: String): DownloadedTrackEntity? =
            tracks[videoId]

        override suspend fun upsertDownloaded(track: DownloadedTrackEntity) {
            tracks[track.videoId] = track
            upsertCount++
        }

        override suspend fun deleteDownloaded(videoId: String): Int =
            if (tracks.remove(videoId) != null) 1 else 0
    }

    private fun enricherWithArtwork() = OnlineArtworkEnricher(fetch = { url ->
        if (url.contains("itunes.apple.com/search")) {
            """{"results":[{"trackName":"Song","artistName":"Singer","collectionName":"Album","artworkUrl100":"https://example.test/art/100x100bb.jpg"}]}"""
        } else {
            null
        }
    })

    @Test
    fun rangeChunksCoverFullFileWithoutGapsOrOverlap() {
        val chunk = OfflineTrackDownloader.RANGE_CHUNK_BYTES
        assertEquals(786_432L, chunk)

        val chunks = OfflineTrackDownloader.rangeChunks(1_600_000L)
        assertEquals(3, chunks.size)
        assertEquals(0L..786_431L, chunks[0])
        assertEquals(786_432L..1_572_863L, chunks[1])
        assertEquals(1_572_864L..1_599_999L, chunks[2])
        for (i in 1 until chunks.size) {
            assertEquals(chunks[i - 1].last + 1L, chunks[i].first)
        }
        assertEquals(1_599_999L, chunks.last().last)

        val exact = OfflineTrackDownloader.rangeChunks(chunk * 2L)
        assertEquals(2, exact.size)
        assertEquals(0L..(chunk - 1L), exact[0])
        assertEquals(chunk..(chunk * 2L - 1L), exact[1])

        assertEquals(listOf(0L..511L, 512L..999L), OfflineTrackDownloader.rangeChunks(1000L, 512L))
        assertEquals(listOf(0L..0L), OfflineTrackDownloader.rangeChunks(1L, 512L))
    }

    @Test
    fun filePathsUseVideoIdAndCoverNaming() {
        val dir = tempFolder.newFolder("offline_tracks")
        val downloader = OfflineTrackDownloader(dir, FakeStore())

        val audio = downloader.audioFileFor("dQw4w9WgXcQ", "m4a")
        val cover = downloader.coverFileFor("dQw4w9WgXcQ")

        assertEquals(File(dir, "dQw4w9WgXcQ.m4a"), audio)
        assertEquals(File(dir, "dQw4w9WgXcQ_cover.jpg"), cover)
        assertEquals(File(dir, "dQw4w9WgXcQ_cover.jpg.part"), downloader.partFileFor(cover))
        assertEquals("abc_123", OfflineTrackDownloader.sanitizeVideoId("../abc/123"))
        assertEquals("webm", OfflineTrackDownloader.audioExtensionFor("https://x.test/videoplayback.webm?itag=251"))
        assertEquals("m4a", OfflineTrackDownloader.audioExtensionFor("https://x.test/videoplayback?itag=140"))
    }

    @Test
    fun downloadOnlineTrackWritesAudioAnd600x600CoverAndCleansPartFiles() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        val requestedUrls = mutableListOf<String>()
        val fetch: suspend (String, File, (Long, Long) -> Unit) -> Unit = { url, dest, onProgress ->
            requestedUrls += url
            dest.parentFile?.mkdirs()
            dest.writeBytes(ByteArray(2048) { 7 })
            onProgress(1024, 2048)
            onProgress(2048, 2048)
        }
        val downloader = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = { "https://media.example.test/audio.m4a?itag=140" },
            enricher = enricherWithArtwork(),
            fetchToFile = fetch,
            clock = { 1234L }
        )

        val result = downloader.downloadOnlineTrack(
            videoId = "vid123",
            title = "Song",
            artist = "Singer",
            thumbUrl = "https://i.ytimg.com/vi/vid123/default.jpg",
            durationMs = 90_000L
        )

        assertTrue(result.isSuccess)
        val entity = result.getOrThrow()
        val audioFile = File(dir, "vid123.m4a")
        val coverFile = File(dir, "vid123_cover.jpg")
        assertTrue(audioFile.isFile)
        assertTrue(coverFile.isFile)
        assertEquals(audioFile.absolutePath, entity.localAudioPath)
        assertEquals(coverFile.absolutePath, entity.localCoverPath)
        assertEquals("yt:vid123", entity.trackKey)
        assertEquals("Song", entity.title)
        assertEquals("Singer", entity.artist)
        assertEquals("Album", entity.album)
        assertEquals(90_000L, entity.durationMs)
        assertEquals(2048L, entity.fileSizeBytes)
        assertEquals(1234L, entity.downloadedAt)
        assertEquals("https://example.test/art/600x600bb.jpg", requestedUrls[1])
        assertEquals(entity, store.tracks["vid123"])
        assertFalse(File(dir, "vid123.m4a.part").exists())
        assertFalse(File(dir, "vid123_cover.jpg.part").exists())
        assertTrue(downloader.downloadProgress.value.isEmpty())
    }

    @Test
    fun failedDownloadRemovesPartFileAndKeepsNoEntity() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        val fetch: suspend (String, File, (Long, Long) -> Unit) -> Unit = { _, dest, _ ->
            dest.parentFile?.mkdirs()
            dest.writeBytes(ByteArray(128) { 1 })
            throw IllegalStateException("network dropped")
        }
        val downloader = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = { "https://media.example.test/audio.m4a" },
            enricher = OnlineArtworkEnricher(fetch = { null }),
            fetchToFile = fetch
        )

        val result = downloader.downloadOnlineTrack("vidFail", "Song", "Singer", null)

        assertTrue(result.isFailure)
        assertTrue(store.tracks.isEmpty())
        assertEquals(0, store.upsertCount)
        assertFalse(File(dir, "vidFail.m4a").exists())
        assertFalse(File(dir, "vidFail.m4a.part").exists())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertTrue(downloader.downloadProgress.value.isEmpty())
    }

    @Test
    fun deleteDownloadRemovesFilesAndPartLeftoversAndRow() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        val audio = File(dir, "vidDel.m4a").apply { writeBytes(ByteArray(10)) }
        val cover = File(dir, "vidDel_cover.jpg").apply { writeBytes(ByteArray(10)) }
        val audioPart = File(dir, "vidDel.m4a.part").apply { writeBytes(ByteArray(3)) }
        val coverPart = File(dir, "vidDel_cover.jpg.part").apply { writeBytes(ByteArray(3)) }
        val other = File(dir, "vidOther.m4a").apply { writeBytes(ByteArray(3)) }
        store.tracks["vidDel"] = DownloadedTrackEntity(
            videoId = "vidDel",
            trackKey = "yt:vidDel",
            title = "T",
            artist = "A",
            album = "Al",
            localAudioPath = audio.absolutePath,
            localCoverPath = cover.absolutePath,
            durationMs = 1L,
            fileSizeBytes = 10L,
            downloadedAt = 1L
        )
        val downloader = OfflineTrackDownloader(dir, store)

        downloader.deleteDownload("vidDel")

        assertNull(store.tracks["vidDel"])
        assertFalse(audio.exists())
        assertFalse(cover.exists())
        assertFalse(audioPart.exists())
        assertFalse(coverPart.exists())
        assertTrue(other.exists())
    }

    @Test
    fun resolvePlaybackSourcePrefersDownloadedFileOffline() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        val audio = File(dir, "vidOff.m4a").apply { writeBytes(ByteArray(16) { 1 }) }
        val cover = File(dir, "vidOff_cover.jpg").apply { writeBytes(ByteArray(8) { 2 }) }
        val downloaded = DownloadedTrackEntity(
            videoId = "vidOff",
            trackKey = "yt:vidOff",
            title = "Offline Song",
            artist = "Offline Artist",
            album = "Offline Album",
            localAudioPath = audio.absolutePath,
            localCoverPath = cover.absolutePath,
            durationMs = 42_000L,
            fileSizeBytes = 16L,
            downloadedAt = 9L
        )
        store.tracks["vidOff"] = downloaded
        var resolveCalls = 0
        val downloader = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = {
                resolveCalls++
                "https://should-not-be-called.test/audio.m4a"
            }
        )

        val resolved = downloader.resolvePlaybackSource(
            videoId = "vidOff",
            pageUrl = "https://www.youtube.com/watch?v=vidOff",
            fallbackArtworkUrl = "https://remote.test/thumb.jpg",
            isNetworkAvailable = false
        )

        assertNotNull(resolved)
        assertEquals(0, resolveCalls)
        assertTrue(resolved!!.isDownloaded)
        assertEquals(audio.toURI().toString(), resolved.audioUri)
        assertEquals(cover.absolutePath, resolved.localCoverPath)
        assertEquals("Offline Song", resolved.title)
        assertEquals("Offline Artist", resolved.artist)
        assertEquals("Offline Album", resolved.album)
        assertEquals(42_000L, resolved.durationMs)
    }

    @Test
    fun resolvePlaybackSourceSkipsWhenOfflineWithoutDownload() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        var resolveCalls = 0
        val downloader = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = {
                resolveCalls++
                "https://stream.test/audio.m4a"
            }
        )

        val resolved = downloader.resolvePlaybackSource(
            videoId = "missing",
            pageUrl = "https://www.youtube.com/watch?v=missing",
            isNetworkAvailable = false
        )

        assertNull(resolved)
        assertEquals(0, resolveCalls)
    }

    @Test
    fun resolvePlaybackSourceStreamsWhenOnlineAndDropsStaleDownloadRow() = runBlocking {
        val dir = tempFolder.newFolder("offline_tracks")
        val store = FakeStore()
        store.tracks["stale"] = DownloadedTrackEntity(
            videoId = "stale",
            trackKey = "yt:stale",
            title = "Stale",
            artist = "A",
            album = "Al",
            localAudioPath = File(dir, "gone.m4a").absolutePath,
            localCoverPath = null,
            durationMs = 1L,
            fileSizeBytes = 1L,
            downloadedAt = 1L
        )
        var resolveCalls = 0
        val downloader = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = {
                resolveCalls++
                "https://stream.test/audio.m4a"
            }
        )

        val stale = downloader.resolvePlaybackSource(
            videoId = "stale",
            pageUrl = "https://www.youtube.com/watch?v=stale",
            isNetworkAvailable = true
        )
        assertFalse(stale!!.isDownloaded)
        assertEquals("https://stream.test/audio.m4a", stale.audioUri)
        assertEquals(1, resolveCalls)
        assertNull(store.tracks["stale"])

        val failed = OfflineTrackDownloader(
            offlineDir = dir,
            store = store,
            resolveStreamUrl = { throw IllegalStateException("no network") }
        ).resolvePlaybackSource(
            videoId = "onlineVid",
            pageUrl = "https://www.youtube.com/watch?v=onlineVid",
            isNetworkAvailable = true
        )
        assertNull(failed)
    }
}
