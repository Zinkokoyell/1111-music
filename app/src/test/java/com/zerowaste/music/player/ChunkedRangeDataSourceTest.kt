package com.zerowaste.music.player

import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkedRangeDataSourceTest {

    @Test
    fun bypassesNonGoogleVideoHost() {
        val payload = ByteArray(100) { it.toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "example.com",
            position = 0L,
            length = C.LENGTH_UNSET.toLong()
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(payload.size.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(1, fake.openOriginalCalls)
        assertTrue(fake.openedRanges.isEmpty())
    }

    @Test
    fun bypassesSmallBoundedRequest() {
        val payload = ByteArray(100) { it.toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr1---sn-abc.googlevideo.com",
            position = 0L,
            length = 16L
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(payload.size.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(1, fake.openOriginalCalls)
        assertTrue(fake.openedRanges.isEmpty())
    }

    @Test
    fun readsMultiChunkSequentialMatchingFullPayload() {
        val payload = ByteArray(50) { (it * 3).toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr1---sn-abc.googlevideo.com",
            position = 0L,
            length = C.LENGTH_UNSET.toLong()
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(payload.size.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(listOf(0L to 16L, 16L to 16L, 32L to 16L, 48L to 2L), fake.openedRanges)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun seeksFromNonZeroPosition() {
        val payload = ByteArray(64) { it.toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr2---sn-xyz.googlevideo.com",
            position = 20L,
            length = C.LENGTH_UNSET.toLong()
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(44L, opened)
        assertArrayEquals(payload.copyOfRange(20, 64), read)
        assertEquals(listOf(20L to 16L, 36L to 16L, 52L to 12L), fake.openedRanges)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun respectsBoundedLength() {
        val payload = ByteArray(100) { it.toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr3---sn-xyz.googlevideo.com",
            position = 10L,
            length = 35L
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(35L, opened)
        assertArrayEquals(payload.copyOfRange(10, 45), read)
        assertEquals(listOf(10L to 16L, 26L to 16L, 42L to 3L), fake.openedRanges)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun terminatesCleanlyAtEofWithoutLooping() {
        val payload = ByteArray(32) { it.toByte() }
        val fake = FakeRangeUpstream(payload, sendContentRange = false)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr4---sn-xyz.googlevideo.com",
            position = 0L,
            length = C.LENGTH_UNSET.toLong()
        )
        val read = readAll(controller)
        val extra = controller.read(ByteArray(8), 0, 8)
        controller.close()

        assertEquals(C.LENGTH_UNSET.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(C.RESULT_END_OF_INPUT, extra)
        assertTrue(fake.openedRanges.size <= 3)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun fallsBackOnceOnNon403RangeError() {
        val payload = ByteArray(40) { it.toByte() }
        val fake = FakeRangeUpstream(payload, failFirstRangeWith = 416)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open(
            scheme = "https",
            host = "rr5---sn-xyz.googlevideo.com",
            position = 0L,
            length = C.LENGTH_UNSET.toLong()
        )
        val read = readAll(controller)
        controller.close()

        assertEquals(payload.size.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(1, fake.openedRanges.size)
        assertEquals(1, fake.openOriginalCalls)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun seeksForwardAndBackwardAcrossChunkBoundariesOnSameInstance() {
        val payload = ByteArray(64) { (it * 5).toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val openedAtStart = controller.open("https", GOOGLE_HOST, 0L, C.LENGTH_UNSET.toLong())
        assertEquals(64L, openedAtStart)
        assertArrayEquals(payload.copyOfRange(0, 20), readExact(controller, 20))

        val openedForward = controller.open("https", GOOGLE_HOST, 48L, C.LENGTH_UNSET.toLong())
        assertEquals(16L, openedForward)
        assertArrayEquals(payload.copyOfRange(48, 64), readAll(controller))

        val openedBackward = controller.open("https", GOOGLE_HOST, 10L, C.LENGTH_UNSET.toLong())
        assertEquals(54L, openedBackward)
        assertArrayEquals(payload.copyOfRange(10, 64), readAll(controller))
        controller.close()

        assertEquals(
            listOf(0L to 16L, 16L to 16L, 48L to 16L, 10L to 16L, 26L to 16L, 42L to 16L, 58L to 6L),
            fake.openedRanges
        )
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun seeksNearEofWithoutInvalidChunkLengths() {
        val payload = ByteArray(64) { it.toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open("https", GOOGLE_HOST, 60L, C.LENGTH_UNSET.toLong())
        assertEquals(4L, opened)
        assertArrayEquals(payload.copyOfRange(60, 64), readAll(controller))
        assertEquals(C.RESULT_END_OF_INPUT, controller.read(ByteArray(4), 0, 4))

        val boundedOpened = controller.open("https", GOOGLE_HOST, 58L, 100L)
        assertEquals(6L, boundedOpened)
        assertArrayEquals(payload.copyOfRange(58, 64), readAll(controller))

        val atEofOpened = controller.open("https", GOOGLE_HOST, 64L, C.LENGTH_UNSET.toLong())
        assertEquals(0L, atEofOpened)
        assertEquals(C.RESULT_END_OF_INPUT, controller.read(ByteArray(4), 0, 4))
        controller.close()

        assertEquals(listOf(60L to 16L, 58L to 16L, 64L to 16L), fake.openedRanges)
        assertTrue(fake.openedRanges.all { it.second > 0L })
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun stopsOnEarlyEndOfInputMidChunk() {
        val payload = ByteArray(10) { (it + 1).toByte() }
        val fake = FakeRangeUpstream(
            data = payload,
            contentRangeTotal = "*",
            unknownOpenedLength = true,
            outOfRangeCode = 400
        )
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open("https", GOOGLE_HOST, 0L, C.LENGTH_UNSET.toLong())
        val read = readAll(controller)
        val extra = controller.read(ByteArray(4), 0, 4)
        controller.close()

        assertEquals(C.LENGTH_UNSET.toLong(), opened)
        assertArrayEquals(payload, read)
        assertEquals(C.RESULT_END_OF_INPUT, extra)
        assertEquals(listOf(0L to 16L), fake.openedRanges)
        assertEquals(1, fake.openCount)
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun resetsStateAcrossConsecutiveOpens() {
        val payload = ByteArray(100) { (it * 7).toByte() }
        val fake = FakeRangeUpstream(payload)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val first = controller.open("https", GOOGLE_HOST, 0L, C.LENGTH_UNSET.toLong())
        assertEquals(100L, first)
        assertArrayEquals(payload.copyOfRange(0, 5), readExact(controller, 5))
        assertTrue(fake.closeCount == 0 && fake.openCount == 1)

        val second = controller.open("https", GOOGLE_HOST, 50L, C.LENGTH_UNSET.toLong())
        assertEquals(50L, second)
        assertEquals(1, fake.closeCount)
        assertArrayEquals(payload.copyOfRange(50, 100), readAll(controller))
        assertEquals(C.RESULT_END_OF_INPUT, controller.read(ByteArray(4), 0, 4))

        val third = controller.open("https", GOOGLE_HOST, 10L, 30L)
        assertEquals(30L, third)
        assertArrayEquals(payload.copyOfRange(10, 40), readAll(controller))

        val fifth = controller.open("https", GOOGLE_HOST, 4L, C.LENGTH_UNSET.toLong())
        assertEquals(96L, fifth)
        assertArrayEquals(payload.copyOfRange(4, 100), readAll(controller))
        controller.close()

        assertEquals(
            listOf(
                0L to 16L,
                50L to 16L, 66L to 16L, 82L to 16L, 98L to 2L,
                10L to 16L, 26L to 14L,
                4L to 16L, 20L to 16L, 36L to 16L, 52L to 16L, 68L to 16L, 84L to 16L
            ),
            fake.openedRanges
        )
        assertEquals(fake.openCount, fake.closeCount)
    }

    @Test
    fun fallsBackOnceToUnchunkedOnSeekHttpError() {
        for (code in listOf(400, 416)) {
            val payload = ByteArray(40) { (it + 3).toByte() }
            val fake = FakeRangeUpstream(payload, failFirstRangeWith = code)
            val controller = fake.controller(chunkSizeBytes = 16L)

            val opened = controller.open("https", GOOGLE_HOST, 20L, C.LENGTH_UNSET.toLong())
            assertEquals(20L, opened)
            assertArrayEquals(payload.copyOfRange(20, 40), readAll(controller))
            assertEquals(listOf(20L to 16L), fake.openedRanges)
            assertEquals(1, fake.openOriginalCalls)

            val retryOpened = controller.open("https", GOOGLE_HOST, 8L, C.LENGTH_UNSET.toLong())
            assertEquals(32L, retryOpened)
            assertArrayEquals(payload.copyOfRange(8, 40), readAll(controller))
            controller.close()

            assertEquals(listOf(20L to 16L, 8L to 16L, 24L to 16L), fake.openedRanges)
            assertEquals(1, fake.openOriginalCalls)
            assertEquals(fake.openCount, fake.closeCount)
        }
    }

    @Test
    fun fallsBackOnceToUnchunkedOnContentRangeMismatchDuringSeek() {
        val payload = ByteArray(40) { (it + 9).toByte() }
        val fake = FakeRangeUpstream(payload, rangeStartOffset = -20)
        val controller = fake.controller(chunkSizeBytes = 16L)

        val opened = controller.open("https", GOOGLE_HOST, 20L, C.LENGTH_UNSET.toLong())
        assertEquals(20L, opened)
        assertArrayEquals(payload.copyOfRange(20, 40), readAll(controller))
        controller.close()

        assertEquals(listOf(20L to 16L), fake.openedRanges)
        assertEquals(1, fake.openOriginalCalls)
        assertEquals(fake.openCount, fake.closeCount)
    }

    private val GOOGLE_HOST = "rr1---sn-abc.googlevideo.com"

    private fun readAll(controller: ChunkedRangeDataSource.ChunkedRangeController): ByteArray {
        val out = ArrayList<Byte>()
        val buf = ByteArray(7)
        while (true) {
            val n = controller.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            for (i in 0 until n) out.add(buf[i])
        }
        return out.toByteArray()
    }

    private fun readExact(controller: ChunkedRangeDataSource.ChunkedRangeController, count: Int): ByteArray {
        val out = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val n = controller.read(out, filled, count - filled)
            if (n == C.RESULT_END_OF_INPUT) break
            filled += n
        }
        return if (filled == count) out else out.copyOf(filled)
    }

    private class FakeRangeUpstream(
        private val data: ByteArray,
        private val sendContentRange: Boolean = true,
        private var failFirstRangeWith: Int? = null,
        private val contentRangeTotal: String = data.size.toString(),
        private val unknownOpenedLength: Boolean = false,
        private val outOfRangeCode: Int = 416,
        private val rangeStartOffset: Int = 0
    ) {
        val openedRanges = mutableListOf<Pair<Long, Long>>()
        var openOriginalCalls = 0
        var openCount = 0
        var closeCount = 0

        private val dummyDataSpec: DataSpec by lazy {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
            val unsafe = field.get(null)
            val allocate = unsafeClass.getMethod("allocateInstance", Class::class.java)
            allocate.invoke(unsafe, DataSpec::class.java) as DataSpec
        }
        private var pos = 0
        private var end = 0
        private var headers: Map<String, List<String>> = emptyMap()
        private var originalStartPosition = 0

        fun controller(chunkSizeBytes: Long): ChunkedRangeDataSource.ChunkedRangeController =
            ChunkedRangeDataSource.ChunkedRangeController(
                chunkSizeBytes = chunkSizeBytes,
                openRange = ::openRange,
                openOriginal = ::openOriginal,
                readBytes = ::read,
                getHeaders = { headers },
                closeUpstream = { closeCount++ }
            )

        private fun invalidResponse(code: Int) = HttpDataSource.InvalidResponseCodeException(
            code,
            "Range error",
            null,
            emptyMap(),
            dummyDataSpec,
            ByteArray(0)
        )

        private fun openRange(position: Long, length: Long): Long {
            openCount++
            openedRanges.add(position to length)
            originalStartPosition = position.toInt()
            val failCode = failFirstRangeWith
            if (failCode != null) {
                failFirstRangeWith = null
                throw invalidResponse(failCode)
            }
            if (position >= data.size) {
                throw invalidResponse(outOfRangeCode)
            }
            pos = position.toInt()
            end = minOf(data.size, pos + length.toInt())
            headers = if (sendContentRange) {
                mapOf(
                    "Content-Range" to listOf(
                        "bytes " + (pos + rangeStartOffset) + "-" + (end - 1 + rangeStartOffset) + "/" + contentRangeTotal
                    )
                )
            } else {
                emptyMap()
            }
            return if (unknownOpenedLength) C.LENGTH_UNSET.toLong() else (end - pos).toLong()
        }

        private fun openOriginal(): Long {
            openCount++
            openOriginalCalls++
            pos = originalStartPosition
            end = data.size
            headers = emptyMap()
            return (end - pos).toLong()
        }

        private fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= end) return C.RESULT_END_OF_INPUT
            val toRead = minOf(length, end - pos)
            System.arraycopy(data, pos, buffer, offset, toRead)
            pos += toRead
            return toRead
        }
    }
}
