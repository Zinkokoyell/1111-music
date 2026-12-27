package com.zerowaste.music.data.lyrics

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class LyricsCacheStore(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "lyrics")

    fun read(trackId: Long): LyricsResult? {
        val syncedFile = cacheFile(trackId, "lrc")
        if (syncedFile.isFile) {
            val lines = LrcParser.parse(syncedFile.readText())
            if (lines.isNotEmpty()) return LyricsResult.Synced(lines)
        }

        val plainFile = cacheFile(trackId, "txt")
        if (plainFile.isFile) {
            val text = plainFile.readText().trim()
            if (text.isNotBlank()) return LyricsResult.Plain(text)
        }
        return null
    }

    fun write(trackId: Long, lyrics: LyricsResult) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create lyrics cache directory.")
        }

        when (lyrics) {
            is LyricsResult.Synced -> {
                if (lyrics.lines.isEmpty()) return
                deleteCacheFile(trackId, "txt")
                cacheFile(trackId, "lrc").writeText(
                    lyrics.lines.joinToString("\n") { line ->
                        val minutes = line.timeMs / 60_000L
                        val seconds = line.timeMs / 1_000L % 60L
                        val millis = line.timeMs % 1_000L
                        String.format(
                            Locale.US,
                            "[%02d:%02d.%03d]%s",
                            minutes,
                            seconds,
                            millis,
                            line.text
                        )
                    }
                )
            }
            is LyricsResult.Plain -> {
                if (lyrics.text.isBlank()) return
                deleteCacheFile(trackId, "lrc")
                cacheFile(trackId, "txt").writeText(lyrics.text)
            }
            LyricsResult.Loading, LyricsResult.NotFound -> Unit
        }
    }

    fun isNotFoundCached(trackId: Long): Boolean = trackId in negativeCache

    fun cacheNotFound(trackId: Long) {
        negativeCache.add(trackId)
    }

    private fun cacheFile(trackId: Long, extension: String) =
        File(directory, "$trackId.$extension")

    private fun deleteCacheFile(trackId: Long, extension: String) {
        val file = cacheFile(trackId, extension)
        if (file.exists() && !file.delete()) {
            throw IOException("Unable to replace cached lyrics file.")
        }
    }

    private companion object {
        val negativeCache = ConcurrentHashMap.newKeySet<Long>()
    }
}
