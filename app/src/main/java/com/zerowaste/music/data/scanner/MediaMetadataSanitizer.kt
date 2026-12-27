package com.zerowaste.music.data.scanner

import com.zerowaste.music.core.text.TextNormalizer
import java.util.Locale

data class SanitizedMediaMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val normalizedTitle: String,
    val normalizedArtist: String
)

object MediaMetadataSanitizer {
    private val supportedExtensions = setOf(".mp3", ".m4a", ".wav", ".flac")
    private val supportedMimeTypes = setOf(
        "audio/mpeg",
        "audio/mp4",
        "audio/x-m4a",
        "audio/wav",
        "audio/x-wav",
        "audio/flac",
        "audio/x-flac"
    )
    private val recordingDirectories = setOf("recordings", "callrecordings", "voice recorder")
    private val timestampedRecordingName = Regex("""^\d{8}_\d{6}""")

    fun sanitize(
        title: String?,
        artist: String?,
        album: String?,
        displayName: String?
    ): SanitizedMediaMetadata {
        val safeTitle = title.takeUnlessUnknown()
            ?: displayName?.substringBeforeLast('.', displayName)?.trim()?.takeIf(String::isNotEmpty)
            ?: "Unknown Title"
        val safeArtist = artist.takeUnlessUnknown() ?: "Unknown Artist"
        val safeAlbum = album.takeUnlessUnknown() ?: "Unknown Album"

        return SanitizedMediaMetadata(
            title = safeTitle,
            artist = safeArtist,
            album = safeAlbum,
            normalizedTitle = TextNormalizer.normalize(safeTitle),
            normalizedArtist = TextNormalizer.normalize(safeArtist)
        )
    }

    fun isSupportedAudio(displayName: String?, mimeType: String?): Boolean {
        val extension = displayName
            ?.substringAfterLast('.', "")
            ?.let { ".$it".lowercase(Locale.ROOT) }
        if (extension in supportedExtensions) return true

        return mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT) in supportedMimeTypes
    }

    fun isVoiceRecording(displayName: String?, path: String?): Boolean {
        if (displayName?.let(timestampedRecordingName::containsMatchIn) == true) return true

        return path
            ?.split('/', '\\')
            ?.any { it.trim().lowercase(Locale.ROOT) in recordingDirectories }
            ?: false
    }

    private fun String?.takeUnlessUnknown(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
}
