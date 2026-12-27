package com.zerowaste.music.domain.tier2

import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class EmbeddingIndexManager(
    private val trackDao: TrackDao,
    private val embeddingProvider: TextEmbeddingProvider,
    private val batchSize: Int = 16
) {
    suspend fun indexMissingEmbeddings(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int {
        val missing = withContext(Dispatchers.IO) {
            trackDao.getTracksMissingEmbedding()
        }
        if (missing.isEmpty()) {
            onProgress(0, 0)
            return 0
        }

        val total = missing.size
        var done = 0
        var indexed = 0
        onProgress(0, total)

        for (batch in missing.chunked(batchSize.coerceAtLeast(1))) {
            val encodedBatch = withContext(Dispatchers.Default) {
                batch.mapNotNull { track ->
                    val input = buildEmbeddingInput(track)
                    val vector = embeddingProvider.embed(input)
                    if (vector != null && vector.isNotEmpty()) {
                        track.id to EmbeddingCodec.encode(vector)
                    } else {
                        null
                    }
                }
            }

            if (encodedBatch.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    for ((id, blob) in encodedBatch) {
                        trackDao.updateEmbedding(id, blob)
                    }
                }
                indexed += encodedBatch.size
            }

            done += batch.size
            onProgress(done, total)
        }
        return indexed
    }

    companion object {
        fun buildEmbeddingInput(track: TrackEntity): String =
            "${track.title} - ${track.artist} (${track.album}) ${track.aliasKeywords}".trim()
    }
}
