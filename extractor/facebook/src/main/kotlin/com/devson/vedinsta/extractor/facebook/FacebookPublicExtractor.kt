package com.devson.vedinsta.extractor.facebook

import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.MediaType
import com.devson.vedinsta.core.contract.ScriptScanner
import com.devson.vedinsta.core.contract.UnifiedMediaItem
import com.devson.vedinsta.core.contract.UnifiedPostResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Account-free public Facebook post, carousel, video, and reel extractor.
 * Faithfully ports the tested Python extraction logic using OkHttp and org.json.
 */
object FacebookPublicExtractor {

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    val BROWSER_HEADERS: Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to "none",
        "Sec-Fetch-User" to "?1",
        "Upgrade-Insecure-Requests" to "1"
    )

    private val SCRIPT_SJS_REGEX = Regex("""<script[^>]*data-sjs[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
    private val OG_IMAGE_REGEX = Regex("""<meta\s+property="og:image"\s+content="([^"]+)"""")
    private val OG_DESC_REGEX = Regex("""<meta\s+(?:property="og:description"|name="description")\s+content="([^"]+)"""")
    private val ERROR_TITLE_REGEX = Regex(""""props":\{"title":"([^"]+)"""")
    private val ERROR_BODY_REGEX = Regex(""""body":"([^"]+)"""")
    private val HTML_NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HTML_HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    private val TARGET_ID_PATTERNS = listOf(
        Regex("""(?:posts|videos|reel|watch)/(\d+)"""),
        Regex("""story_fbid=(\d+)"""),
        Regex("""fbid=(\d+)"""),
        Regex("""v=(\d+)""")
    )

    private class TransientCookieJar : CookieJar {
        private val store = mutableMapOf<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host
            val existing = store.getOrPut(host) { mutableListOf() }
            cookies.forEach { newCookie ->
                existing.removeAll { it.name == newCookie.name }
                existing.add(newCookie)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            return store[url.host]?.toList() ?: emptyList()
        }
    }

    fun createClient(timeoutSeconds: Long = 20L): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(TransientCookieJar())
            .build()
    }

    private val defaultClient: OkHttpClient by lazy { createClient() }

    /**
     * Extracts the canonical numeric Facebook post/video/reel ID from a URL.
     */
    fun extractTargetIdFromUrl(url: String): String? {
        for (pattern in TARGET_ID_PATTERNS) {
            val match = pattern.find(url)
            if (match != null) {
                return match.groupValues[1]
            }
        }
        val path = try {
            URI(url).path.orEmpty().trim('/')
        } catch (_: Exception) {
            url.substringBefore('?').substringBefore('#').trim('/')
        }
        val numericSegments = path.split('/').filter { seg -> seg.isNotEmpty() && seg.all { it.isDigit() } }
        return numericSegments.lastOrNull()
    }

    /**
     * Fetches the Facebook URL and extracts public (or authenticated) media items.
     */
    suspend fun extract(
        url: String,
        cookieHeader: String? = null,
        userAgent: String = USER_AGENT,
        client: OkHttpClient = defaultClient,
        scriptScanner: ScriptScanner? = null
    ): UnifiedPostResult = withContext(Dispatchers.IO) {
        val requestBuilder = Request.Builder().url(url).get()
        BROWSER_HEADERS.forEach { (key, value) ->
            if (!key.equals("User-Agent", ignoreCase = true)) {
                requestBuilder.header(key, value)
            }
        }
        requestBuilder.header("User-Agent", userAgent.ifBlank { USER_AGENT })
        if (!cookieHeader.isNullOrBlank()) {
            requestBuilder.header("Cookie", cookieHeader)
        }

        val resolvedUrl: String
        val htmlText: String
        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ExtractionException.NetworkError(
                        "Facebook returned HTTP ${response.code} for $url"
                    )
                }
                resolvedUrl = response.request.url.toString()
                htmlText = response.body?.string()
                    ?: throw ExtractionException.NetworkError("Empty response body from Facebook")
            }
        } catch (e: ExtractionException) {
            throw e
        } catch (e: IOException) {
            throw ExtractionException.NetworkError("Network error while fetching Facebook URL: ${e.message}", e)
        } catch (e: Exception) {
            throw ExtractionException.NetworkError("Unexpected error fetching Facebook URL: ${e.message}", e)
        }

        parseFromHtmlWithScanner(
            sourceUrl = url,
            resolvedUrl = resolvedUrl,
            htmlText = htmlText,
            isAuthenticated = !cookieHeader.isNullOrBlank(),
            scriptScanner = scriptScanner
        )
    }

    /**
     * Parses Facebook SSR HTML (`<script data-sjs>` blocks + Open Graph fallbacks) into a [UnifiedPostResult].
     */
    fun parseFromHtml(
        sourceUrl: String,
        resolvedUrl: String,
        htmlText: String,
        isAuthenticated: Boolean = false
    ): UnifiedPostResult {
        checkPrivacyOrError(htmlText, isAuthenticated)

        val targetId = extractTargetIdFromUrl(resolvedUrl)
            ?: extractTargetIdFromUrl(sourceUrl)
            ?: "fb_post"

        val scripts = SCRIPT_SJS_REGEX.findAll(htmlText).map { it.groupValues[1] }.toList()
        return buildPostResult(
            sourceUrl = sourceUrl,
            resolvedUrl = resolvedUrl,
            targetId = targetId,
            scripts = scripts,
            isAuthenticated = isAuthenticated,
            ogImageProvider = { OG_IMAGE_REGEX.find(htmlText)?.let { unescapeHtml(it.groupValues[1]) } },
            ogDescProvider = { OG_DESC_REGEX.find(htmlText)?.let { unescapeHtml(it.groupValues[1]) } }
        )
    }

    internal suspend fun parseFromHtmlWithScanner(
        sourceUrl: String,
        resolvedUrl: String,
        htmlText: String,
        isAuthenticated: Boolean = false,
        scriptScanner: ScriptScanner? = null
    ): UnifiedPostResult {
        checkPrivacyOrError(htmlText, isAuthenticated)

        val targetId = extractTargetIdFromUrl(resolvedUrl)
            ?: extractTargetIdFromUrl(sourceUrl)
            ?: "fb_post"

        val useNative = scriptScanner != null && scriptScanner.isAvailable
        val scripts = (if (useNative) scriptScanner?.extractDataSjsScripts(htmlText) else null)
            ?: SCRIPT_SJS_REGEX.findAll(htmlText).map { it.groupValues[1] }.toList()

        return buildPostResult(
            sourceUrl = sourceUrl,
            resolvedUrl = resolvedUrl,
            targetId = targetId,
            scripts = scripts,
            isAuthenticated = isAuthenticated,
            ogImageProvider = {
                if (useNative) {
                    scriptScanner?.extractMetaTag(htmlText, "og:image")
                } else {
                    OG_IMAGE_REGEX.find(htmlText)?.let { unescapeHtml(it.groupValues[1]) }
                }
            },
            ogDescProvider = {
                if (useNative) {
                    scriptScanner?.extractMetaTag(htmlText, "og:description")
                        ?: scriptScanner?.extractMetaTag(htmlText, "description")
                } else {
                    OG_DESC_REGEX.find(htmlText)?.let { unescapeHtml(it.groupValues[1]) }
                }
            }
        )
    }

    private inline fun buildPostResult(
        sourceUrl: String,
        resolvedUrl: String,
        targetId: String,
        scripts: List<String>,
        isAuthenticated: Boolean,
        ogImageProvider: () -> String?,
        ogDescProvider: () -> String?
    ): UnifiedPostResult {
        val stories = mutableListOf<JSONObject>()
        val videos = mutableListOf<JSONObject>()

        for (script in scripts) {
            if (targetId != "fb_post" && !script.contains(targetId)) {
                continue
            }
            val parsed = try {
                JSONObject(script)
            } catch (_: Exception) {
                null
            } ?: continue
            walkForTargetStory(parsed, targetId, stories, videos)
        }

        val mediaItems = mutableListOf<UnifiedMediaItem>()
        val seenUrls = mutableSetOf<String>()
        var author = "facebook_user"
        var caption = ""

        // Prefer targeted reel/video creation_story
        for (vidRoot in videos) {
            val cs = vidRoot.optJSONObject("creation_story") ?: JSONObject()
            val sf = cs.optJSONObject("short_form_video_context") ?: JSONObject()
            val pb = sf.optJSONObject("playback_video") ?: JSONObject()
            val vidItem = extractVideoFromNode(pb)
            if (vidItem != null && seenUrls.add(vidItem.url)) {
                mediaItems.add(vidItem)
            }

            if (author == "facebook_user") {
                val ownerName = sf.optJSONObject("video")?.optJSONObject("owner")?.optNonEmptyString("name")
                if (ownerName != null) {
                    author = ownerName
                }
            }
            if (caption.isEmpty()) {
                val msgText = cs.optJSONObject("message")?.optNonEmptyString("text")
                if (msgText != null) {
                    caption = msgText
                }
            }
        }

        // Extract from targeted story attachments (single photo, carousel, or feed video)
        for (story in stories) {
            val (storyAuthor, storyCaption) = extractAuthorAndCaption(story)
            if (author == "facebook_user" && storyAuthor != "facebook_user") {
                author = storyAuthor
            }
            if (caption.isEmpty() && storyCaption.isNotEmpty()) {
                caption = storyCaption
            }

            val attachments = story.optJSONArray("attachments") ?: continue
            for (i in 0 until attachments.length()) {
                val attWrapper = attachments.optJSONObject(i) ?: continue
                val att = attWrapper.optJSONObject("styles")?.optJSONObject("attachment") ?: attWrapper
                val extracted = mutableListOf<UnifiedMediaItem>()
                collectAttachmentMedia(att, extracted)
                for (item in extracted) {
                    if (seenUrls.add(item.url)) {
                        mediaItems.add(item)
                    }
                }
            }
        }

        // Fallback to og:image if no structured media was found
        if (mediaItems.isEmpty()) {
            val imgUrl = ogImageProvider()?.trim().orEmpty()
            if (imgUrl.isNotEmpty() && seenUrls.add(imgUrl)) {
                mediaItems.add(
                    UnifiedMediaItem(
                        mediaType = MediaType.IMAGE,
                        url = imgUrl
                    )
                )
            }
        }

        if (caption.isEmpty()) {
            caption = ogDescProvider().orEmpty()
        }

        return UnifiedPostResult(
            platform = MediaPlatform.FACEBOOK,
            sourceUrl = sourceUrl,
            resolvedUrl = resolvedUrl,
            postId = targetId,
            author = author,
            caption = caption,
            media = mediaItems,
            requiresAuth = isAuthenticated
        )
    }

    internal fun checkPrivacyOrError(htmlText: String, isAuthenticated: Boolean = false) {
        if (htmlText.contains(""""canonicalRouteName":"comet.fbweb.CometErrorRoute"""") ||
            htmlText.contains(""""tracePolicy":"comet.error"""")
        ) {
            if (!isAuthenticated) {
                throw ExtractionException.AuthRequired(
                    platform = MediaPlatform.FACEBOOK,
                    message = "Facebook requires a login to view this personal profile post."
                )
            } else {
                throw ExtractionException.PrivateOrUnavailable(
                    platform = MediaPlatform.FACEBOOK,
                    message = "This post is private, friends-only, or deleted."
                )
            }
        }
    }

    private fun extractVideoFromNode(videoObj: JSONObject?): UnifiedMediaItem? {
        if (videoObj == null) return null

        val delivery = videoObj.optJSONObject("videoDeliveryLegacyFields")
        var hdUrl = delivery?.optNonEmptyString("browser_native_hd_url")
            ?: videoObj.optNonEmptyString("browser_native_hd_url")
            ?: videoObj.optNonEmptyString("playable_url_quality_hd")
        var sdUrl = delivery?.optNonEmptyString("browser_native_sd_url")
            ?: videoObj.optNonEmptyString("browser_native_sd_url")
            ?: videoObj.optNonEmptyString("playable_url")

        if (hdUrl == null && sdUrl == null) {
            val vdr = videoObj.optJSONObject("videoDeliveryResponseFragment")
                ?: videoObj.optJSONObject("video_delivery_response")
            val progUrls = vdr?.optJSONArray("progressive_urls")
            if (progUrls != null) {
                for (i in 0 until progUrls.length()) {
                    val entry = progUrls.optJSONObject(i) ?: continue
                    val progUrl = entry.optNonEmptyString("progressive_url") ?: continue
                    val quality = entry.optJSONObject("metadata")?.optNonEmptyString("quality")?.uppercase().orEmpty()
                    if (quality == "HD") {
                        if (hdUrl == null) hdUrl = progUrl
                    } else {
                        if (sdUrl == null) sdUrl = progUrl
                    }
                }
            }
        }

        val bestUrl = hdUrl ?: sdUrl ?: return null

        val thumb = videoObj.optJSONObject("thumbnailImage")?.optNonEmptyString("uri")
            ?: videoObj.optJSONObject("preferred_thumbnail")?.optJSONObject("image")?.optNonEmptyString("uri")

        val qualities = buildList {
            if (hdUrl != null) add("HD")
            if (sdUrl != null) add("SD")
        }

        return UnifiedMediaItem(
            mediaType = MediaType.VIDEO,
            url = bestUrl,
            sdUrl = sdUrl,
            thumbnailUrl = thumb,
            width = videoObj.optPositiveInt("width") ?: videoObj.optPositiveInt("original_width"),
            height = videoObj.optPositiveInt("height") ?: videoObj.optPositiveInt("original_height"),
            mediaId = videoObj.optNonEmptyString("id"),
            availableQualities = qualities
        )
    }

    private fun extractPhotoFromMedia(mediaObj: JSONObject?): UnifiedMediaItem? {
        if (mediaObj == null) return null

        val imgObj = mediaObj.optJSONObject("photo_image")
            ?: mediaObj.optJSONObject("image")
            ?: mediaObj.optJSONObject("viewer_image")
            ?: mediaObj.optJSONObject("large_share_image")
            ?: return null

        val uri = imgObj.optNonEmptyString("uri") ?: return null

        return UnifiedMediaItem(
            mediaType = MediaType.IMAGE,
            url = uri,
            width = imgObj.optPositiveInt("width"),
            height = imgObj.optPositiveInt("height"),
            mediaId = mediaObj.optNonEmptyString("id")
        )
    }

    private fun collectAttachmentMedia(att: JSONObject, out: MutableList<UnifiedMediaItem>) {
        // 1. Carousel / Multi-photo subattachments
        for (subKey in listOf("all_subattachments", "subattachments")) {
            val sub = att.optJSONObject(subKey)
            val nodes = sub?.optJSONArray("nodes")
            if (nodes != null && nodes.length() > 0) {
                for (i in 0 until nodes.length()) {
                    val node = nodes.optJSONObject(i) ?: continue
                    val media = node.optJSONObject("media") ?: continue
                    val vid = extractVideoFromNode(media)
                    if (vid != null) {
                        out.add(vid)
                    } else {
                        val photo = extractPhotoFromMedia(media)
                        if (photo != null) {
                            out.add(photo)
                        }
                    }
                }
                return
            }
        }

        // 2. Single media attachment
        val media = att.optJSONObject("media") ?: return
        val typename = media.optNonEmptyString("__typename").orEmpty()
        val hasVideoFields = typename == "Video" ||
            media.has("browser_native_hd_url") ||
            media.has("browser_native_sd_url") ||
            media.has("videoDeliveryLegacyFields")

        if (hasVideoFields) {
            val vid = extractVideoFromNode(media)
            if (vid != null) {
                out.add(vid)
                return
            }
        }

        extractPhotoFromMedia(media)?.let(out::add)
    }

    private fun walkForTargetStory(
        node: Any?,
        targetId: String?,
        foundStories: MutableList<JSONObject>,
        foundVideos: MutableList<JSONObject>
    ) {
        when (node) {
            is JSONObject -> {
                val attachments = node.optJSONArray("attachments")
                if (attachments != null && attachments.length() > 0) {
                    val postId = node.optNonEmptyString("post_id").orEmpty()
                    val legacyId = node.optNonEmptyString("legacy_fbid").orEmpty()
                    val storyId = node.optNonEmptyString("id").orEmpty()
                    val url = node.optNonEmptyString("url").orEmpty()
                    val isMatch = targetId == null ||
                        targetId == "fb_post" ||
                        targetId == postId ||
                        targetId == legacyId ||
                        url.contains(targetId) ||
                        storyId.contains(targetId)
                    if (isMatch) {
                        foundStories.add(node)
                    }
                }

                val creationStory = node.optJSONObject("creation_story")
                if (creationStory != null) {
                    val vidId = node.optNonEmptyString("id").orEmpty()
                    val pbId = creationStory.optJSONObject("short_form_video_context")
                        ?.optJSONObject("playback_video")
                        ?.optNonEmptyString("id")
                        .orEmpty()
                    val isMatch = targetId == null ||
                        targetId == "fb_post" ||
                        targetId == vidId ||
                        targetId == pbId
                    if (isMatch) {
                        foundVideos.add(node)
                    }
                }

                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    walkForTargetStory(node.opt(key), targetId, foundStories, foundVideos)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    walkForTargetStory(node.opt(i), targetId, foundStories, foundVideos)
                }
            }
        }
    }

    private fun extractAuthorAndCaption(storyObj: JSONObject): Pair<String, String> {
        var author = "facebook_user"
        val actors = storyObj.optJSONArray("actors")
        if (actors != null && actors.length() > 0) {
            actors.optJSONObject(0)?.optNonEmptyString("name")?.let { author = it }
        } else {
            storyObj.optJSONObject("owner")?.optNonEmptyString("name")?.let { author = it }
        }

        var caption = storyObj.optJSONObject("message")?.optNonEmptyString("text").orEmpty()
        if (caption.isEmpty()) {
            caption = storyObj.optJSONObject("comet_sections")
                ?.optJSONObject("content")
                ?.optJSONObject("story")
                ?.optJSONObject("message")
                ?.optNonEmptyString("text")
                .orEmpty()
        }

        return author to caption
    }

    internal fun unescapeHtml(input: String): String {
        var result = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")

        result = HTML_NUMERIC_ENTITY_REGEX.replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null) code.toChar().toString() else match.value
        }
        result = HTML_HEX_ENTITY_REGEX.replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null) code.toChar().toString() else match.value
        }
        return result
    }

    private fun JSONObject.optNonEmptyString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.optPositiveInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return optInt(key, -1).takeIf { it > 0 }
    }
}
