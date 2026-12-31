package com.devson.vedinsta.extractor

import android.content.Context
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.MediaType
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.UnifiedMediaItem
import com.devson.vedinsta.core.contract.UnifiedPostResult
import com.devson.vedinsta.model.ExtractedMediaNode
import com.devson.vedinsta.model.InstagramResponse
import com.devson.vedinsta.model.MediaQuality
import com.devson.vedinsta.model.ThumbnailQuality
import com.devson.vedinsta.util.UrlSanitizer
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

/**
 * [PlatformExtractor] wrapper around VedInsta's existing Instagram authenticated and public
 * extraction waterfall ([InstagramNativeExtractor] / [PublicExtractionOrchestrator]).
 */
class InstagramPlatformExtractor(
    context: Context
) : PlatformExtractor {

    private val appContext = context.applicationContext
    private val gson = Gson()

    override val platform: MediaPlatform = MediaPlatform.INSTAGRAM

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

        return host == "instagram.com" ||
            host.endsWith(".instagram.com") ||
            host == "instagr.am" ||
            host.endsWith(".instagr.am")
    }

    override fun extractCanonicalId(url: String): String? {
        return UrlSanitizer.extractBaseShortcode(url)
    }

    override suspend fun extract(url: String): UnifiedPostResult = withContext(Dispatchers.IO) {
        if (!canHandle(url)) {
            throw ExtractionException.UnsupportedUrl(url)
        }

        val resolvedInputUrl = if (UrlSanitizer.isInstagramShareRedirect(url)) {
            com.devson.vedinsta.extractor.UnauthenticatedNetworkModule.resolveShareRedirectUrl(url)
        } else {
            url
        }

        val cookieFile = File(appContext.filesDir, "instagram_cookies.txt")
        val prefs = appContext.getSharedPreferences("VedInstaPrefs", Context.MODE_PRIVATE)
        val customUserAgent = prefs.getString("custom_user_agent", "") ?: ""
        val customIgAppId = prefs.getString("custom_ig_app_id", "") ?: ""
        val networkTimeoutSeconds = prefs.getInt("network_timeout_seconds", 15)

        val qualityPrefStr = prefs.getString("user_quality_preference", "HIGH") ?: "HIGH"
        val userQualityPreference = try {
            MediaQuality.valueOf(qualityPrefStr)
        } catch (_: Exception) {
            MediaQuality.HIGH
        }

        val thumbnailPrefStr = prefs.getString("thumbnail_quality_preference", "LOWEST") ?: "LOWEST"
        val thumbnailQualityPreference = try {
            ThumbnailQuality.valueOf(thumbnailPrefStr)
        } catch (_: Exception) {
            ThumbnailQuality.LOWEST
        }

        val resultJson = try {
            InstagramNativeExtractor.getMediaUrls(
                url = resolvedInputUrl,
                cookieFilePath = cookieFile.absolutePath,
                userAgent = customUserAgent,
                appId = customIgAppId,
                timeoutSeconds = networkTimeoutSeconds,
                userQualityPreference = userQualityPreference,
                thumbnailQualityPreference = thumbnailQualityPreference
            )
        } catch (e: InstagramRateLimitException) {
            throw ExtractionException.RateLimited(
                platform = MediaPlatform.INSTAGRAM,
                message = e.message ?: "Instagram rate limit reached"
            )
        } catch (e: AuthRequiredException) {
            throw ExtractionException.AuthRequired(
                platform = MediaPlatform.INSTAGRAM,
                message = e.message ?: "Authentication required"
            )
        } catch (e: ExtractionException) {
            throw e
        } catch (e: Exception) {
            throw ExtractionException.NetworkError(
                message = e.message ?: "Instagram extraction failed",
                cause = e
            )
        }

        val response = gson.fromJson(resultJson, InstagramResponse::class.java)
            ?: throw ExtractionException.NetworkError("Failed to parse Instagram extractor response")

        val status = response.status.orEmpty()
        if (status != "success") {
            val message = response.message ?: "Unknown error"
            when (status) {
                "login_required" -> throw ExtractionException.AuthRequired(MediaPlatform.INSTAGRAM, message)
                "rate_limit_429", "rate_limit" -> throw ExtractionException.RateLimited(MediaPlatform.INSTAGRAM, message)
                "not_found" -> throw ExtractionException.PrivateOrUnavailable(MediaPlatform.INSTAGRAM, message)
                else -> throw ExtractionException.NetworkError(message)
            }
        }

        val nodes = response.media.orEmpty()
        val firstError = nodes.firstOrNull()?.error
        if (firstError != null) {
            throw ExtractionException.NetworkError(firstError)
        }

        val unifiedMedia = nodes.map { node -> mapNodeToUnified(node) }
        val resolvedUrl = UrlSanitizer.sanitizeInstagramUrl(resolvedInputUrl).ifEmpty { resolvedInputUrl }
        val postId = response.shortcode
            ?: extractCanonicalId(resolvedInputUrl)
            ?: "unknown"

        UnifiedPostResult(
            platform = MediaPlatform.INSTAGRAM,
            sourceUrl = url,
            resolvedUrl = resolvedUrl,
            postId = postId,
            author = response.username ?: "unknown",
            caption = response.caption.orEmpty(),
            media = unifiedMedia,
            requiresAuth = false
        )
    }

    private fun mapNodeToUnified(node: ExtractedMediaNode): UnifiedMediaItem {
        val isVideo = node.type.equals("video", ignoreCase = true)
        val bestUrl = node.qualities?.firstOrNull()?.url
            ?: node.downloadUrls.firstOrNull()
            ?: node.url.orEmpty()
        val sdUrl = node.qualities?.lastOrNull()?.url?.takeIf { it != bestUrl }

        val qualities = node.downloadVariants
            .map { it.resolutionLabel }
            .ifEmpty {
                node.qualities?.mapNotNull { q ->
                    if (q.width != null && q.height != null) "${q.width}x${q.height}" else null
                } ?: emptyList()
            }

        return UnifiedMediaItem(
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
            url = bestUrl,
            sdUrl = sdUrl,
            thumbnailUrl = node.thumbnailUrl.takeIf { it.isNotEmpty() },
            width = node.width,
            height = node.height,
            mediaId = node.index?.toString(),
            availableQualities = qualities
        )
    }
}
