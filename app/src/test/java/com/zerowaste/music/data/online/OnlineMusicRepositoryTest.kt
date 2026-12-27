package com.zerowaste.music.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod

class OnlineMusicRepositoryTest {

    @Test
    fun prefersProgressiveM4aOrMp4OverOtherAudioFormats() {
        val webm = audioStream("https://example.com/webm", MediaFormat.WEBMA, 256_000)
        val opus = audioStream("https://example.com/opus", MediaFormat.OPUS, 320_000)
        val m4a = audioStream("https://example.com/m4a", MediaFormat.M4A, 128_000)
        val mp4 = audioStream("https://example.com/mp4", MediaFormat.MPEG_4, 192_000)

        assertEquals("https://example.com/mp4", OnlineMusicRepository.selectBestAudioStream(listOf(webm, opus, m4a, mp4))?.content)
    }

    @Test
    fun fallsBackToHighestBitrateUrlBackedAudioStream() {
        val webm = audioStream("https://example.com/webm", MediaFormat.WEBMA, 128_000)
        val opus = audioStream("https://example.com/opus", MediaFormat.OPUS, 256_000)

        assertEquals(opus, OnlineMusicRepository.selectBestAudioStream(listOf(webm, opus)))
    }

    @Test
    fun returnsNullForEmptyOrUnusableStreams() {
        val blankUrl = audioStream("  ", MediaFormat.M4A, 256_000)
        val invalidUrl = audioStream("https://example.com/not-url", MediaFormat.M4A, 320_000, isUrl = false)
        val nonHttpUrl = audioStream("ftp://example.com/file.m4a", MediaFormat.M4A, 320_000)

        assertNull(OnlineMusicRepository.selectBestAudioStream(emptyList()))
        assertNull(OnlineMusicRepository.selectBestAudioStream(listOf(blankUrl, invalidUrl, nonHttpUrl)))
    }

    @Test
    fun ordersAndDeduplicatesAudioStreamCandidates() {
        val m4aLow = audioStream("https://example.com/m4a-128", MediaFormat.M4A, 128_000)
        val mp4High = audioStream("https://example.com/mp4-192", MediaFormat.MPEG_4, 192_000)
        val duplicateMp4High = audioStream("https://example.com/mp4-192", MediaFormat.MPEG_4, 160_000)
        val opusHigh = audioStream("https://example.com/opus-256", MediaFormat.OPUS, 256_000)

        val candidates = OnlineMusicRepository.selectAudioStreamCandidates(
            listOf(opusHigh, m4aLow, duplicateMp4High, mp4High)
        )

        assertEquals(
            listOf(
                "https://example.com/mp4-192",
                "https://example.com/m4a-128",
                "https://example.com/opus-256"
            ),
            candidates.map { it.content }
        )
    }

    @Test
    fun detectsExistingUserAgentHeaderCaseInsensitively() {
        assertEquals(true, NewPipeHttpDownloader.hasUserAgentHeader(mapOf("user-agent" to listOf("Custom/1.0"))))
        assertEquals(false, NewPipeHttpDownloader.hasUserAgentHeader(mapOf("User-Agent" to listOf("  "))))
        assertEquals(false, NewPipeHttpDownloader.hasUserAgentHeader(mapOf("Accept" to listOf("*/*"))))
    }

    @Test
    fun redactsStreamDiagnosticsWithoutLeakingUrlOrTokens() {
        val url = "https://rr1---sn.googlevideo.com/videoplayback?itag=140&c=ANDROID&pot=secret-pot&n=secret-n&sig=top-secret"
        val diag = OnlineMusicRepository.redactStreamDiagnostics(url, httpCode = 403)

        assertEquals(true, diag.contains("clientParam=ANDROID"))
        assertEquals(true, diag.contains("hasPot=true"))
        assertEquals(true, diag.contains("hasN=true"))
        assertEquals(true, diag.contains("http=403"))
        assertEquals(false, diag.contains("secret-pot"))
        assertEquals(false, diag.contains("secret-n"))
        assertEquals(false, diag.contains("top-secret"))
        assertEquals(false, diag.contains("googlevideo.com"))
    }

    @Test
    fun failsFastOn403WhenRemainingCandidatesShareClientParam() {
        val sameClient = listOf(
            "https://rr1.googlevideo.com/videoplayback?itag=140&c=WEB",
            "https://rr1.googlevideo.com/videoplayback?itag=251&c=WEB",
            "https://rr1.googlevideo.com/videoplayback?itag=250&c=WEB"
        )
        assertNull(OnlineMusicRepository.nextDistinctClientCandidateIndex(sameClient, 0, 403))

        val mixedClients = listOf(
            "https://rr1.googlevideo.com/videoplayback?itag=140&c=WEB",
            "https://rr1.googlevideo.com/videoplayback?itag=251&c=WEB",
            "https://rr1.googlevideo.com/videoplayback?itag=18&c=ANDROID"
        )
        assertEquals(2, OnlineMusicRepository.nextDistinctClientCandidateIndex(mixedClients, 0, 403))
        assertEquals(1, OnlineMusicRepository.nextDistinctClientCandidateIndex(mixedClients, 0, 500))
    }

    @Test
    fun forceRefreshInvalidatesStaleCachedCandidates() {
        val pageUrl = "https://www.youtube.com/watch?v=refreshCacheTest"
        val stale = listOf(
            "https://rr1.googlevideo.com/videoplayback?itag=140&c=WEB&pot=stale",
            "https://rr1.googlevideo.com/videoplayback?itag=251&c=WEB&pot=stale"
        )
        OnlineMusicRepository.cacheCandidates(pageUrl, stale)
        assertEquals(stale, OnlineMusicRepository.getCachedCandidates(pageUrl))
        assertEquals(stale, OnlineMusicRepository.cachedCandidatesFor(pageUrl, forceRefresh = false))

        assertEquals(
            emptyList<String>(),
            OnlineMusicRepository.cachedCandidatesFor(pageUrl, forceRefresh = true)
        )
        assertEquals(emptyList<String>(), OnlineMusicRepository.getCachedCandidates(pageUrl))

        val fresh = listOf("https://rr1.googlevideo.com/videoplayback?itag=140&c=ANDROID&pot=fresh")
        OnlineMusicRepository.cacheCandidates("  $pageUrl  ", fresh)
        assertEquals(fresh, OnlineMusicRepository.getCachedCandidates(pageUrl))

        OnlineMusicRepository.invalidateCachedCandidates(pageUrl)
        assertEquals(emptyList<String>(), OnlineMusicRepository.getCachedCandidates(pageUrl))
    }

    private fun audioStream(
        url: String,
        format: MediaFormat,
        bitrate: Int,
        isUrl: Boolean = true
    ): AudioStream = AudioStream.Builder()
        .setId(url)
        .setContent(url, isUrl)
        .setMediaFormat(format)
        .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
        .setAverageBitrate(bitrate)
        .build()
}
