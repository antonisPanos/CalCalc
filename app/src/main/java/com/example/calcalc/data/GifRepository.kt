package com.example.calcalc.data

import android.util.LruCache
import com.example.calcalc.domain.GifChunks
import com.google.firebase.Firebase
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await

/**
 * Exercise GIFs kept in Firestore as ~900 KB chunks, so the project stays on the free plan
 * (data contract, "GIFs"). Mirrors the web app's `gifRepository.ts`.
 *
 * Write order: chunks, then the header, then the exercise's `gifId` / `gifUpdatedAt`; the old GIF
 * is deleted only after the exercise points at the new one. A header without all of its chunks
 * reads as no GIF.
 */
class GifRepository(
    private val uid: String,
    private val db: FirebaseFirestore = Firebase.firestore,
) {
    private val userDoc get() = db.collection("users").document(uid)
    private val gifs: CollectionReference get() = userDoc.collection("exerciseGifs")
    private fun chunks(gifId: String) = gifs.document(gifId).collection("chunks")

    /** A GIF never changes once written (a replacement gets a new id), so bytes cache by id. */
    private val cache = object : LruCache<String, ByteArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    /** Stores [bytes] as a new GIF and points the exercise at it. Returns the new GIF id. */
    suspend fun upload(
        exerciseId: String,
        bytes: ByteArray,
        previousGifId: String?,
        onProgress: (Float) -> Unit = {},
        mimeType: String = "image/gif",
    ): String {
        val gifRef = gifs.document()
        val parts = GifChunks.split(bytes)
        parts.forEachIndexed { i, part ->
            chunks(gifRef.id).document(i.toString()).set(mapOf("data" to Blob.fromBytes(part))).await()
            onProgress((i + 1f) / (parts.size + 1))
        }
        val now = System.currentTimeMillis()
        db.batch().apply {
            set(gifRef, mapOf("mimeType" to mimeType, "sizeBytes" to bytes.size, "chunkCount" to parts.size, "createdAt" to now))
            update(userDoc.collection("exercises").document(exerciseId), mapOf("gifId" to gifRef.id, "gifUpdatedAt" to now, "updatedAt" to now))
        }.commit().await()
        cache.put(gifRef.id, bytes)
        onProgress(1f)
        if (previousGifId != null && previousGifId != gifRef.id) {
            // An orphaned old GIF only costs storage; the exercise already shows the new one.
            runCatching { delete(previousGifId) }
        }
        return gifRef.id
    }

    /** Detaches the GIF from the exercise, then deletes it. */
    suspend fun remove(exerciseId: String, gifId: String) {
        val now = System.currentTimeMillis()
        userDoc.collection("exercises").document(exerciseId)
            .update(mapOf("gifId" to null, "gifUpdatedAt" to now, "updatedAt" to now)).await()
        delete(gifId)
    }

    /** Deletes the header and chunks (header first in the batch, so it reads as missing at once). */
    suspend fun delete(gifId: String) {
        val snap = chunks(gifId).get().await()
        db.batch().apply {
            delete(gifs.document(gifId))
            snap.documents.forEach { delete(it.reference) }
        }.commit().await()
        cache.remove(gifId)
    }

    /** The GIF's bytes, or null when it is missing or incomplete. */
    suspend fun load(gifId: String): ByteArray? {
        cache.get(gifId)?.let { return it }
        val header = gifs.document(gifId).get().await()
        if (!header.exists()) return null
        val chunkCount = (header.get("chunkCount") as? Number)?.toInt() ?: return null
        val snap = chunks(gifId).get().await()
        val ordered = GifChunks.order(snap.documents, chunkCount) { it.id } ?: return null
        val parts = ordered.map { (it.get("data") as? Blob)?.toBytes() ?: return null }
        return GifChunks.join(parts).also { cache.put(gifId, it) }
    }
}
