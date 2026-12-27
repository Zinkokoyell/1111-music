package com.zerowaste.music.domain.tier2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingCodecTest {

    @Test
    fun encodeAndDecodeRoundTripPreservesFloats() {
        val original = floatArrayOf(0.25f, -0.5f, 1.0f, 0.0f, -0.125f)
        val encoded = EmbeddingCodec.encode(original)
        assertEquals(original.size * Float.SIZE_BYTES, encoded.size)

        val decoded = EmbeddingCodec.decode(encoded)
        assertArrayEquals(original, decoded, 1e-6f)
    }

    @Test
    fun encodeAndDecodeEmptyArray() {
        val encoded = EmbeddingCodec.encode(FloatArray(0))
        assertEquals(0, encoded.size)

        val decoded = EmbeddingCodec.decode(encoded)
        assertEquals(0, decoded.size)
    }

    @Test
    fun cosineSimilarityHandlesIdenticalOrthogonalOppositeAndMismatched() {
        val a = floatArrayOf(1f, 0f)
        val b = floatArrayOf(0f, 1f)
        val c = floatArrayOf(-1f, 0f)

        assertEquals(1.0, EmbeddingCodec.cosineSimilarity(a, a), 1e-6)
        assertEquals(0.0, EmbeddingCodec.cosineSimilarity(a, b), 1e-6)
        assertEquals(-1.0, EmbeddingCodec.cosineSimilarity(a, c), 1e-6)
        assertEquals(0.0, EmbeddingCodec.cosineSimilarity(a, floatArrayOf(1f)), 1e-6)
    }
}
