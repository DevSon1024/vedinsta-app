package com.devson.vedinsta.repository

import android.content.Context
import android.util.Log
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.UnifiedPostResult
import com.devson.vedinsta.plugin.AppHostBridge
import com.devson.vedinsta.plugin.DynamicExtractorLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Central platform-agnostic router that parses noisy Share Sheet text, identifies the target
 * social media platform, and delegates extraction to the matching [PlatformExtractor].
 * Supports hot-swapping extractors at runtime with automatic fallback to bundled extractors.
 */
class UnifiedMediaRouter(
    extractors: List<PlatformExtractor>
) {

    @Volatile
    private var activeExtractors: List<PlatformExtractor> = extractors

    private val bundledExtractors: List<PlatformExtractor> = extractors

    companion object {
        private const val TAG = "UnifiedMediaRouter"
        private val URL_REGEX = Regex("""(https?://[^\s]+)""", RegexOption.IGNORE_CASE)
        private val TRAILING_PUNCTUATION = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'')

        @Volatile
        private var globalDynamicExtractors: List<PlatformExtractor>? = null

        fun updateGlobalExtractors(newExtractors: List<PlatformExtractor>) {
            if (newExtractors.isNotEmpty()) {
                globalDynamicExtractors = newExtractors
            }
        }

        fun resetGlobalExtractors() {
            globalDynamicExtractors = null
        }

        fun createDefault(context: Context): UnifiedMediaRouter {
            val appContext = context.applicationContext
            val bundled = DynamicExtractorLoader.createBundledExtractors(appContext)
            val router = UnifiedMediaRouter(extractors = bundled)
            globalDynamicExtractors?.let { router.swapExtractors(it) }
            return router
        }
    }

    /**
     * Atomically replaces the active extractor list at runtime (e.g., after loading a dynamic `.dex`).
     */
    fun swapExtractors(newExtractors: List<PlatformExtractor>) {
        if (newExtractors.isNotEmpty()) {
            activeExtractors = newExtractors
        }
    }

    /**
     * Loads and activates the latest verified dynamic `.dex` plugin on [Dispatchers.IO] without
     * blocking the main thread. Returns the loaded plugin version (0 if bundled fallback is used).
     */
    suspend fun loadDynamicPluginIfAvailable(context: Context): Int = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val loader = DynamicExtractorLoader(appContext)
        val bridge = AppHostBridge(appContext)
        val (version, loaded) = loader.loadActiveExtractors(bridge)
        if (version > 0 && loaded.isNotEmpty()) {
            swapExtractors(loaded)
        }
        version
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
        return activeExtractors.firstOrNull { it.canHandle(target) }?.platform ?: MediaPlatform.UNKNOWN
    }

    /**
     * Extracts the canonical post/video ID for duplicate detection in Room DB.
     */
    fun getCanonicalId(rawText: String): String? {
        val target = extractFirstUrl(rawText) ?: rawText.trim()
        if (target.isEmpty()) return null
        val extractor = activeExtractors.firstOrNull { it.canHandle(target) } ?: return null
        return extractor.extractCanonicalId(target)
    }

    /**
     * Routes the input text/URL to the matching [PlatformExtractor] or throws
     * [ExtractionException.UnsupportedUrl] if no registered extractor supports it.
     * Automatically reverts to bundled extractors and retries once on [LinkageError] / [NoSuchMethodError].
     */
    suspend fun extractMedia(rawText: String): UnifiedPostResult {
        val targetUrl = extractFirstUrl(rawText)
            ?: rawText.trim().takeIf { it.isNotEmpty() }
            ?: throw ExtractionException.UnsupportedUrl(rawText)

        val currentExtractors = activeExtractors
        val extractor = currentExtractors.firstOrNull { it.canHandle(targetUrl) }
            ?: throw ExtractionException.UnsupportedUrl(targetUrl)

        return try {
            extractor.extract(targetUrl)
        } catch (e: LinkageError) {
            Log.e(TAG, "Dynamic extractor linkage error, reverting to bundled extractors", e)
            activeExtractors = bundledExtractors
            val fallbackExtractor = bundledExtractors.firstOrNull { it.canHandle(targetUrl) }
                ?: throw ExtractionException.UnsupportedUrl(targetUrl)
            fallbackExtractor.extract(targetUrl)
        }
    }
}
