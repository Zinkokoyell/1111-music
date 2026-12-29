package com.zerowaste.music.ui.components

import com.zerowaste.music.offlineArtworkUri
import com.zerowaste.music.syntheticOfflineTrackId
import com.zerowaste.music.core.db.DownloadedTrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OfflineTrackArtworkMappingTest {
    @Test
    fun downloadedTrackUsesSyntheticOfflineId() {
        val entity = DownloadedTrackEntity(
            videoId = "abc123",
            trackKey = "yt:abc123",
            title = "Title",
            artist = "Artist",
            album = "Album",
            localAudioPath = "/tmp/abc123.m4a",
            localCoverPath = null,
            durationMs = 1000L,
            fileSizeBytes = 10L,
            downloadedAt = 1L
        )
        val track = entity.toOfflinePlaybackTrack()
        assertEquals(syntheticOfflineTrackId("abc123"), track.id)
        assertTrue(track.contentUri.startsWith("file:///"))
        assertTrue(track.contentUri.endsWith("/abc123.m4a"))
    }

    @Test
    fun artworkPrefersExistingLocalCover() {
        val cover = Files.createTempFile("cover", ".jpg").toFile()
        try {
            cover.writeBytes(byteArrayOf(1, 2, 3))
            val uri = offlineArtworkUri("abc123", cover.absolutePath, "https://example.com/art.jpg")
            assertTrue(uri!!.startsWith("file:///"))
            assertTrue(uri.endsWith(cover.name))
        } finally {
            cover.delete()
        }
    }

    @Test
    fun artworkFallsBackToRemoteThenYouTubeThumbnail() {
        val missing = File("missing-cover.jpg")
        assertFalse(missing.exists())
        assertEquals(
            "https://example.com/art.jpg",
            offlineArtworkUri("abc123", missing.absolutePath, "https://example.com/art.jpg")
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
            offlineArtworkUri("abc123", missing.absolutePath, null)
        )
    }
}
