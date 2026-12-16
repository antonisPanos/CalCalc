package com.example.calcalc

import android.content.Context
import com.example.calcalc.ai.GeminiClient
import com.example.calcalc.ai.GeminiRepository
import com.example.calcalc.ai.WorkoutPrompt
import com.example.calcalc.auth.AuthRepository
import com.example.calcalc.data.ApiKeyStore
import com.example.calcalc.data.GifRepository
import com.example.calcalc.data.UserDataRepository
import com.example.calcalc.data.WorkoutRepository

/**
 * Hand-rolled dependency container. A single-user app with a handful of screens does not
 * earn a DI framework.
 */
object ServiceLocator {

    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Application context, for the few places that need one outside a composable. */
    val applicationContext: Context get() = appContext

    val authRepository: AuthRepository by lazy { AuthRepository(appContext) }

    val apiKeyStore: ApiKeyStore by lazy { ApiKeyStore(appContext) }

    val geminiRepository: GeminiRepository by lazy {
        GeminiRepository(
            api = GeminiClient.create(),
            apiKeyProvider = { apiKeyStore.currentKey() },
            moshi = GeminiClient.moshi,
            modelProvider = { apiKeyStore.currentModel() },
        )
    }

    @Volatile private var cachedRepo: Pair<String, UserDataRepository>? = null

    /**
     * Only valid inside the signed-in part of the UI tree; the sign-in gate guarantees a uid
     * before any screen that needs data is composed.
     */
    fun userRepository(): UserDataRepository {
        val uid = authRepository.currentUid
            ?: error("No signed-in user; a data screen was shown outside the sign-in gate.")
        cachedRepo?.let { (cachedUid, repo) -> if (cachedUid == uid) return repo }
        return UserDataRepository(uid).also { cachedRepo = uid to it }
    }

    /** The routine builder's prompt, read once from the shared `workout-prompt.json` asset. */
    val workoutPrompt: WorkoutPrompt by lazy {
        val json = appContext.assets.open(WorkoutPrompt.ASSET_NAME).bufferedReader().use { it.readText() }
        WorkoutPrompt.parse(json, GeminiClient.moshi)
    }

    @Volatile private var cachedWorkoutRepo: Pair<String, WorkoutRepository>? = null

    /** Same contract as [userRepository]: only inside the signed-in part of the UI tree. */
    fun workoutRepository(): WorkoutRepository {
        val uid = authRepository.currentUid
            ?: error("No signed-in user; a data screen was shown outside the sign-in gate.")
        cachedWorkoutRepo?.let { (cachedUid, repo) -> if (cachedUid == uid) return repo }
        return WorkoutRepository(uid).also { cachedWorkoutRepo = uid to it }
    }

    @Volatile private var cachedGifRepo: Pair<String, GifRepository>? = null

    /** Exercise GIFs; same contract as [workoutRepository]. */
    fun gifRepository(): GifRepository {
        val uid = authRepository.currentUid
            ?: error("No signed-in user; a data screen was shown outside the sign-in gate.")
        cachedGifRepo?.let { (cachedUid, repo) -> if (cachedUid == uid) return repo }
        return GifRepository(uid).also { cachedGifRepo = uid to it }
    }
}
