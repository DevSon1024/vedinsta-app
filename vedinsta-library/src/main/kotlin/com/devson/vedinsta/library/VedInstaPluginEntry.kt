package com.devson.vedinsta.library

import com.devson.vedinsta.core.contract.ExtractorPlugin
import com.devson.vedinsta.core.contract.HostBridge
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.extractor.facebook.FacebookPlatformExtractor
import com.devson.vedinsta.library.instagram.InstagramPlatformExtractor

/**
 * Dynamic DEX plugin entry point exposing Instagram and Facebook extractors.
 */
class VedInstaPluginEntry : ExtractorPlugin {
    override val pluginVersion: Int = 5
    override val minContractVersion: Int = 1

    override fun createExtractors(bridge: HostBridge): List<PlatformExtractor> {
        return listOf(
            InstagramPlatformExtractor(bridge),
            FacebookPlatformExtractor(bridge)
        )
    }
}
