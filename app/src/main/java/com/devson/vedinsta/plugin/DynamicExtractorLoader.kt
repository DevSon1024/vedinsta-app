package com.devson.vedinsta.plugin

import android.content.Context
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

    companion object {
        private const val TAG = "DynamicExtractorLoader"
        private const val PLUGINS_DIR = "extractor_plugins"
        private const val DEX_PREFIX = "extractors_v"
        private const val DEX_SUFFIX = ".dex"
        private const val ENTRY_CLASS_NAME = "com.devson.vedinsta.library.VedInstaPluginEntry"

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

    /**
     * Verifies [tempFile] against [expectedSha256] using [NativeEngine.sha256File], moves it into
     * `filesDir/extractor_plugins/extractors_v{version}.dex`, marks it read-only (required by
     * Android 14+ `DexClassLoader`), and performs a dry-run instantiation of `VedInstaPluginEntry`.
     */
    suspend fun installAndVerify(
        tempFile: File,
        expectedSha256: String,
        version: Int
    ): Boolean = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || expectedSha256.isBlank() || version <= 0) {
            return@withContext false
        }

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
            targetFile.setWritable(true)
            targetFile.delete()
            return@withContext false
        }

        // Clean up older plugin versions after successful verification
        pluginDir.listFiles()?.forEach { file ->
            if (file.name != targetFile.name && file.name.startsWith(DEX_PREFIX) && file.name.endsWith(DEX_SUFFIX)) {
                file.setWritable(true)
                file.delete()
            }
        }

        true
    }

    /**
     * Loads the newest verified `.dex` plugin via [DexClassLoader] on a background thread.
     * Returns `(version, extractors)`, or `(0, bundledExtractors)` on any failure.
     */
    fun loadActiveExtractors(bridge: HostBridge): Pair<Int, List<PlatformExtractor>> {
        val activeFile = findLatestPluginFile()
            ?: return 0 to createBundledExtractors(appContext)

        return try {
            // Enforce read-only before DexClassLoader on Android 14+
            activeFile.setReadOnly()

            val loader = DexClassLoader(
                activeFile.absolutePath,
                appContext.codeCacheDir.absolutePath,
                null,
                appContext.classLoader
            )
            val clazz = Class.forName(ENTRY_CLASS_NAME, true, loader)
            val plugin = clazz.getDeclaredConstructor().newInstance() as ExtractorPlugin

            if (plugin.minContractVersion > CURRENT_CONTRACT_VERSION) {
                Log.w(TAG, "Incompatible plugin contract ${plugin.minContractVersion}; deleting ${activeFile.name}")
                deleteCorruptedDex(activeFile)
                return 0 to createBundledExtractors(appContext)
            }

            val extractors = plugin.createExtractors(bridge)
            if (extractors.isEmpty()) {
                Log.w(TAG, "Plugin ${activeFile.name} returned 0 extractors; reverting to bundled")
                deleteCorruptedDex(activeFile)
                return 0 to createBundledExtractors(appContext)
            }

            plugin.pluginVersion to extractors
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load dynamic DEX ${activeFile.name}; reverting to bundled", t)
            deleteCorruptedDex(activeFile)
            0 to createBundledExtractors(appContext)
        }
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
        if (!pluginDir.exists() || !pluginDir.isDirectory) return
        pluginDir.listFiles()?.forEach { file ->
            if (file.name.startsWith(DEX_PREFIX) && file.name.endsWith(DEX_SUFFIX)) {
                deleteCorruptedDex(file)
            }
        }
    }
}
