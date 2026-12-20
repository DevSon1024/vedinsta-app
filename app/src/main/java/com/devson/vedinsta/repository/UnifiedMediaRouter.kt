package com.devson.vedinsta.repository

import android.content.Context
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.ScriptScanner
import com.devson.vedinsta.core.contract.UnifiedPostResult
import com.devson.vedinsta.extractor.InstagramPlatformExtractor
import com.devson.vedinsta.extractor.facebook.FacebookPlatformExtractor
import com.devson.vedinsta.extractor.facebook.FacebookPublicExtractor
import com.devson.vedinsta.nativeengine.NativeEngine

/**
 * Central platform-agnostic router that parses noisy Share Sheet text, identifies the target
 * social media platform, and delegates extraction to the matching [PlatformExtractor].
 */
class UnifiedMediaRouter(
    private val extractors: List<PlatformExtractor>
) {

    companion object {
        private val URL_REGEX = Regex("""(https?://[^\s]+)""", RegexOption.IGNORE_CASE)
        private val TRAILING_PUNCTUATION = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'')

        fun createDefault(context: Context): UnifiedMediaRouter {
            val appContext = context.applicationContext
            val securePrefs = SecurePreferences(appContext)
            return UnifiedMediaRouter(
                extractors = listOf(
                    InstagramPlatformExtractor(appContext),
                    FacebookPlatformExtractor(
                        cookieProvider = {
                            if (securePrefs.hasValidFacebookSession() && securePrefs.isFacebookSessionActive()) {
                                val cookies = securePrefs.getFacebookCookies()
                                val ua = securePrefs.getFacebookUserAgent() ?: FacebookPublicExtractor.USER_AGENT
                                if (!cookies.isNullOrBlank()) cookies to ua else null
                            } else {
                                null
                            }
                        },
                        scriptScanner = object : ScriptScanner {
                            override val isAvailable: Boolean
                                get() = NativeEngine.isAvailable

                            override suspend fun extractDataSjsScripts(html: String): List<String>? =
                                NativeEngine.extractDataSjsScripts(html)

                            override suspend fun extractMetaTag(html: String, propertyName: String): String? =
                                NativeEngine.extractMetaTag(html, propertyName)
                        }
                    )
                )
            )
        }
    }

    /**
     * Extracts the first HTTP/HTTPS URL from noisy Share Sheet text and strips trailing punctuation.
     */
    fun extractFirstUrl(rawText: String): String? {
        val match = URL_REGEX.find(rawText.trim()) ?: return null
        val cleaned = match.value.trimEnd(*TRAILING_PUNCTUATION)
        return cleaned.takeIf { it.isNotEmpty() }
    }

    /**
     * Detects which [MediaPlatform] handles the given URL or Share Sheet text.
     */
    fun detectPlatform(rawText: String): MediaPlatform {
        val target = extractFirstUrl(rawText) ?: rawText.trim()
        if (target.isEmpty()) return MediaPlatform.UNKNOWN
        return extractors.firstOrNull { it.canHandle(target) }?.platform ?: MediaPlatform.UNKNOWN
    }

    /**
     * Extracts the canonical post/video ID for duplicate detection in Room DB.
     */
    fun getCanonicalId(rawText: String): String? {
        val target = extractFirstUrl(rawText) ?: rawText.trim()
        if (target.isEmpty()) return null
        val extractor = extractors.firstOrNull { it.canHandle(target) } ?: return null
        return extractor.extractCanonicalId(target)
    }

    /**
     * Routes the input text/URL to the matching [PlatformExtractor] or throws
     * [ExtractionException.UnsupportedUrl] if no registered extractor supports it.
     */
    suspend fun extractMedia(rawText: String): UnifiedPostResult {
        val targetUrl = extractFirstUrl(rawText)
            ?: rawText.trim().takeIf { it.isNotEmpty() }
            ?: throw ExtractionException.UnsupportedUrl(rawText)

        val extractor = extractors.firstOrNull { it.canHandle(targetUrl) }
            ?: throw ExtractionException.UnsupportedUrl(targetUrl)

        return extractor.extract(targetUrl)
    }
}
