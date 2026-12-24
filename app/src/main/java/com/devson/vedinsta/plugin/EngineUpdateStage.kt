package com.devson.vedinsta.plugin

import androidx.compose.runtime.Immutable

/**
 * Granular lifecycle stages for checking, downloading, verifying, and hot-swapping
 * the dynamic extractor `.dex` engine.
 */
@Immutable
sealed interface EngineUpdateStage {
    data object Idle : EngineUpdateStage
    data object CheckingManifest : EngineUpdateStage
    data object ValidatingContract : EngineUpdateStage
    data class DownloadingDex(val progress: Float? = null) : EngineUpdateStage
    data object VerifyingChecksum : EngineUpdateStage
    data object SecuringPluginFile : EngineUpdateStage
    data object LoadingClassLoader : EngineUpdateStage
    data object HotSwappingEngine : EngineUpdateStage
    data class Completed(val versionLabel: String) : EngineUpdateStage
    data object UpToDate : EngineUpdateStage
    data class Failed(val reason: String) : EngineUpdateStage
}

val EngineUpdateStage.isBusy: Boolean
    get() = when (this) {
        EngineUpdateStage.CheckingManifest,
        EngineUpdateStage.ValidatingContract,
        is EngineUpdateStage.DownloadingDex,
        EngineUpdateStage.VerifyingChecksum,
        EngineUpdateStage.SecuringPluginFile,
        EngineUpdateStage.LoadingClassLoader,
        EngineUpdateStage.HotSwappingEngine -> true
        EngineUpdateStage.Idle,
        is EngineUpdateStage.Completed,
        EngineUpdateStage.UpToDate,
        is EngineUpdateStage.Failed -> false
    }

val EngineUpdateStage.buttonLabel: String
    get() = when (this) {
        EngineUpdateStage.Idle -> "Check for Updates"
        EngineUpdateStage.CheckingManifest -> "Checking for updates..."
        EngineUpdateStage.ValidatingContract -> "Validating compatibility..."
        is EngineUpdateStage.DownloadingDex -> if (progress != null) {
            "Downloading engine ${(progress.coerceIn(0f, 1f) * 100).toInt()}%..."
        } else {
            "Downloading engine..."
        }
        EngineUpdateStage.VerifyingChecksum -> "Verifying SHA-256..."
        EngineUpdateStage.SecuringPluginFile -> "Securing plugin file..."
        EngineUpdateStage.LoadingClassLoader -> "Loading DexClassLoader..."
        EngineUpdateStage.HotSwappingEngine -> "Hot-swapping engine..."
        is EngineUpdateStage.Completed -> "Updated to $versionLabel"
        EngineUpdateStage.UpToDate -> "Engine is up to date"
        is EngineUpdateStage.Failed -> "Check for Updates"
    }
