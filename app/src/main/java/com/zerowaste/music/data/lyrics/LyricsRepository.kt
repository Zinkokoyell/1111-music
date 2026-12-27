package com.zerowaste.music.data.lyrics

import android.content.Context
import android.util.Log
import com.zerowaste.music.core.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class LyricsRepository(context: Context) {
    private val cacheStore = LyricsCacheStore(context.applicationContext)
    private val client = LrcLibClient()

    suspend fun getLyrics(track: TrackEntity): LyricsResult {
        val cached = try {
            withContext(Dispatchers.IO) { cacheStore.read(track.id) }
        } catch (exception: IOException) {
            Log.w(TAG, "Unable to read cached lyrics for track ${track.id}.", exception)
            null
        }
        if (cached != null) return cached
        if (cacheStore.isNotFoundCached(track.id)) return LyricsResult.NotFound

        val result = client.fetch(track) ?: return LyricsResult.NotFound
        when (result) {
            is LyricsResult.Synced, is LyricsResult.Plain -> try {
                withContext(Dispatchers.IO) { cacheStore.write(track.id, result) }
            } catch (exception: IOException) {
                Log.w(TAG, "Unable to cache lyrics for track ${track.id}.", exception)
            } catch (exception: IllegalStateException) {
                Log.w(TAG, "Unable to create the lyrics cache for track ${track.id}.", exception)
            }
            LyricsResult.NotFound -> cacheStore.cacheNotFound(track.id)
            LyricsResult.Loading -> Unit
        }
        return result
    }

    private companion object {
        const val TAG = "LyricsRepository"
    }
}
