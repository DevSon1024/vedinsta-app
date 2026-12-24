package com.devson.vedinsta.repository

import android.content.Context
import android.util.Log
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.MediaType
import com.devson.vedinsta.core.contract.UnifiedMediaItem
import com.devson.vedinsta.core.contract.UnifiedPostResult
import com.devson.vedinsta.extractor.AuthRequiredException
import com.devson.vedinsta.model.ExtractedMediaNode
import com.devson.vedinsta.model.ExtractedPost
import com.devson.vedinsta.model.MediaVariant
import com.devson.vedinsta.model.QualityOption
import com.devson.vedinsta.util.UrlSanitizer
import com.devson.vedinsta.viewmodel.ExtractionStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaFetcherRepository(private val context: Context) {

    private val mediaRouter by lazy { UnifiedMediaRouter.createDefault(context.applicationContext) }

    /**
     * Executes multi-platform media extraction via [UnifiedMediaRouter] and returns [ExtractedPost].
     * Facebook URLs bypass Instagram quota, session, and human-emulation delay checks completely.
     */
    suspend fun fetchMedia(
        urlOrShortcode: String,
        onStageChanged: (ExtractionStage) -> Unit = {}
    ): ExtractedPost = withContext(Dispatchers.IO) {
        try {
            val trimmed = urlOrShortcode.trim()
            val detectedPlatform = mediaRouter.detectPlatform(trimmed)
            val targetInput = if (detectedPlatform == MediaPlatform.UNKNOWN &&
                UrlSanitizer.extractBaseShortcode(trimmed) != null
            ) {
                UrlSanitizer.sanitizeInstagramUrl(trimmed)
            } else {
                trimmed
            }

            val platformLabel = detectedPlatform.displayName.takeIf { detectedPlatform != MediaPlatform.UNKNOWN }
            onStageChanged(ExtractionStage.FetchingMedia(platformName = platformLabel))

            // Facebook extraction is 100% public: bypass DownloadQuotaManager, delays, and IG session checks.
            val unifiedResult = mediaRouter.extractMedia(targetInput)
            Log.d(
                "MediaFetcherRepository",
                "UnifiedMediaRouter extracted ${unifiedResult.media.size} item(s) for ${unifiedResult.platform.displayName}"
            )

            mapUnifiedResultToExtractedPost(unifiedResult)
        } catch (e: ExtractionException.AuthRequired) {
            throw AuthRequiredException(e.message ?: "Authentication required")
        } catch (e: ExtractionException.PrivateOrUnavailable) {
            throw e
        } catch (e: ExtractionException) {
            Log.e("MediaFetcherRepository", "Extraction error via UnifiedMediaRouter", e)
            throw Exception(e.message ?: "Extraction failed", e)
        } catch (e: Exception) {
            Log.e("MediaFetcherRepository", "Error fetching media via UnifiedMediaRouter", e)
            throw e
        }
    }

    private fun mapUnifiedResultToExtractedPost(result: UnifiedPostResult): ExtractedPost {
        val nodes = result.media.mapIndexed { idx, item ->
            mapUnifiedItemToNode(item, idx + 1)
        }
        return ExtractedPost(
            mediaList = nodes,
            username = result.author.ifBlank { "unknown" },
            caption = result.caption,
            postId = result.postId.ifBlank { "unknown" }
        )
    }

    private fun mapUnifiedItemToNode(item: UnifiedMediaItem, index: Int): ExtractedMediaNode {
        val typeStr = if (item.mediaType == MediaType.VIDEO) "video" else "image"
        val sdUrl = item.sdUrl
        val qualityOptions = buildList {
            if (item.url.isNotEmpty()) {
                add(QualityOption(url = item.url, width = item.width, height = item.height))
            }
            if (!sdUrl.isNullOrEmpty() && sdUrl != item.url) {
                add(QualityOption(url = sdUrl))
            }
        }
        val variants = buildList {
            if (item.url.isNotEmpty()) {
                val label = if (!sdUrl.isNullOrEmpty()) "HD" else "Original"
                add(MediaVariant(url = item.url, resolutionLabel = label))
            }
            if (!sdUrl.isNullOrEmpty() && sdUrl != item.url) {
                add(MediaVariant(url = sdUrl, resolutionLabel = "SD"))
            }
        }

        return ExtractedMediaNode(
            thumbnailUrl = item.thumbnailUrl ?: item.url,
            downloadVariants = variants,
            downloadUrls = listOfNotNull(item.url.takeIf { it.isNotEmpty() }, sdUrl),
            url = item.url,
            type = typeStr,
            width = item.width,
            height = item.height,
            index = index,
            qualities = qualityOptions
        )
    }
}
