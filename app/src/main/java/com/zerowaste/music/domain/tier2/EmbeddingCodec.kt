package com.zerowaste.music.domain.tier2

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object EmbeddingCodec {
    fun encode(embedding: FloatArray): ByteArray {
        if (embedding.isEmpty()) return ByteArray(0)
        val buffer = ByteBuffer
            .allocate(embedding.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (value in embedding) {
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    fun decode(blob: ByteArray): FloatArray {
        if (blob.isEmpty()) return FloatArray(0)
        require(blob.size % Float.SIZE_BYTES == 0) {
            "Invalid embedding blob size: ${blob.size}"
        }
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        val count = blob.size / Float.SIZE_BYTES
        return FloatArray(count) { buffer.getFloat() }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        if (a.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            dot += va * vb
            normA += va * va
            normB += vb * vb
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom <= 0.0) return 0.0
        return (dot / denom).coerceIn(-1.0, 1.0)
    }
}
