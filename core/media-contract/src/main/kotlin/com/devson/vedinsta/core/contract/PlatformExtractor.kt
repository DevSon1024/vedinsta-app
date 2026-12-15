package com.devson.vedinsta.core.contract

/**
 * Contract implemented by each isolated platform extraction module (e.g. Instagram, Facebook).
 */
interface PlatformExtractor {
    val platform: MediaPlatform

    fun canHandle(url: String): Boolean

    fun extractCanonicalId(url: String): String?

    suspend fun extract(url: String): UnifiedPostResult
}
