package com.devson.vedinsta.core.contract

/**
 * Platform-agnostic representation of a single media asset (image or video).
 */
data class UnifiedMediaItem(
    val mediaType: MediaType,
    val url: String,
    val sdUrl: String? = null,
    val thumbnailUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val mediaId: String? = null,
    val availableQualities: List<String> = emptyList()
)
