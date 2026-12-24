package com.devson.vedinsta.viewmodel

import androidx.compose.runtime.Immutable

/**
 * Live extraction lifecycle stages displayed on the Home hero card and morphing FAB.
 */
@Immutable
sealed interface ExtractionStage {
    data object Idle : ExtractionStage
    data object DetectingPlatform : ExtractionStage
    data class ResolvingLink(val platformName: String? = null) : ExtractionStage
    data class FetchingMedia(
        val platformName: String? = null,
        val isAntiBanDelay: Boolean = false
    ) : ExtractionStage
    data class SavingMedia(val isOpeningSelector: Boolean = false) : ExtractionStage
    data class Completed(val message: String = "Download started") : ExtractionStage
    data class Failed(val reason: String) : ExtractionStage
}

val ExtractionStage.isActive: Boolean
    get() = when (this) {
        ExtractionStage.DetectingPlatform,
        is ExtractionStage.ResolvingLink,
        is ExtractionStage.FetchingMedia,
        is ExtractionStage.SavingMedia -> true
        ExtractionStage.Idle,
        is ExtractionStage.Completed,
        is ExtractionStage.Failed -> false
    }

val ExtractionStage.stepProgress: Float
    get() = when (this) {
        ExtractionStage.Idle -> 0f
        ExtractionStage.DetectingPlatform -> 0.20f
        is ExtractionStage.ResolvingLink -> 0.45f
        is ExtractionStage.FetchingMedia -> 0.75f
        is ExtractionStage.SavingMedia -> 0.95f
        is ExtractionStage.Completed -> 1.0f
        is ExtractionStage.Failed -> 0f
    }

val ExtractionStage.displayHeadline: String
    get() = when (this) {
        ExtractionStage.Idle -> ""
        ExtractionStage.DetectingPlatform -> "Detecting platform..."
        is ExtractionStage.ResolvingLink -> if (!platformName.isNullOrBlank()) {
            "Resolving $platformName link..."
        } else {
            "Resolving link..."
        }
        is ExtractionStage.FetchingMedia -> when {
            isAntiBanDelay -> "Safely fetching media..."
            !platformName.isNullOrBlank() -> "Fetching $platformName media..."
            else -> "Fetching media..."
        }
        is ExtractionStage.SavingMedia -> if (isOpeningSelector) {
            "Preparing media preview..."
        } else {
            "Saving media..."
        }
        is ExtractionStage.Completed -> message
        is ExtractionStage.Failed -> reason
    }

val ExtractionStage.fabLabel: String
    get() = when (this) {
        ExtractionStage.Idle -> ""
        ExtractionStage.DetectingPlatform -> "Detecting..."
        is ExtractionStage.ResolvingLink -> "Resolving..."
        is ExtractionStage.FetchingMedia -> "Fetching..."
        is ExtractionStage.SavingMedia -> if (isOpeningSelector) "Preparing..." else "Saving..."
        is ExtractionStage.Completed -> "Done"
        is ExtractionStage.Failed -> "Failed"
    }
