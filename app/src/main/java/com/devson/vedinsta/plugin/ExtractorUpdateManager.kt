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

    suspend fun checkForUpdates(): CheckResult = withContext(Dispatchers.IO) {
        try {
            val resolvedUrl = resolveManifestUrl() ?: versionUrl
            val request = Request.Builder()
                .url(resolvedUrl)
                .get()
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext CheckResult.Error(
                        "Update server returned HTTP ${response.code}"
                    )
                }

                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext CheckResult.Error("Empty version manifest received")
                }

                val json = JSONObject(body)
                val versionCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "")
                val minContract = json.optInt("minContractVersion", 1)
                val dexUrl = json.optString("dexUrl", "")
                val sha256 = json.optString("sha256", "")
                val changelog = json.optString("changelog", "")

                if (versionCode <= 0 || dexUrl.isBlank() || sha256.isBlank()) {
                    return@withContext CheckResult.Error("Invalid version manifest format")
                }

                if (minContract > CURRENT_CONTRACT_VERSION) {
                    return@withContext CheckResult.IncompatibleContract(minContract)
                }

                val currentVersion = getInstalledVersionCode()
                if (versionCode > currentVersion) {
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
                    CheckResult.UpToDate(currentVersion)
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Network error checking extractor updates: ${e.message}")
            CheckResult.Error("Network unavailable or request timed out")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error checking extractor updates", e)
            CheckResult.Error("Failed to check updates: ${e.message ?: "Unknown error"}")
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
        router: UnifiedMediaRouter? = null
    ): InstallResult = withContext(Dispatchers.IO) {
        if (release.minContractVersion > CURRENT_CONTRACT_VERSION) {
            return@withContext InstallResult.Error(
                "Requires app update (contract v${release.minContractVersion})"
            )
        }

        val tempFile = File(appContext.cacheDir, "extractors_download_${release.versionCode}.dex")
        try {
            val request = Request.Builder().url(release.dexUrl).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext InstallResult.Error(
                        "Failed to download engine (HTTP ${response.code})"
                    )
                }
                val body = response.body
                    ?: return@withContext InstallResult.Error("Empty download body")

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }

            val verified = loader.installAndVerify(
                tempFile = tempFile,
                expectedSha256 = release.sha256,
                version = release.versionCode
            )
            if (!verified) {
                return@withContext InstallResult.Error(
                    "Verification failed (SHA-256 mismatch or incompatible DEX)"
                )
            }

            val bridge = AppHostBridge(appContext)
            val (loadedVersion, extractors) = loader.loadActiveExtractors(bridge)
            if (loadedVersion <= 0 || extractors.isEmpty()) {
                return@withContext InstallResult.Error("Failed to activate downloaded engine")
            }

            UnifiedMediaRouter.updateGlobalExtractors(extractors)
            router?.swapExtractors(extractors)

            prefs.edit()
                .putInt(KEY_VERSION_CODE, release.versionCode)
                .putString(KEY_VERSION_NAME, release.versionName)
                .apply()

            InstallResult.Success(release.versionCode, release.versionName)
        } catch (e: IOException) {
            Log.w(TAG, "Network error downloading extractor DEX: ${e.message}")
            InstallResult.Error("Download failed: network error or timeout")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to install extractor DEX", e)
            InstallResult.Error("Installation failed: ${e.message ?: "Unknown error"}")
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
            .apply()
        UnifiedMediaRouter.resetGlobalExtractors()
        router?.swapExtractors(DynamicExtractorLoader.createBundledExtractors(appContext))
    }
}
