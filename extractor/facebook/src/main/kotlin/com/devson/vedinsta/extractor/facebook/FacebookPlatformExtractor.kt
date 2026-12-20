package com.devson.vedinsta.extractor.facebook

import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.HostBridge
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.ScriptScanner
import com.devson.vedinsta.core.contract.UnifiedPostResult
import okhttp3.OkHttpClient
import java.net.URI

/**
 * [PlatformExtractor] implementation for public Facebook posts, photos, carousels, videos, and reels.
 */
class FacebookPlatformExtractor(
    private val client: OkHttpClient = FacebookPublicExtractor.createClient(),
    private val cookieProvider: () -> Pair<String, String>? = { null },
    private val scriptScanner: ScriptScanner? = null
) : PlatformExtractor {

    constructor(bridge: HostBridge) : this(
        client = FacebookPublicExtractor.createClient(),
        cookieProvider = { bridge.getFacebookSession() },
        scriptScanner = object : ScriptScanner {
            override val isAvailable: Boolean = true

            override suspend fun extractDataSjsScripts(html: String): List<String>? =
                bridge.extractDataSjsScripts(html)

            override suspend fun extractMetaTag(html: String, propertyName: String): String? =
                bridge.extractMetaTag(html, propertyName)
        }
    )

    override val platform: MediaPlatform = MediaPlatform.FACEBOOK

    override fun canHandle(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false

        val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val host = try {
            URI(normalized).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }

        return host == "facebook.com" ||
            host.endsWith(".facebook.com") ||
            host == "fb.watch" ||
            host.endsWith(".fb.watch") ||
            host == "fb.com" ||
            host.endsWith(".fb.com")
    }

    override fun extractCanonicalId(url: String): String? {
        return FacebookPublicExtractor.extractTargetIdFromUrl(url)
    }

    override suspend fun extract(url: String): UnifiedPostResult {
        if (!canHandle(url)) {
            throw ExtractionException.UnsupportedUrl(url)
        }
        return try {
            FacebookPublicExtractor.extract(
                url = url,
                client = client,
                scriptScanner = scriptScanner
            )
        } catch (e: ExtractionException.AuthRequired) {
            val session = cookieProvider()
            if (session != null) {
                FacebookPublicExtractor.extract(
                    url = url,
                    cookieHeader = session.first,
                    userAgent = session.second,
                    client = client,
                    scriptScanner = scriptScanner
                )
            } else {
                throw e
            }
        }
    }
}
