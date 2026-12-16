package com.example.calcalc.domain

/**
 * Pure helpers for exercise GIFs stored as Firestore chunks (data contract, "GIFs"). Mirrors the
 * web app's `gifChunks.ts`.
 */
object GifChunks {
    /** At most this many bytes per chunk document (Firestore's limit is 1 MiB per document). */
    const val CHUNK_BYTES = 900_000

    /** Upload cap: 5 MB. */
    const val MAX_BYTES = 5 * 1024 * 1024

    enum class Problem { EMPTY, TOO_LARGE, NOT_GIF }

    /** True when the bytes start with the GIF87a or GIF89a signature. */
    fun hasGifSignature(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        val sig = String(bytes, 0, 6, Charsets.US_ASCII)
        return sig == "GIF87a" || sig == "GIF89a"
    }

    /** Null when the bytes can be uploaded; otherwise why not. */
    fun check(bytes: ByteArray): Problem? = when {
        bytes.isEmpty() -> Problem.EMPTY
        bytes.size > MAX_BYTES -> Problem.TOO_LARGE
        !hasGifSignature(bytes) -> Problem.NOT_GIF
        else -> null
    }

    fun message(problem: Problem): String = when (problem) {
        Problem.EMPTY -> "That file is empty."
        Problem.TOO_LARGE -> "That GIF is over 5 MB. Try a shorter or smaller one."
        Problem.NOT_GIF -> "Pick a GIF file (other image and video formats are not supported)."
    }

    fun split(bytes: ByteArray, size: Int = CHUNK_BYTES): List<ByteArray> {
        require(size > 0) { "Chunk size must be positive." }
        return (bytes.indices step size).map { bytes.copyOfRange(it, minOf(it + size, bytes.size)) }
    }

    fun join(chunks: List<ByteArray>): ByteArray {
        val out = ByteArray(chunks.sumOf { it.size })
        var offset = 0
        for (c in chunks) {
            c.copyInto(out, offset)
            offset += c.size
        }
        return out
    }

    /**
     * Orders items by their numeric id ("0", "1", … "10") and checks none is missing. Null when
     * incomplete, so a half-written GIF is never shown.
     */
    fun <T> order(items: List<T>, chunkCount: Int, idOf: (T) -> String): List<T>? {
        if (chunkCount <= 0 || items.size < chunkCount) return null
        val byIndex = HashMap<Int, T>()
        for (item in items) {
            val n = idOf(item).toIntOrNull() ?: continue
            if (n >= 0) byIndex[n] = item
        }
        return (0 until chunkCount).map { byIndex[it] ?: return null }
    }
}
