package com.zerowaste.music.domain.tier3

import android.content.Context
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.text.TextNormalizer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class AliasLearningCoordinator(
    private val appendAlias: suspend (Long, String) -> Boolean,
    private val removeAlias: suspend (Long, String) -> Boolean
) {
    private val pendingAliases = mutableMapOf<Long, String>()
    private var activeTrackId: Long? = null
    private val mutableFastSkipEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val fastSkipEvents: SharedFlow<Unit> = mutableFastSkipEvents.asSharedFlow()

    fun stagePendingAlias(trackId: Long, normalizedQuery: String): Boolean {
        val alias = TextNormalizer.normalize(normalizedQuery)
        if (alias.isBlank()) return false
        pendingAliases[trackId] = alias
        if (activeTrackId == null) activeTrackId = trackId
        return true
    }

    fun onTrackDispatched(trackId: Long, query: String): Boolean =
        stagePendingAlias(trackId, query)

    suspend fun onPositionTick(positionMs: Long, durationMs: Long) {
        val trackId = activeTrackId ?: pendingAliases.keys.singleOrNull() ?: return
        onPositionTick(trackId, positionMs, durationMs)
    }

    suspend fun onPositionTick(trackId: Long, positionMs: Long, durationMs: Long) {
        activeTrackId = trackId
        if (positionMs < ALIAS_COMMIT_POSITION_MS) return
        val alias = pendingAliases.remove(trackId) ?: return
        appendAlias(trackId, alias)
    }

    suspend fun onFastSkip(positionMs: Long) {
        val trackId = activeTrackId ?: pendingAliases.keys.singleOrNull() ?: return
        onFastSkip(trackId, positionMs)
    }

    suspend fun onFastSkip(trackId: Long, positionMs: Long) {
        val alias = pendingAliases.remove(trackId) ?: return
        if (activeTrackId == trackId) activeTrackId = null
        if (positionMs < FAST_SKIP_POSITION_MS) {
            if (removeAlias(trackId, alias)) mutableFastSkipEvents.emit(Unit)
        }
    }

    fun clearPendingAliases() {
        pendingAliases.clear()
    }

    companion object {
        private const val ALIAS_COMMIT_POSITION_MS = 10_000L
        private const val FAST_SKIP_POSITION_MS = 7_000L

        @Volatile
        private var instance: AliasLearningCoordinator? = null

        fun getInstance(context: Context): AliasLearningCoordinator =
            instance ?: synchronized(this) {
                instance ?: run {
                    val trackDao = MusicDatabase.getInstance(context.applicationContext).trackDao()
                    AliasLearningCoordinator(
                        appendAlias = trackDao::appendAlias,
                        removeAlias = trackDao::removeAlias
                    ).also { instance = it }
                }
            }

        suspend fun stagePendingAlias(trackId: Long, normalizedQuery: String): Boolean =
            instance?.stagePendingAlias(trackId, normalizedQuery) ?: false
    }
}
