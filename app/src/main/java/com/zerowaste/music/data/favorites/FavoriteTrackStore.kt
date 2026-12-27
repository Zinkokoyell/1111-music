package com.zerowaste.music.data.favorites

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight SharedPreferences-backed favorite track store.
 * Avoids Room schema migrations and can be swapped to a DAO later.
 */
class FavoriteTrackStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutableFavoriteIds = MutableStateFlow(readStoredIds())
    val favoriteIds: StateFlow<Set<Long>> = mutableFavoriteIds.asStateFlow()

    fun isFavorite(trackId: Long): Boolean = mutableFavoriteIds.value.contains(trackId)

    fun toggle(trackId: Long) {
        val updated = mutableFavoriteIds.value.toMutableSet()
        if (!updated.add(trackId)) {
            updated.remove(trackId)
        }
        val snapshot = updated.toSet()
        mutableFavoriteIds.value = snapshot
        prefs.edit()
            .putStringSet(KEY_FAVORITE_IDS, snapshot.mapTo(HashSet(snapshot.size)) { it.toString() })
            .apply()
    }

    private fun readStoredIds(): Set<Long> =
        prefs.getStringSet(KEY_FAVORITE_IDS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()

    private companion object {
        const val PREFS_NAME = "favorite_tracks_prefs"
        const val KEY_FAVORITE_IDS = "favorite_track_ids"
    }
}
