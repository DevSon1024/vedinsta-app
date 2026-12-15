package com.devson.vedinsta.core.contract

/**
 * Platform-agnostic result returned by a [PlatformExtractor] for a single post or reel.
 */
data class UnifiedPostResult(
    val platform: MediaPlatform,
    val sourceUrl: String,
    val resolvedUrl: String,
    val postId: String,
    val author: String,
    val caption: String,
    val media: List<UnifiedMediaItem>,
    val requiresAuth: Boolean = false
)
