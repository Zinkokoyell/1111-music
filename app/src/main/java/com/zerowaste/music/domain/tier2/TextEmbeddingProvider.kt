package com.zerowaste.music.domain.tier2

interface TextEmbeddingProvider {
    suspend fun embed(text: String): FloatArray?
    fun close() {}
}
