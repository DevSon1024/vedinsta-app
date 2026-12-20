package com.devson.vedinsta.core.contract

/**
 * Versioned entry point implemented by dynamically loaded .dex extractor plugins.
 */
interface ExtractorPlugin {
    val pluginVersion: Int
    val minContractVersion: Int
    fun createExtractors(bridge: HostBridge): List<PlatformExtractor>
}
