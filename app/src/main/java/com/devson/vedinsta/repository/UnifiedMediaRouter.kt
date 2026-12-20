package com.devson.vedinsta.repository

import android.content.Context
import android.util.Log
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.UnifiedPostResult
import com.devson.vedinsta.nativeengine.NativeEngine
import com.devson.vedinsta.plugin.AppHostBridge
import com.devson.vedinsta.plugin.DynamicExtractorLoader
import com.devson.vedinsta.plugin.EngineRuntimeStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Central platform-agnostic router that parses noisy Share Sheet text, identifies the target
 * social media platform, and delegates extraction to the matching [PlatformExtractor].
 *
 * Operates as a process-wide singleton via [getInstance] / [createDefault] so hot-swapped
 * `.dex` extractors and cold-start plugin loading apply uniformly across the entire app.
 */
class UnifiedMediaRouter(
    extractors: List<PlatformExtractor>,
    private val appContext: Context? = null
) {

    @Volatile
    private var activeExtractors: List<PlatformExtractor> = extractors

    private val bundledExtractors: List<PlatformExtractor> = extractors

    @Volatile
    private var activeLoadedVersion: Int = 0

    @Volatile
    private var activeClassLoaderName: String = "PathClassLoader (Bundled)"

    private val loadMutex = Mutex()
    private val initialLoadComplete = CompletableDeferred<Unit>()

    private val _runtimeStatus = MutableStateFlow(
        EngineRuntimeStatus(
            nativeEngineActive = NativeEngine.isAvailable
        )
    )
    val runtimeStatus: StateFlow<EngineRuntimeStatus> = _runtimeStatus.asStateFlow()

    companion object {
        private const val TAG = "UnifiedMediaRouter"
        private val URL_REGEX = Regex("""(https?://[^\s]+)""", RegexOption.IGNORE_CASE)
        private val TRAILING_PUNCTUATION = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'')

        @Volatile
        private var instance: UnifiedMediaRouter? = null

        fun getInstance(context: Context): UnifiedMediaRouter {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext
                    val bundled = DynamicExtractorLoader.createBundledExtractors(appCtx)
                    val loader = DynamicExtractorLoader(appCtx)
                    val diskVersion = loader.getInstalledVersionOnDisk()
                    val diskName = loader.getInstalledVersionName()
                    UnifiedMediaRouter(extractors = bundled, appContext = appCtx).also { router ->
                        router._runtimeStatus.value = EngineRuntimeStatus(
                            installedVersionOnDisk = diskVersion,
                            installedVersionName = diskName,
                            activeLoadedVersionInMemory = 0,
                            isDynamicActive = false,
                            classLoaderName = appCtx.classLoader.javaClass.simpleName,
                            needsRestart = diskVersion > 0,
                            lastLoadError = null,
                            nativeEngineActive = NativeEngine.isAvailable
                        )
                        instance = router
                    }
                }
            }
        }

        fun createDefault(context: Context): UnifiedMediaRouter = getInstance(context)

        fun updateGlobalExtractors(newExtractors: List<PlatformExtractor>) {
            if (newExtractors.isNotEmpty()) {
                instance?.swapExtractors(newExtractors)
            }
        }

        fun resetGlobalExtractors() {
            val router = instance ?: return
            router.resetToBundled()
        }
    }

    /**
     * Atomically replaces the active extractor list at runtime (e.g., after loading a dynamic `.dex`).
     */
    fun swapExtractors(
        newExtractors: List<PlatformExtractor>,
        version: Int = activeLoadedVersion,
        classLoaderName: String = activeClassLoaderName,
        lastError: String? = null
    ) {
        if (newExtractors.isNotEmpty()) {
            activeExtractors = newExtractors
            activeLoadedVersion = version
            activeClassLoaderName = classLoaderName
            refreshRuntimeStatus(lastError = lastError)
        }
    }

    fun resetToBundled(lastError: String? = null) {
        activeExtractors = bundledExtractors
        activeLoadedVersion = 0
        activeClassLoaderName = appContext?.classLoader?.javaClass?.simpleName ?: "PathClassLoader"
        refreshRuntimeStatus(lastError = lastError)
    }

    fun refreshRuntimeStatus(lastError: String? = _runtimeStatus.value.lastLoadError) {
        val ctx = appContext
        val loader = ctx?.let { DynamicExtractorLoader(it) }
        val diskVersion = loader?.getInstalledVersionOnDisk() ?: activeLoadedVersion
        val diskName = loader?.getInstalledVersionName().orEmpty()
        _runtimeStatus.value = EngineRuntimeStatus(
            installedVersionOnDisk = diskVersion,
            installedVersionName = diskName,
            activeLoadedVersionInMemory = activeLoadedVersion,
            isDynamicActive = activeLoadedVersion > 0,
            classLoaderName = activeClassLoaderName,
            needsRestart = diskVersion > 0 && diskVersion != activeLoadedVersion,
            lastLoadError = lastError,
            nativeEngineActive = NativeEngine.isAvailable
        )
    }

    /**
     * Loads and activates the latest verified dynamic `.dex` plugin on [Dispatchers.IO] without
     * blocking the main thread. Returns the loaded plugin version (0 if bundled fallback is used).
     */
    suspend fun loadDynamicPluginIfAvailable(context: Context): Int = withContext(Dispatchers.IO) {
        loadMutex.withLock {
            try {
                val appCtx = context.applicationContext
                val loader = DynamicExtractorLoader(appCtx)
                val bridge = AppHostBridge(appCtx)
                val result = loader.loadActiveExtractorsDetailed(bridge)
                if (result.version > 0 && result.extractors.isNotEmpty()) {
                    swapExtractors(
                        newExtractors = result.extractors,
                        version = result.version,
                        classLoaderName = result.classLoaderName,
                        lastError = null
                    )
                } else {
                    resetToBundled(lastError = result.error)
                }
                result.version
            } finally {
                if (!initialLoadComplete.isCompleted) {
                    initialLoadComplete.complete(Unit)
                }
            }
        }
    }

    /**
     * Returns the currently active extractor descriptors for diagnostics/testing.
     */
    fun getActiveExtractorSummary(): List<Pair<MediaPlatform, String>> {
        return activeExtractors.map { it.platform to it.javaClass.name }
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
     * Awaits cold-start `.dex` loading if in progress, and automatically reverts to bundled
     * extractors on [LinkageError] / [NoSuchMethodError].
     */
    suspend fun extractMedia(rawText: String): UnifiedPostResult {
        if (!initialLoadComplete.isCompleted) {
            appContext?.let { ctx ->
                loadDynamicPluginIfAvailable(ctx)
            } ?: initialLoadComplete.complete(Unit)
        }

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
            resetToBundled(lastError = "LinkageError: ${e.message}")
            val fallbackExtractor = bundledExtractors.firstOrNull { it.canHandle(targetUrl) }
                ?: throw ExtractionException.UnsupportedUrl(targetUrl)
            fallbackExtractor.extract(targetUrl)
        }
    }
}
