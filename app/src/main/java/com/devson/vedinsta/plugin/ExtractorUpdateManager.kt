package com.devson.vedinsta.plugin

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.devson.vedinsta.core.contract.CURRENT_CONTRACT_VERSION
import com.devson.vedinsta.repository.UnifiedMediaRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ExtractorReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val minContractVersion: Int,
    val dexUrl: String,
    val sha256: String,
    val changelog: String
)

/**
 * Checks GitHub Releases for `vedinsta-library` updates (`version.json`), downloads `extractors.dex`,
 * verifies SHA-256 via [DynamicExtractorLoader], and hot-swaps [UnifiedMediaRouter] without restart.
 */
class ExtractorUpdateManager(
    context: Context,
    private val versionUrl: String = DEFAULT_VERSION_URL
) {

    companion object {
        private const val TAG = "ExtractorUpdateMgr"
        const val DEFAULT_VERSION_URL =
            "https://github.com/DevSon1024/vedinsta-library/releases/latest/download/version.json"
        private const val RELEASES_API_URL =
            "https://api.github.com/repos/DevSon1024/vedinsta-library/releases?per_page=10"

        private const val PREFS_NAME = "VedInstaExtractorPluginPrefs"
        private const val KEY_VERSION_CODE = "active_plugin_version_code"
        private const val KEY_VERSION_NAME = "active_plugin_version_name"
        private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_check_ms"
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }

    sealed class CheckResult {
        data class UpdateAvailable(val release: ExtractorReleaseInfo) : CheckResult()
        data class UpToDate(val currentVersionCode: Int) : CheckResult()
        data class IncompatibleContract(val requiredContract: Int) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    sealed class InstallResult {
        data class Success(val versionCode: Int, val versionName: String) : InstallResult()
        data class Error(val message: String) : InstallResult()
    }

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val loader = DynamicExtractorLoader(appContext)

    fun getInstalledVersionCode(): Int = prefs.getInt(KEY_VERSION_CODE, 0)

    fun getInstalledVersionName(): String = prefs.getString(KEY_VERSION_NAME, "").orEmpty()

    suspend fun checkForUpdates(
        onStageChanged: (EngineUpdateStage) -> Unit = {}
    ): CheckResult = withContext(Dispatchers.IO) {
        try {
            onStageChanged(EngineUpdateStage.CheckingManifest)
            val resolvedUrl = resolveManifestUrl() ?: versionUrl
            val request = Request.Builder()
                .url(resolvedUrl)
                .get()
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = "Update server returned HTTP ${response.code}"
                    onStageChanged(EngineUpdateStage.Failed(msg))
                    return@withContext CheckResult.Error(msg)
                }

                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    val msg = "Empty version manifest received"
                    onStageChanged(EngineUpdateStage.Failed(msg))
                    return@withContext CheckResult.Error(msg)
                }

                onStageChanged(EngineUpdateStage.ValidatingContract)
                val json = JSONObject(body)
                val versionCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "")
                val minContract = json.optInt("minContractVersion", 1)
                val dexUrl = json.optString("dexUrl", "")
                val sha256 = json.optString("sha256", "")
                val changelog = json.optString("changelog", "")

                if (versionCode <= 0 || dexUrl.isBlank() || sha256.isBlank()) {
                    val msg = "Invalid version manifest format"
                    onStageChanged(EngineUpdateStage.Failed(msg))
                    return@withContext CheckResult.Error(msg)
                }

                if (minContract > CURRENT_CONTRACT_VERSION) {
                    onStageChanged(EngineUpdateStage.Failed("Requires app update (contract v$minContract)"))
                    return@withContext CheckResult.IncompatibleContract(minContract)
                }

                val currentVersion = getInstalledVersionCode()
                val effectiveVersion = maxOf(currentVersion, DynamicExtractorLoader.BUNDLED_ENGINE_VERSION)
                if (versionCode > effectiveVersion) {
                    onStageChanged(EngineUpdateStage.Idle)
                    CheckResult.UpdateAvailable(
                        ExtractorReleaseInfo(
                            versionCode = versionCode,
                            versionName = versionName.ifBlank { versionCode.toString() },
                            minContractVersion = minContract,
                            dexUrl = dexUrl,
                            sha256 = sha256,
                            changelog = changelog
                        )
                    )
                } else {
                    onStageChanged(EngineUpdateStage.UpToDate)
                    CheckResult.UpToDate(effectiveVersion)
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Network error checking extractor updates: ${e.message}")
            val msg = "Network unavailable or request timed out"
            onStageChanged(EngineUpdateStage.Failed(msg))
            CheckResult.Error(msg)
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error checking extractor updates", e)
            val msg = "Failed to check updates: ${e.message ?: "Unknown error"}"
            onStageChanged(EngineUpdateStage.Failed(msg))
            CheckResult.Error(msg)
        }
    }

    /**
     * Checks [versionUrl] first; if it returns 404 (e.g. `engine-latest` is not published),
     * falls back to the GitHub Releases API to find the newest `engine-v*` release's `version.json`.
     */
    private fun resolveManifestUrl(): String? {
        val probeReq = Request.Builder()
            .url(versionUrl)
            .head()
            .build()
        val headOk = runCatching {
            httpClient.newCall(probeReq).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (headOk) return versionUrl

        val apiReq = Request.Builder()
            .url(RELEASES_API_URL)
            .get()
            .header("Accept", "application/vnd.github+json")
            .build()
        return runCatching {
            httpClient.newCall(apiReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string().orEmpty())
                for (i in 0 until arr.length()) {
                    val rel = arr.optJSONObject(i) ?: continue
                    if (rel.optBoolean("draft", false)) continue
                    val tag = rel.optString("tag_name", "")
                    if (!tag.startsWith("engine-v")) continue
                    val assets = rel.optJSONArray("assets") ?: continue
                    for (j in 0 until assets.length()) {
                        val asset = assets.optJSONObject(j) ?: continue
                        if (asset.optString("name") == "version.json") {
                            return@use asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    suspend fun downloadAndInstall(
        release: ExtractorReleaseInfo,
        router: UnifiedMediaRouter? = null,
        onStageChanged: (EngineUpdateStage) -> Unit = {}
    ): InstallResult = withContext(Dispatchers.IO) {
        onStageChanged(EngineUpdateStage.ValidatingContract)
        if (release.minContractVersion > CURRENT_CONTRACT_VERSION) {
            val msg = "Requires app update (contract v${release.minContractVersion})"
            onStageChanged(EngineUpdateStage.Failed(msg))
            return@withContext InstallResult.Error(msg)
        }

        val tempFile = File(appContext.cacheDir, "extractors_download_${release.versionCode}.dex")
        try {
            onStageChanged(EngineUpdateStage.DownloadingDex(null))
            val request = Request.Builder().url(release.dexUrl).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = "Failed to download engine (HTTP ${response.code})"
                    onStageChanged(EngineUpdateStage.Failed(msg))
                    return@withContext InstallResult.Error(msg)
                }
                val body = response.body
                if (body == null) {
                    val msg = "Empty download body"
                    onStageChanged(EngineUpdateStage.Failed(msg))
                    return@withContext InstallResult.Error(msg)
                }

                val totalBytes = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesReadTotal = 0L
                        var lastPercent = -1
                        var lastEmitMs = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesReadTotal += read
                            if (totalBytes > 0L) {
                                val fraction = (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val percent = (fraction * 100f).toInt()
                                val now = System.currentTimeMillis()
                                if (percent - lastPercent >= 2 || now - lastEmitMs >= 50L || percent == 100) {
                                    lastPercent = percent
                                    lastEmitMs = now
                                    onStageChanged(EngineUpdateStage.DownloadingDex(fraction))
                                }
                            }
                        }
                    }
                }
            }

            val verified = loader.installAndVerify(
                tempFile = tempFile,
                expectedSha256 = release.sha256,
                version = release.versionCode,
                versionName = release.versionName,
                onStageChanged = onStageChanged
            )
            if (!verified) {
                val msg = "Verification failed (SHA-256 mismatch or incompatible DEX)"
                onStageChanged(EngineUpdateStage.Failed(msg))
                return@withContext InstallResult.Error(msg)
            }

            onStageChanged(EngineUpdateStage.HotSwappingEngine)
            val targetRouter = router ?: UnifiedMediaRouter.getInstance(appContext)
            val loadedVersion = targetRouter.loadDynamicPluginIfAvailable(appContext)
            if (loadedVersion <= 0) {
                val msg = "Failed to activate downloaded engine"
                onStageChanged(EngineUpdateStage.Failed(msg))
                return@withContext InstallResult.Error(msg)
            }

            prefs.edit()
                .putInt(KEY_VERSION_CODE, release.versionCode)
                .putString(KEY_VERSION_NAME, release.versionName)
                .commit()

            val versionLabel = "v${release.versionCode} (${release.versionName})"
            onStageChanged(EngineUpdateStage.Completed(versionLabel))
            InstallResult.Success(release.versionCode, release.versionName)
        } catch (e: IOException) {
            Log.w(TAG, "Network error downloading extractor DEX: ${e.message}")
            val msg = "Download failed: network error or timeout"
            onStageChanged(EngineUpdateStage.Failed(msg))
            InstallResult.Error(msg)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to install extractor DEX", e)
            val msg = "Installation failed: ${e.message ?: "Unknown error"}"
            onStageChanged(EngineUpdateStage.Failed(msg))
            InstallResult.Error(msg)
        } finally {
            runCatching {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    suspend fun resetToBuiltIn(router: UnifiedMediaRouter? = null) = withContext(Dispatchers.IO) {
        loader.clearAllPlugins()
        prefs.edit()
            .putInt(KEY_VERSION_CODE, 0)
            .putString(KEY_VERSION_NAME, "")
            .commit()
        val targetRouter = router ?: UnifiedMediaRouter.getInstance(appContext)
        targetRouter.resetToBundled(lastError = null)
    }

    /**
     * Checks GitHub Releases in the background (throttled to every 6 hours unless [force] is true)
     * and automatically downloads + hot-swaps any newer `extractors.dex` that supersedes both
     * the installed plugin and the APK's bundled engine version.
     */
    suspend fun syncWithRemoteIfNeeded(
        force: Boolean = false,
        router: UnifiedMediaRouter? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_AUTO_CHECK_MS, 0L)
        if (!force && now - lastCheck < AUTO_CHECK_INTERVAL_MS) {
            return@withContext false
        }
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK_MS, now).apply()

        when (val result = checkForUpdates()) {
            is CheckResult.UpdateAvailable -> {
                Log.i(TAG, "Auto-updating extractor engine to v${result.release.versionCode}")
                downloadAndInstall(result.release, router = router) is InstallResult.Success
            }
            else -> false
        }
    }
}
