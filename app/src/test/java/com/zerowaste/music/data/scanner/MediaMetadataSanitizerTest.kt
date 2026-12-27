package com.zerowaste.music.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMetadataSanitizerTest {
    @Test
    fun unknownMetadataUsesFilenameAndFallbackLabels() {
        val metadata = MediaMetadataSanitizer.sanitize(
            title = "<unknown>",
            artist = "  ",
            album = "<UNKNOWN>",
            displayName = "Morning Song.MP3"
        )

        assertEquals("Morning Song", metadata.title)
        assertEquals("Unknown Artist", metadata.artist)
        assertEquals("Unknown Album", metadata.album)
    }

    @Test
    fun blankTitleFallsBackToUnknownWhenFilenameIsUnavailable() {
        val metadata = MediaMetadataSanitizer.sanitize(
            title = "",
            artist = null,
            album = null,
            displayName = null
        )

        assertEquals("Unknown Title", metadata.title)
    }

    @Test
    fun stripsFinalFilenameExtension() {
        val metadata = MediaMetadataSanitizer.sanitize(
            title = null,
            artist = null,
            album = null,
            displayName = "Live.Set.m4a"
        )

        assertEquals("Live.Set", metadata.title)
    }

    @Test
    fun supportsOnlyRequestedExtensionsOrAudioMimeFallbacks() {
        assertTrue(MediaMetadataSanitizer.isSupportedAudio("track.MP3", null))
        assertTrue(MediaMetadataSanitizer.isSupportedAudio("track.m4a", null))
        assertTrue(MediaMetadataSanitizer.isSupportedAudio("track.wav", null))
        assertTrue(MediaMetadataSanitizer.isSupportedAudio("track.flac", null))
        assertTrue(MediaMetadataSanitizer.isSupportedAudio("track", "audio/mpeg"))
        assertFalse(MediaMetadataSanitizer.isSupportedAudio("track.ogg", "audio/ogg"))
        assertFalse(MediaMetadataSanitizer.isSupportedAudio(null, null))
    }

    @Test
    fun excludesRecordingDirectoriesAndTimestampedNames() {
        assertTrue(
            MediaMetadataSanitizer.isVoiceRecording(
                "voice-note.mp3",
                "/storage/emulated/0/Music/Recordings/voice-note.mp3"
            )
        )
        assertTrue(
            MediaMetadataSanitizer.isVoiceRecording(
                "call.mp3",
                "Music/CallRecordings/call.mp3"
            )
        )
        assertTrue(
            MediaMetadataSanitizer.isVoiceRecording(
                "memo.mp3",
                "Voice Recorder/memo.mp3"
            )
        )
        assertTrue(
            MediaMetadataSanitizer.isVoiceRecording(
                "20261018_205559.mp3",
                "Music/Albums"
            )
        )
        assertFalse(
            MediaMetadataSanitizer.isVoiceRecording(
                "2026-10-18_205559.mp3",
                "Music/Albums"
            )
        )
        assertFalse(
            MediaMetadataSanitizer.isVoiceRecording(
                "studio-track.mp3",
                "Music/Albums"
            )
        )
    }

    @Test
    fun normalizesBurmeseAndEnglishMetadata() {
        val metadata = MediaMetadataSanitizer.sanitize(
            title = "  Hello\t မြန်မာ ",
            artist = " ARTIST  မြန်မာ ",
            album = null,
            displayName = null
        )

        assertEquals("hello မြန်မာ", metadata.normalizedTitle)
        assertEquals("artist မြန်မာ", metadata.normalizedArtist)
    }
}
