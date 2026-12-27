package com.zerowaste.music.domain.tier2

import android.content.Context
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaPipeTextEmbeddingProvider(
    context: Context,
    private val modelAssetPath: String = "universal_sentence_encoder.tflite"
) : TextEmbeddingProvider {

    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile
    private var embedder: TextEmbedder? = null

    @Volatile
    private var initFailed = false

    override suspend fun embed(text: String): FloatArray? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || initFailed) return null
        return withContext(Dispatchers.Default) {
            try {
                val instance = getOrCreateEmbedder() ?: return@withContext null
                val result = instance.embed(trimmed)
                result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun getOrCreateEmbedder(): TextEmbedder? {
        embedder?.let { return it }
        if (initFailed) return null
        return synchronized(lock) {
            embedder?.let { return@synchronized it }
            if (initFailed) return@synchronized null
            try {
                val baseOptions = BaseOptions.builder()
                    .setModelAssetPath(modelAssetPath)
                    .build()
                val options = TextEmbedder.TextEmbedderOptions.builder()
                    .setBaseOptions(baseOptions)
                    .setL2Normalize(true)
                    .build()
                TextEmbedder.createFromOptions(appContext, options).also {
                    embedder = it
                }
            } catch (_: Throwable) {
                initFailed = true
                null
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { embedder?.close() }
            embedder = null
        }
    }
}
