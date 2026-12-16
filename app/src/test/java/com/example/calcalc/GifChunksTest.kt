package com.example.calcalc

import com.example.calcalc.domain.GifChunks
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as the web app's gifChunks.test.ts. */
class GifChunksTest {

    private fun gifBytes(length: Int): ByteArray = ByteArray(length) { i ->
        if (i < 6) "GIF89a"[i].code.toByte() else (i % 251).toByte()
    }

    @Test fun acceptsGif87aAndGif89aOnly() {
        assertTrue(GifChunks.hasGifSignature(gifBytes(10)))
        val g87 = gifBytes(10).also { it[4] = '7'.code.toByte() }
        assertTrue(GifChunks.hasGifSignature(g87))
        assertFalse(GifChunks.hasGifSignature(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a)))
        assertFalse(GifChunks.hasGifSignature(byteArrayOf(71, 73)))
    }

    @Test fun enforcesCapAndRejectsEmptyOrNonGif() {
        assertEquals(GifChunks.Problem.EMPTY, GifChunks.check(ByteArray(0)))
        assertNull(GifChunks.check(gifBytes(GifChunks.MAX_BYTES)))
        assertEquals(GifChunks.Problem.TOO_LARGE, GifChunks.check(gifBytes(GifChunks.MAX_BYTES + 1)))
        assertEquals(GifChunks.Problem.NOT_GIF, GifChunks.check(ByteArray(100)))
    }

    @Test fun splitsAt900kAndJoinsBack() {
        val bytes = gifBytes(GifChunks.MAX_BYTES)
        val chunks = GifChunks.split(bytes)
        assertEquals((GifChunks.MAX_BYTES + GifChunks.CHUNK_BYTES - 1) / GifChunks.CHUNK_BYTES, chunks.size)
        assertTrue(chunks.dropLast(1).all { it.size == GifChunks.CHUNK_BYTES })
        assertArrayEquals(bytes, GifChunks.join(chunks))
    }

    @Test fun oneChunkForSmallNoneForEmpty() {
        assertEquals(1, GifChunks.split(gifBytes(10)).size)
        assertEquals(0, GifChunks.split(ByteArray(0)).size)
    }

    @Test fun ordersNumericallyAndRejectsIncomplete() {
        val ids = listOf("10", "2", "0", "1", "3", "4", "5", "6", "7", "8", "9")
        assertEquals((0..10).map { it.toString() }, GifChunks.order(ids, 11) { it })
        assertNull(GifChunks.order(listOf("0", "2"), 2) { it })
        assertNull(GifChunks.order(listOf("0"), 2) { it })
        assertNull(GifChunks.order(emptyList<String>(), 0) { it })
    }
}
