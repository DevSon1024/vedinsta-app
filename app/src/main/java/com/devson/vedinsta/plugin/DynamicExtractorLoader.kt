package com.devson.vedinsta.plugin

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.devson.vedinsta.core.contract.CURRENT_CONTRACT_VERSION
import com.devson.vedinsta.core.contract.ExtractorPlugin
import com.devson.vedinsta.core.contract.HostBridge
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.ScriptScanner
import com.devson.vedinsta.extractor.InstagramPlatformExtractor
import com.devson.vedinsta.extractor.facebook.FacebookPlatformExtractor
import com.devson.vedinsta.extractor.facebook.FacebookPublicExtractor
import com.devson.vedinsta.nativeengine.NativeEngine
import com.devson.vedinsta.repository.SecurePreferences
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages verification, Android 14+ read-only installation, and dynamic loading of
 * `extractors_v{version}.dex` plugins with automatic fallback to bundled extractors.
 */
class DynamicExtractorLoader(context: Context) {

    data class LoadResult(
        val version: Int,
        val extractors: List<PlatformExtractor>,
        val classLoaderName: String,
        val error: String? = null
    )

    companion object {
        private const val TAG = "DynamicExtractorLoader"
        private const val PLUGINS_DIR = "extractor_plugins"
        private const val DEX_PREFIX = "extractors_v"
        private const val DEX_SUFFIX = ".dex"
        private const val ENTRY_CLASS_NAME = "com.devson.vedinsta.library.VedInstaPluginEntry"

        val BUNDLED_ENGINE_VERSION: Int
            get() = com.devson.vedinsta.BuildConfig.BUNDLED_ENGINE_VERSION
        const val PREFS_NAME = "VedInstaExtractorPluginPrefs"
        const val KEY_VERSION_CODE = "active_plugin_version_code"
        const val KEY_VERSION_NAME = "active_plugin_version_name"
        const val KEY_DEX_PATH = "active_plugin_dex_path"
        private const val KEY_LAST_CODE_CACHE_VERSION = "last_code_cache_version"

        private val VERSION_REGEX = Regex("""extractors_v(\d+)\.dex""")

        fun createBundledExtractors(context: Context): List<PlatformExtractor> {
            val appContext = context.applicationContext
            val securePrefs = SecurePreferences(appContext)
            return listOf(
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
        }
    }

    private val appContext = context.applicationContext
    private val pluginDir = File(appContext.filesDir, PLUGINS_DIR)
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getInstalledVersionOnDisk(): Int {
        val persisted = prefs.getInt(KEY_VERSION_CODE, 0)
        if (persisted > 0) {
            val persistedPath = prefs.getString(KEY_DEX_PATH, null)
            if (!persistedPath.isNullOrBlank() && File(persistedPath).exists()) {
                return persisted
            }
        }
        val latest = findLatestPluginFile() ?: return 0
        val match = VERSION_REGEX.matchEntire(latest.name)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun getInstalledVersionName(): String = prefs.getString(KEY_VERSION_NAME, "").orEmpty()

    /**
     * Verifies [tempFile] against [expectedSha256] using [NativeEngine.sha256File], moves it into
     * `filesDir/extractor_plugins/extractors_v{version}.dex`, marks it read-only (required by
     * Android 14+ `DexClassLoader`), clears stale `codeCacheDir` artifacts, performs a dry-run
     * instantiation of `VedInstaPluginEntry`, and synchronously persists metadata via `commit()`.
     */
    suspend fun installAndVerify(
        tempFile: File,
        expectedSha256: String,
        version: Int,
        versionName: String = version.toString(),
        onStageChanged: (EngineUpdateStage) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || expectedSha256.isBlank() || version <= 0) {
            return@withContext false
        }

        onStageChanged(EngineUpdateStage.VerifyingChecksum)
        val actualSha256 = try {
            NativeEngine.sha256File(tempFile)
        } catch (e: Exception) {
            Log.e(TAG, "SHA-256 computation failed for ${tempFile.name}", e)
            return@withContext false
        }

        if (!actualSha256.equals(expectedSha256.trim(), ignoreCase = true)) {
            Log.w(TAG, "SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha256")
            return@withContext false
        }

        onStageChanged(EngineUpdateStage.SecuringPluginFile)
        if (!pluginDir.exists() && !pluginDir.mkdirs()) {
            Log.e(TAG, "Unable to create plugin directory: ${pluginDir.absolutePath}")
            return@withContext false
        }

        val targetFile = File(pluginDir, "$DEX_PREFIX$version$DEX_SUFFIX")
        if (targetFile.exists()) {
            targetFile.setWritable(true)
            targetFile.delete()
        }

        val moved = tempFile.renameTo(targetFile) || run {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
            true
        }
        if (!moved || !targetFile.exists()) {
            Log.e(TAG, "Failed to move verified DEX to ${targetFile.absolutePath}")
            return@withContext false
        }

        // Mandatory on Android 14 (API 34+) before passing to DexClassLoader
        targetFile.setReadOnly()
        clearStaleCodeCacheIfNeeded(version)

        onStageChanged(EngineUpdateStage.LoadingClassLoader)
        val dryRunOk = try {
            val loader = DexClassLoader(
                targetFile.absolutePath,
                appContext.codeCacheDir.absolutePath,
                null,
                appContext.classLoader
            )
            val clazz = Class.forName(ENTRY_CLASS_NAME, true, loader)
            val plugin = clazz.getDeclaredConstructor().newInstance() as ExtractorPlugin
            val compatible = plugin.minContractVersion <= CURRENT_CONTRACT_VERSION
            if (!compatible) {
                Log.w(
                    TAG,
                    "Plugin minContractVersion=${plugin.minContractVersion} > host=$CURRENT_CONTRACT_VERSION"
                )
            }
            compatible
        } catch (t: Throwable) {
            Log.e(TAG, "Dry-run load failed for ${targetFile.name}", t)
            false
        }

        if (!dryRunOk) {
            deleteCorruptedDex(targetFile)
            return@withContext false
        }

        // Clean up older plugin versions after successful verification
        pluginDir.listFiles()?.forEach { file ->
            if (file.name != targetFile.name && file.name.startsWith(DEX_PREFIX) && file.name.endsWith(DEX_SUFFIX)) {
                deleteCorruptedDex(file)
            }
        }

        // Persist installed version and path synchronously before returning success
        prefs.edit()
            .putInt(KEY_VERSION_CODE, version)
            .putString(KEY_VERSION_NAME, versionName)
            .putString(KEY_DEX_PATH, targetFile.absolutePath)
            .commit()

        true
    }

    /**
     * Loads the newest verified `.dex` plugin via [DexClassLoader] on a background thread.
     * Returns `(version, extractors)`, or `(0, bundledExtractors)` on any failure.
     */
    fun loadActiveExtractors(bridge: HostBridge): Pair<Int, List<PlatformExtractor>> {
        val result = loadActiveExtractorsDetailed(bridge)
        return result.version to result.extractors
    }

    /**
     * Detailed variant returning [LoadResult] with the active `ClassLoader` name and any load error.
     */
    fun loadActiveExtractorsDetailed(bridge: HostBridge): LoadResult {
        val activeFile = resolvePersistedOrLatestPluginFile()
            ?: return LoadResult(
                version = 0,
                extractors = createBundledExtractors(appContext),
                classLoaderName = appContext.classLoader.javaClass.simpleName
            )

        return try {
            // Enforce read-only before DexClassLoader on Android 14+
            activeFile.setReadOnly()

            val fileVersion = VERSION_REGEX.matchEntire(activeFile.name)
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            if (fileVersion > 0) {
                clearStaleCodeCacheIfNeeded(fileVersion)
            }

            val loader = DexClassLoader(
                activeFile.absolutePath,
                appContext.codeCacheDir.absolutePath,
                null,
                appContext.classLoader
            )
            val clazz = Class.forName(ENTRY_CLASS_NAME, true, loader)
            val plugin = clazz.getDeclaredConstructor().newInstance() as ExtractorPlugin

            if (plugin.pluginVersion <= BUNDLED_ENGINE_VERSION) {
                Log.i(
                    TAG,
                    "Bundled engine (v$BUNDLED_ENGINE_VERSION) supersedes installed DEX (v${plugin.pluginVersion}); auto-resetting to built-in"
                )
                deleteCorruptedDex(activeFile)
                clearPersistedPluginMetadata()
                return LoadResult(
                    version = 0,
                    extractors = createBundledExtractors(appContext),
                    classLoaderName = appContext.classLoader.javaClass.simpleName,
                    error = null
                )
            }

            if (plugin.minContractVersion > CURRENT_CONTRACT_VERSION) {
                val msg = "Incompatible plugin contract v${plugin.minContractVersion} (host v$CURRENT_CONTRACT_VERSION)"
                Log.w(TAG, "$msg; deleting ${activeFile.name}")
                deleteCorruptedDex(activeFile)
                clearPersistedPluginMetadata()
                return LoadResult(
                    version = 0,
                    extractors = createBundledExtractors(appContext),
                    classLoaderName = appContext.classLoader.javaClass.simpleName,
                    error = msg
                )
            }

            val extractors = plugin.createExtractors(bridge)
            if (extractors.isEmpty()) {
                val msg = "Plugin ${activeFile.name} returned 0 extractors"
                Log.w(TAG, "$msg; reverting to bundled")
                deleteCorruptedDex(activeFile)
                clearPersistedPluginMetadata()
                return LoadResult(
                    version = 0,
                    extractors = createBundledExtractors(appContext),
                    classLoaderName = appContext.classLoader.javaClass.simpleName,
                    error = msg
                )
            }

            // Ensure prefs reflect the loaded disk version
            if (prefs.getInt(KEY_VERSION_CODE, 0) != plugin.pluginVersion ||
                prefs.getString(KEY_DEX_PATH, null) != activeFile.absolutePath
            ) {
                prefs.edit()
                    .putInt(KEY_VERSION_CODE, plugin.pluginVersion)
                    .putString(KEY_DEX_PATH, activeFile.absolutePath)
                    .commit()
            }

            LoadResult(
                version = plugin.pluginVersion,
                extractors = extractors,
                classLoaderName = loader.javaClass.simpleName,
                error = null
            )
        } catch (t: Throwable) {
            val msg = "${t.javaClass.simpleName}: ${t.message ?: "Failed to load ${activeFile.name}"}"
            Log.e(TAG, "Failed to load dynamic DEX ${activeFile.name}; reverting to bundled", t)
            deleteCorruptedDex(activeFile)
            clearPersistedPluginMetadata()
            LoadResult(
                version = 0,
                extractors = createBundledExtractors(appContext),
                classLoaderName = appContext.classLoader.javaClass.simpleName,
                error = msg
            )
        }
    }

    /**
     * Dry-run verification of the currently installed `.dex` for the self-test suite.
     */
    fun verifyInstalledPluginContract(): Pair<Boolean, String> {
        val activeFile = resolvePersistedOrLatestPluginFile()
            ?: return true to "No dynamic .dex installed (Bundled mode)"
        return try {
            activeFile.setReadOnly()
            val loader = DexClassLoader(
                activeFile.absolutePath,
                appContext.codeCacheDir.absolutePath,
                null,
                appContext.classLoader
            )
            val clazz = Class.forName(ENTRY_CLASS_NAME, true, loader)
            val plugin = clazz.getDeclaredConstructor().newInstance() as ExtractorPlugin
            val ok = plugin.minContractVersion <= CURRENT_CONTRACT_VERSION
            ok to "VedInstaPluginEntry v${plugin.pluginVersion} (contract v${plugin.minContractVersion})"
        } catch (t: Throwable) {
            false to "${t.javaClass.simpleName}: ${t.message}"
        }
    }

    private fun resolvePersistedOrLatestPluginFile(): File? {
        val persistedPath = prefs.getString(KEY_DEX_PATH, null)
        if (!persistedPath.isNullOrBlank()) {
            val persistedFile = File(persistedPath)
            if (persistedFile.exists() && persistedFile.length() > 0L) {
                return persistedFile
            }
        }
        return findLatestPluginFile()
    }

    private fun findLatestPluginFile(): File? {
        if (!pluginDir.exists() || !pluginDir.isDirectory) return null
        return pluginDir.listFiles()
            ?.mapNotNull { file ->
                val match = VERSION_REGEX.matchEntire(file.name) ?: return@mapNotNull null
                val ver = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                ver to file
            }
            ?.maxByOrNull { it.first }
            ?.second
    }

    private fun clearStaleCodeCacheIfNeeded(newVersion: Int) {
        val lastVersion = prefs.getInt(KEY_LAST_CODE_CACHE_VERSION, -1)
        if (lastVersion != newVersion) {
            runCatching {
                val codeCache = appContext.codeCacheDir
                if (codeCache.exists()) {
                    codeCache.listFiles()?.forEach { child ->
                        if (child.name == "oat" || child.name.startsWith("extractors")) {
                            child.deleteRecursively()
                        }
                    }
                }
            }
            prefs.edit().putInt(KEY_LAST_CODE_CACHE_VERSION, newVersion).commit()
        }
    }

    private fun clearPersistedPluginMetadata() {
        prefs.edit()
            .putInt(KEY_VERSION_CODE, 0)
            .putString(KEY_VERSION_NAME, "")
            .remove(KEY_DEX_PATH)
            .commit()
    }

    private fun deleteCorruptedDex(file: File) {
        runCatching {
            file.setWritable(true)
            file.delete()
        }
    }

    /**
     * Deletes all downloaded `.dex` plugin files from `filesDir/extractor_plugins`.
     */
    fun clearAllPlugins() {
        if (pluginDir.exists() && pluginDir.isDirectory) {
            pluginDir.listFiles()?.forEach { file ->
                if (file.name.startsWith(DEX_PREFIX) && file.name.endsWith(DEX_SUFFIX)) {
                    deleteCorruptedDex(file)
                }
            }
        }
        clearPersistedPluginMetadata()
    }
}
