package com.devson.vedinsta.library.instagram

import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.HostBridge
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.MediaType
import com.devson.vedinsta.core.contract.PlatformExtractor
import com.devson.vedinsta.core.contract.UnifiedMediaItem
import com.devson.vedinsta.core.contract.UnifiedPostResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Self-contained Instagram [PlatformExtractor] for :vedinsta-library.
 * Delegates session lookup, native HTML scanning, and logging to [HostBridge].
 */
class InstagramPlatformExtractor(
    private val bridge: HostBridge,
    private val client: OkHttpClient = defaultClient
) : PlatformExtractor {

    companion object {
        private const val TAG = "IgPluginExtractor"
        private const val DEFAULT_APP_ID = "936619743392459"
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        private val SCRIPT_SJS_REGEX = Regex("""<script[^>]*data-sjs[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private val APP_JSON_REGEX = Regex("""<script[^>]*type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private val SHARE_REDIRECT_REGEX = Regex(
            "(?:instagr\\.am|instagram\\.com)/share/(?:(?:p|reel|reels|tv)/)?([A-Za-z0-9_-]+)",
            RegexOption.IGNORE_CASE
        )

        private val publicCookieJar = object : CookieJar {
            private val store = HashMap<String, List<Cookie>>()

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                if (url.host.contains("instagram.com")) {
                    val existing = store[url.host]?.associateBy { it.name }?.toMutableMap() ?: mutableMapOf()
                    cookies.forEach { existing[it.name] = it }
                    store[url.host] = existing.values.toList()
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                return if (url.host.contains("instagram.com")) {
                    store[url.host] ?: emptyList()
                } else {
                    emptyList()
                }
            }
        }

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .cookieJar(publicCookieJar)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }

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
        if (url.contains("/stories/", ignoreCase = true)) {
            val parts = parseStoryUrl(url)
            return parts.storyId ?: parts.highlightId ?: parts.username
        }
        return extractShortcode(url).takeIf { it.isNotEmpty() }
    }

    override suspend fun extract(url: String): UnifiedPostResult = withContext(Dispatchers.IO) {
        if (!canHandle(url)) {
            throw ExtractionException.UnsupportedUrl(url)
        }

        val resolvedInputUrl = if (isInstagramShareRedirect(url)) {
            resolveShareRedirectUrl(url)
        } else {
            url
        }

        if (resolvedInputUrl.contains("/stories/", ignoreCase = true)) {
            return@withContext extractStory(resolvedInputUrl)
        }

        val shortcode = extractShortcode(resolvedInputUrl)
        if (shortcode.isEmpty()) {
            throw ExtractionException.UnsupportedUrl(url)
        }

        val session = bridge.getInstagramSession()
        if (session != null) {
            val authResult = tryAuthenticatedExtraction(resolvedInputUrl, shortcode, session.first, session.second)
            if (authResult != null) {
                return@withContext authResult
            }
            bridge.log(TAG, "Authenticated endpoints returned no items for $shortcode; falling back to public path")
        }

        extractPublicWebpage(resolvedInputUrl, shortcode)
    }

    private fun tryAuthenticatedExtraction(
        sourceUrl: String,
        shortcode: String,
        cookieHeader: String,
        userAgent: String
    ): UnifiedPostResult? {
        val mediaId = shortcodeToId(shortcode)
        val csrfToken = extractCookieValue(cookieHeader, "csrftoken")
        val resolvedUa = userAgent.ifBlank { DEFAULT_UA }
        var sawAuthError = false

        val endpoints = listOf(
            "https://www.instagram.com/api/v1/media/$mediaId/info/" to true,
            "https://i.instagram.com/api/v1/media/$mediaId/info/" to false,
            "https://www.instagram.com/p/$shortcode/?__a=1&__d=dis" to true
        )

        for ((apiUrl, isSameOrigin) in endpoints) {
            val builder = Request.Builder()
                .url(apiUrl)
                .get()
                .header("User-Agent", resolvedUa)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-CSRFToken", csrfToken)
                .header("Cookie", cookieHeader)
                .header("Referer", "https://www.instagram.com/reel/$shortcode/")
                .header("Accept", "*/*")

            if (isSameOrigin) {
                builder
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Sec-Fetch-Dest", "empty")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Site", "same-origin")
            }

            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) {
                    throw ExtractionException.RateLimited(
                        platform = MediaPlatform.INSTAGRAM,
                        message = "Instagram rate limit reached (HTTP 429)."
                    )
                }
                if (response.code == 401 || response.code == 403) {
                    bridge.log(TAG, "Auth error ${response.code} on $apiUrl")
                    return@use
                }
                if (!response.isSuccessful) {
                    return@use
                }

                val body = response.body?.string().orEmpty()
                if (body.isEmpty() || !body.trimStart().startsWith("{")) return@use

                val root = JSONObject(body)
                val items = root.optJSONArray("items") ?: return@use
                if (items.length() == 0) return@use

                val item = items.getJSONObject(0)
                val username = item.optJSONObject("user")?.optString("username", "unknown") ?: "unknown"
                val caption = item.optJSONObject("caption")?.optString("text", "").orEmpty()
                val mediaItems = parseApiItemMedia(item)
                if (mediaItems.isEmpty()) return@use

                return UnifiedPostResult(
                    platform = MediaPlatform.INSTAGRAM,
                    sourceUrl = sourceUrl,
                    resolvedUrl = "https://www.instagram.com/p/$shortcode/",
                    postId = shortcode,
                    author = username,
                    caption = caption,
                    media = mediaItems,
                    requiresAuth = true
                )
            }
        }

        // Try authenticated webpage HTML (handles reels/posts where /media/{id}/info/ is restricted)
        val isReel = sourceUrl.contains("/reel/", ignoreCase = true) || sourceUrl.contains("/reels/", ignoreCase = true)
        val pageUrls = if (isReel) {
            listOf("https://www.instagram.com/reel/$shortcode/", "https://www.instagram.com/p/$shortcode/")
        } else {
            listOf("https://www.instagram.com/p/$shortcode/")
        }

        for (pageUrl in pageUrls) {
            val pageRequest = Request.Builder()
                .url(pageUrl)
                .get()
                .header("User-Agent", resolvedUa)
                .header("Cookie", cookieHeader)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Dest", "document")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Site", "none")
                .build()

            client.newCall(pageRequest).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    sawAuthError = true
                    return@use
                }
                if (!response.isSuccessful) return@use
                val html = response.body?.string().orEmpty()
                if (html.isEmpty() ||
                    response.request.url.encodedPath.contains("/accounts/login/") ||
                    html.contains("\"login_required\":true")
                ) {
                    sawAuthError = true
                    return@use
                }

                val sjsScripts = bridge.extractDataSjsScripts(html)
                    ?: SCRIPT_SJS_REGEX.findAll(html).map { it.groupValues[1] }.toList()
                val candidateScripts = sjsScripts.ifEmpty {
                    APP_JSON_REGEX.findAll(html).map { it.groupValues[1] }.toList()
                }
                for (script in candidateScripts) {
                    if (!script.contains("xdt_shortcode_media") &&
                        !script.contains("shortcode_media") &&
                        !script.contains("xdt_api__v1__media__shortcode__web_info") &&
                        !script.contains("xig_polaris_media")
                    ) {
                        continue
                    }
                    val parsed = parseEmbeddedScript(script, sourceUrl, pageUrl, shortcode)
                    if (parsed != null && parsed.media.isNotEmpty()) {
                        return parsed.copy(requiresAuth = true)
                    }
                }
            }
        }

        if (sawAuthError) {
            throw ExtractionException.AuthRequired(
                platform = MediaPlatform.INSTAGRAM,
                message = "SESSION_EXPIRED: Your Instagram session has expired or needs verification. Please sign in again."
            )
        }
        return null
    }

    private data class StoryParts(
        val username: String?,
        val highlightId: String?,
        val storyId: String?,
        val cleanUrl: String
    )

    private fun parseStoryUrl(inputUrl: String): StoryParts {
        val noFrag = inputUrl.trim().substringBefore('#')
        val urlNoQuery = noFrag.substringBefore('?')
        val query = noFrag.substringAfter('?', "")
        val storyMediaId = query.split('&')
            .firstOrNull { it.startsWith("story_media_id=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }

        val cleanPath = urlNoQuery
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .removePrefix("m.")
            .removePrefix("instagram.com")
            .removePrefix("instagr.am")
            .trim('/')
        val segments = cleanPath.split('/').filter { it.isNotEmpty() }

        var username: String? = null
        var highlightId: String? = null
        var storyId: String? = storyMediaId
        if (segments.size >= 2 && segments[0].equals("stories", ignoreCase = true)) {
            if (segments[1].equals("highlights", ignoreCase = true)) {
                highlightId = segments.getOrNull(2)
                storyId = segments.getOrNull(3) ?: storyId
            } else {
                username = segments[1]
                storyId = segments.getOrNull(2) ?: storyId
            }
        }
        val cleanUrl = when {
            highlightId != null -> if (storyId != null) {
                "https://www.instagram.com/stories/highlights/$highlightId/?story_media_id=$storyId"
            } else {
                "https://www.instagram.com/stories/highlights/$highlightId/"
            }
            username != null -> if (storyId != null) {
                "https://www.instagram.com/stories/$username/$storyId/"
            } else {
                "https://www.instagram.com/stories/$username/"
            }
            else -> urlNoQuery
        }
        return StoryParts(username, highlightId, storyId, cleanUrl)
    }

    private fun extractStory(sourceUrl: String): UnifiedPostResult {
        val session = bridge.getInstagramSession()
            ?: throw ExtractionException.AuthRequired(
                platform = MediaPlatform.INSTAGRAM,
                message = "Authentication required to download Instagram stories. Please sign in."
            )
        val cookieHeader = session.first
        val resolvedUa = session.second.ifBlank { DEFAULT_UA }
        val csrfToken = extractCookieValue(cookieHeader, "csrftoken")
        val storyParts = parseStoryUrl(sourceUrl)

        // 1. Direct story media lookup if storyId is available
        val targetStoryId = storyParts.storyId
        if (!targetStoryId.isNullOrBlank()) {
            for (apiUrl in listOf(
                "https://www.instagram.com/api/v1/media/$targetStoryId/info/",
                "https://i.instagram.com/api/v1/media/$targetStoryId/info/"
            )) {
                val req = Request.Builder()
                    .url(apiUrl)
                    .get()
                    .header("User-Agent", resolvedUa)
                    .header("X-IG-App-ID", DEFAULT_APP_ID)
                    .header("X-CSRFToken", csrfToken)
                    .header("Cookie", cookieHeader)
                    .header("Referer", "https://www.instagram.com/")
                    .header("Accept", "*/*")
                    .build()
                runCatching {
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403) {
                            throw ExtractionException.AuthRequired(
                                platform = MediaPlatform.INSTAGRAM,
                                message = "SESSION_EXPIRED: Your Instagram session has expired or needs verification. Please sign in again."
                            )
                        }
                        if (!resp.isSuccessful) return@use
                        val root = JSONObject(resp.body?.string().orEmpty())
                        val item = root.optJSONArray("items")?.optJSONObject(0) ?: return@use
                        val mediaItems = parseApiItemMedia(item)
                        if (mediaItems.isNotEmpty()) {
                            val owner = item.optJSONObject("user")?.optString("username")
                                ?.takeIf { it.isNotBlank() } ?: storyParts.username ?: "unknown"
                            return UnifiedPostResult(
                                platform = MediaPlatform.INSTAGRAM,
                                sourceUrl = sourceUrl,
                                resolvedUrl = storyParts.cleanUrl,
                                postId = targetStoryId,
                                author = owner,
                                caption = "Story by @$owner",
                                media = mediaItems,
                                requiresAuth = true
                            )
                        }
                    }
                }.onFailure { if (it is ExtractionException) throw it }
            }
        }

        // 2. Resolve userId from username or highlightId
        val targetId = when {
            !storyParts.highlightId.isNullOrBlank() -> "highlight:${storyParts.highlightId}"
            !storyParts.username.isNullOrBlank() -> {
                resolveUserIdForStory(storyParts.username, cookieHeader, csrfToken, resolvedUa)
            }
            else -> null
        } ?: throw ExtractionException.PrivateOrUnavailable(
            platform = MediaPlatform.INSTAGRAM,
            message = "Could not resolve Instagram story account or highlight ID from link."
        )

        val feedUrls = listOf(
            "https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$targetId",
            "https://i.instagram.com/api/v1/feed/reels_media/?reel_ids=$targetId"
        )
        for (feedUrl in feedUrls) {
            val req = Request.Builder()
                .url(feedUrl)
                .get()
                .header("User-Agent", resolvedUa)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-CSRFToken", csrfToken)
                .header("Cookie", cookieHeader)
                .header("Referer", "https://www.instagram.com/")
                .header("Accept", "*/*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    throw ExtractionException.AuthRequired(
                        platform = MediaPlatform.INSTAGRAM,
                        message = "SESSION_EXPIRED: Your Instagram session has expired or needs verification. Please sign in again."
                    )
                }
                if (resp.code == 429) {
                    throw ExtractionException.RateLimited(
                        platform = MediaPlatform.INSTAGRAM,
                        message = "Instagram rate limit reached (HTTP 429)."
                    )
                }
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string().orEmpty()
                if (!body.startsWith("{")) return@use
                val root = JSONObject(body)
                val reelObj = root.optJSONObject("reels")?.optJSONObject(targetId)
                    ?: root.optJSONArray("reels_media")?.optJSONObject(0)
                    ?: return@use
                val itemsArr = reelObj.optJSONArray("items") ?: return@use
                val matchedItems = mutableListOf<UnifiedMediaItem>()
                for (i in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(i) ?: continue
                    val pk = item.optString("pk", "")
                    val idStr = item.optString("id", "").substringBefore('_')
                    if (!targetStoryId.isNullOrBlank() && pk != targetStoryId && idStr != targetStoryId) {
                        continue
                    }
                    matchedItems.addAll(parseApiItemMedia(item))
                }
                if (matchedItems.isNotEmpty()) {
                    val owner = reelObj.optJSONObject("user")?.optString("username")
                        ?.takeIf { it.isNotBlank() } ?: storyParts.username ?: "unknown"
                    return UnifiedPostResult(
                        platform = MediaPlatform.INSTAGRAM,
                        sourceUrl = sourceUrl,
                        resolvedUrl = storyParts.cleanUrl,
                        postId = targetStoryId ?: storyParts.highlightId ?: owner,
                        author = owner,
                        caption = "Story by @$owner",
                        media = matchedItems,
                        requiresAuth = true
                    )
                }
            }
        }

        throw ExtractionException.PrivateOrUnavailable(
            platform = MediaPlatform.INSTAGRAM,
            message = "Story is unavailable or has expired."
        )
    }

    private fun resolveUserIdForStory(
        username: String,
        cookieHeader: String,
        csrfToken: String,
        userAgent: String
    ): String? {
        for (url in listOf(
            "https://i.instagram.com/api/v1/users/web_profile_info/?username=$username",
            "https://www.instagram.com/api/v1/users/web_profile_info/?username=$username"
        )) {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", userAgent)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-CSRFToken", csrfToken)
                .header("Cookie", cookieHeader)
                .header("Referer", "https://www.instagram.com/$username/")
                .header("Accept", "*/*")
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    if (!body.startsWith("{")) return@use
                    val userId = JSONObject(body)
                        .optJSONObject("data")
                        ?.optJSONObject("user")
                        ?.optString("id")
                        ?.takeIf { it.isNotBlank() }
                    if (userId != null) return userId
                }
            }
        }
        return null
    }

    private fun extractPublicWebpage(sourceUrl: String, shortcode: String): UnifiedPostResult {
        val pageUrl = "https://www.instagram.com/p/$shortcode/"
        val request = Request.Builder()
            .url(pageUrl)
            .get()
            .header("User-Agent", DEFAULT_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403 || response.code == 302) {
                throw ExtractionException.AuthRequired(
                    platform = MediaPlatform.INSTAGRAM,
                    message = "Instagram webpage returned HTTP ${response.code}"
                )
            }
            if (!response.isSuccessful) {
                throw ExtractionException.NetworkError("Instagram returned HTTP ${response.code}")
            }

            val html = response.body?.string()
                ?: throw ExtractionException.NetworkError("Empty HTML response from Instagram")

            if (response.request.url.encodedPath.contains("/accounts/login/") ||
                html.contains("\"login_required\"")
            ) {
                throw ExtractionException.AuthRequired(
                    platform = MediaPlatform.INSTAGRAM,
                    message = "Instagram redirected to login page."
                )
            }

            // 1. Try native C++ script extraction via HostBridge, falling back to Regex
            val sjsScripts = bridge.extractDataSjsScripts(html)
                ?: SCRIPT_SJS_REGEX.findAll(html).map { it.groupValues[1] }.toList()
            val candidateScripts = sjsScripts.ifEmpty {
                APP_JSON_REGEX.findAll(html).map { it.groupValues[1] }.toList()
            }

            for (script in candidateScripts) {
                if (!script.contains("xdt_shortcode_media") &&
                    !script.contains("shortcode_media") &&
                    !script.contains("xdt_api__v1__media__shortcode__web_info") &&
                    !script.contains("xig_polaris_media")
                ) {
                    continue
                }

                val parsed = parseEmbeddedScript(script, sourceUrl, pageUrl, shortcode)
                if (parsed != null && parsed.media.isNotEmpty()) {
                    return parsed
                }
            }

            // 2. OpenGraph meta tag fallback via HostBridge (C++), falling back to Jsoup
            val videoUrl = bridge.extractMetaTag(html, "og:video")
                ?: Jsoup.parse(html).select("meta[property=og:video]").attr("content").takeIf { it.isNotEmpty() }
            val imageUrl = bridge.extractMetaTag(html, "og:image")
                ?: Jsoup.parse(html).select("meta[property=og:image]").attr("content").takeIf { it.isNotEmpty() }

            if (videoUrl.isNullOrEmpty() && imageUrl.isNullOrEmpty()) {
                // Fallback to public GraphQL and legacy endpoints before reporting gating/unavailable
                tryPublicGraphQlOrLegacy(sourceUrl, pageUrl, shortcode)?.let { return it }

                val gatingReason = checkOembedGatingReason(shortcode)
                if (gatingReason != null) {
                    throw ExtractionException.AuthRequired(
                        platform = MediaPlatform.INSTAGRAM,
                        message = gatingReason
                    )
                }
                throw ExtractionException.PrivateOrUnavailable(
                    platform = MediaPlatform.INSTAGRAM,
                    message = "Post not found or requires login."
                )
            }

            val isVideo = !videoUrl.isNullOrEmpty()
            val mediaUrl = if (isVideo) videoUrl!! else imageUrl!!
            val thumbUrl = imageUrl ?: videoUrl

            val ogTitle = bridge.extractMetaTag(html, "og:title").orEmpty()
            val author = Regex("([^ ]+) on Instagram").find(ogTitle)?.groupValues?.getOrNull(1)
                ?: Regex("by ([^ ]+)").find(ogTitle)?.groupValues?.getOrNull(1)
                ?: "unknown"
            val caption = bridge.extractMetaTag(html, "og:description").orEmpty()

            return UnifiedPostResult(
                platform = MediaPlatform.INSTAGRAM,
                sourceUrl = sourceUrl,
                resolvedUrl = pageUrl,
                postId = shortcode,
                author = author,
                caption = caption,
                media = listOf(
                    UnifiedMediaItem(
                        mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                        url = mediaUrl,
                        thumbnailUrl = thumbUrl
                    )
                ),
                requiresAuth = false
            )
        }
    }

    private fun parseEmbeddedScript(
        script: String,
        sourceUrl: String,
        resolvedUrl: String,
        shortcode: String
    ): UnifiedPostResult? {
        val root = try {
            JSONObject(script)
        } catch (_: Exception) {
            return null
        }
        val mediaObj = findMediaJson(root) ?: return null

        // GraphQL / ShortcodeMedia format
        if (mediaObj.has("edge_sidecar_to_children") ||
            (mediaObj.has("display_url") && !mediaObj.has("image_versions2"))
        ) {
            val items = mutableListOf<UnifiedMediaItem>()
            val edges = mediaObj.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
            if (edges != null && edges.length() > 0) {
                for (i in 0 until edges.length()) {
                    val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                    mapGraphQlNode(node)?.let { items.add(it) }
                }
            } else {
                mapGraphQlNode(mediaObj)?.let { items.add(it) }
            }
            val author = mediaObj.optJSONObject("owner")?.optString("username", "unknown") ?: "unknown"
            val caption = mediaObj.optJSONObject("edge_media_to_caption")
                ?.optJSONArray("edges")
                ?.optJSONObject(0)
                ?.optJSONObject("node")
                ?.optString("text", "")
                .orEmpty()
            return UnifiedPostResult(
                platform = MediaPlatform.INSTAGRAM,
                sourceUrl = sourceUrl,
                resolvedUrl = resolvedUrl,
                postId = shortcode,
                author = author,
                caption = caption,
                media = items,
                requiresAuth = false
            )
        }

        // LegacyMediaItem format
        val items = parseApiItemMedia(mediaObj)
        if (items.isEmpty()) return null
        val author = mediaObj.optJSONObject("user")?.optString("username", "unknown") ?: "unknown"
        val caption = mediaObj.optJSONObject("caption")?.optString("text", "").orEmpty()
        return UnifiedPostResult(
            platform = MediaPlatform.INSTAGRAM,
            sourceUrl = sourceUrl,
            resolvedUrl = resolvedUrl,
            postId = shortcode,
            author = author,
            caption = caption,
            media = items,
            requiresAuth = false
        )
    }

    private fun findMediaJson(node: Any?): JSONObject? {
        when (node) {
            is JSONObject -> {
                for (key in listOf("xdt_shortcode_media", "shortcode_media", "xig_polaris_media")) {
                    node.optJSONObject(key)?.let { return it }
                }
                node.optJSONObject("xdt_api__v1__media__shortcode__web_info")
                    ?.optJSONArray("items")
                    ?.optJSONObject(0)
                    ?.let { return it }

                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = findMediaJson(node.opt(keys.next()))
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findMediaJson(node.opt(i))
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun mapGraphQlNode(node: JSONObject): UnifiedMediaItem? {
        val isVideo = node.optBoolean("is_video", false)
        val url = if (isVideo) {
            node.optString("video_url", "").ifEmpty { node.optString("display_url", "") }
        } else {
            node.optString("display_url", "")
        }
        if (url.isEmpty()) return null

        val thumb = node.optString("display_url", "").takeIf { it.isNotEmpty() }
        val dims = node.optJSONObject("dimensions")
        return UnifiedMediaItem(
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
            url = url,
            thumbnailUrl = thumb,
            width = dims?.optInt("width", 0)?.takeIf { it > 0 },
            height = dims?.optInt("height", 0)?.takeIf { it > 0 }
        )
    }

    private fun parseApiItemMedia(item: JSONObject): List<UnifiedMediaItem> {
        val result = mutableListOf<UnifiedMediaItem>()
        val carousel = item.optJSONArray("carousel_media")
        if (carousel != null && carousel.length() > 0) {
            for (i in 0 until carousel.length()) {
                val child = carousel.optJSONObject(i) ?: continue
                mapApiSingleNode(child)?.let { result.add(it) }
            }
        } else {
            mapApiSingleNode(item)?.let { result.add(it) }
        }
        return result
    }

    private fun mapApiSingleNode(node: JSONObject): UnifiedMediaItem? {
        val videoVersions = node.optJSONArray("video_versions")
        val imageCandidates = node.optJSONObject("image_versions2")?.optJSONArray("candidates")

        val bestImage = imageCandidates?.optJSONObject(0)
        val thumbUrl = bestImage?.optString("url", "")?.takeIf { it.isNotEmpty() }

        if (videoVersions != null && videoVersions.length() > 0) {
            val bestVideo = videoVersions.optJSONObject(0)
            val videoUrl = bestVideo?.optString("url", "").orEmpty()
            if (videoUrl.isNotEmpty()) {
                val sdUrl = videoVersions.optJSONObject(videoVersions.length() - 1)
                    ?.optString("url", "")
                    ?.takeIf { it.isNotEmpty() && it != videoUrl }
                return UnifiedMediaItem(
                    mediaType = MediaType.VIDEO,
                    url = videoUrl,
                    sdUrl = sdUrl,
                    thumbnailUrl = thumbUrl,
                    width = bestVideo?.optInt("width", 0)?.takeIf { it > 0 },
                    height = bestVideo?.optInt("height", 0)?.takeIf { it > 0 }
                )
            }
        }

        val imageUrl = bestImage?.optString("url", "").orEmpty()
        if (imageUrl.isEmpty()) return null

        return UnifiedMediaItem(
            mediaType = MediaType.IMAGE,
            url = imageUrl,
            thumbnailUrl = imageUrl,
            width = bestImage?.optInt("width", 0)?.takeIf { it > 0 },
            height = bestImage?.optInt("height", 0)?.takeIf { it > 0 }
        )
    }

    private fun extractShortcode(input: String): String {
        var sc = input.trim()
        if (sc.contains("instagram.com/", ignoreCase = true) || sc.contains("instagr.am/", ignoreCase = true)) {
            for (segment in listOf("/p/", "/reel/", "/reels/", "/tv/")) {
                if (sc.contains(segment, ignoreCase = true)) {
                    sc = sc.substringAfter(segment).trimStart('/')
                    sc = sc.substringBefore('/')
                    sc = sc.substringBefore('?')
                    sc = sc.substringBefore('#')
                    return sc
                }
            }
            return ""
        }
        return sc.substringBefore('?').substringBefore('#')
    }

    private fun shortcodeToId(sc: String): String {
        val alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        var n = BigInteger.ZERO
        val sixtyFour = BigInteger.valueOf(64)
        for (c in sc) {
            val index = alpha.indexOf(c)
            if (index != -1) {
                n = n.multiply(sixtyFour).add(BigInteger.valueOf(index.toLong()))
            }
        }
        return n.toString()
    }

    private fun isInstagramShareRedirect(url: String): Boolean {
        return SHARE_REDIRECT_REGEX.containsMatchIn(url.trim())
    }

    private fun extractNextRedirectTarget(url: String): String? {
        if (!url.contains("/accounts/login/", ignoreCase = true)) return null
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return null
        val nextParam = query.split('&')
            .firstOrNull { it.startsWith("next=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val decoded = try {
            URLDecoder.decode(nextParam, "UTF-8")
        } catch (_: Exception) {
            return null
        }
        val resolved = when {
            decoded.startsWith("http://", ignoreCase = true) ||
                decoded.startsWith("https://", ignoreCase = true) -> decoded
            decoded.startsWith("/") -> "https://www.instagram.com$decoded"
            else -> return null
        }
        return resolved.substringBefore('?').substringBefore('#')
    }

    private fun resolveShareRedirectUrl(url: String): String {
        val cleanInput = url.trim().substringBefore('?').substringBefore('#')
        return try {
            val request = Request.Builder()
                .url(cleanInput)
                .get()
                .header("User-Agent", DEFAULT_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Dest", "document")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Site", "none")
                .build()

            client.newCall(request).execute().use { response ->
                val finalUrl = response.header("Location")
                    ?.takeIf { response.isRedirect && it.isNotBlank() }
                    ?: response.request.url.toString()

                val loginTarget = extractNextRedirectTarget(finalUrl)
                if (!loginTarget.isNullOrBlank() && !isInstagramShareRedirect(loginTarget)) {
                    return@use loginTarget
                }

                if (!isInstagramShareRedirect(finalUrl)) {
                    finalUrl.substringBefore('?').substringBefore('#')
                } else {
                    cleanInput
                }
            }
        } catch (_: Exception) {
            cleanInput
        }
    }

    private fun extractCookieValue(cookieHeader: String, name: String): String {
        return cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            .orEmpty()
    }

    private fun tryPublicGraphQlOrLegacy(
        sourceUrl: String,
        resolvedUrl: String,
        shortcode: String
    ): UnifiedPostResult? {
        try {
            val baseUrl = HttpUrl.Builder().scheme("https").host("www.instagram.com").build()
            if (publicCookieJar.loadForRequest(baseUrl).none { it.name == "csrftoken" }) {
                val warmReq = Request.Builder()
                    .url("https://www.instagram.com/")
                    .get()
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "none")
                    .build()
                runCatching { client.newCall(warmReq).execute().use { it.body?.string() } }
            }
            val csrf = publicCookieJar.loadForRequest(baseUrl).firstOrNull { it.name == "csrftoken" }?.value.orEmpty()
            val variables = JSONObject().apply {
                put("shortcode", shortcode)
                put("__relay_internal__pv__PolarisAIGMMediaWebLabelEnabledrelayprovider", false)
            }.toString()
            val formBody = FormBody.Builder()
                .add("doc_id", "29632631486333815")
                .add("variables", variables)
                .add("server_timestamps", "true")
                .build()
            val gqlReq = Request.Builder()
                .url("https://www.instagram.com/graphql/query")
                .post(formBody)
                .header("User-Agent", DEFAULT_UA)
                .header("X-CSRFToken", csrf)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Sec-Fetch-Dest", "empty")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Site", "same-origin")
                .header("Referer", resolvedUrl)
                .build()
            client.newCall(gqlReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.startsWith("{")) {
                        parseEmbeddedScript(body, sourceUrl, resolvedUrl, shortcode)?.let {
                            if (it.media.isNotEmpty()) return it
                        }
                    }
                }
            }
        } catch (e: Exception) {
            bridge.log(TAG, "Public GraphQL fallback failed: ${e.message}")
        }

        try {
            val legacyReq = Request.Builder()
                .url("https://www.instagram.com/p/$shortcode/?__a=1&__d=dis")
                .get()
                .header("User-Agent", DEFAULT_UA)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Sec-Fetch-Dest", "empty")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Site", "same-origin")
                .build()
            client.newCall(legacyReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.startsWith("{")) {
                        val root = JSONObject(body)
                        val items = root.optJSONArray("items")
                        val item = items?.optJSONObject(0)
                        if (item != null) {
                            val mediaItems = parseApiItemMedia(item)
                            if (mediaItems.isNotEmpty()) {
                                return UnifiedPostResult(
                                    platform = MediaPlatform.INSTAGRAM,
                                    sourceUrl = sourceUrl,
                                    resolvedUrl = resolvedUrl,
                                    postId = shortcode,
                                    author = item.optJSONObject("user")?.optString("username", "unknown") ?: "unknown",
                                    caption = item.optJSONObject("caption")?.optString("text", "").orEmpty(),
                                    media = mediaItems,
                                    requiresAuth = false
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            bridge.log(TAG, "Legacy ?__a=1 fallback failed: ${e.message}")
        }
        return null
    }

    private fun checkOembedGatingReason(shortcode: String): String? {
        return try {
            val oembedUrl = "https://www.instagram.com/api/v1/oembed/?url=https://www.instagram.com/p/$shortcode/"
            val request = Request.Builder()
                .url(oembedUrl)
                .get()
                .header("User-Agent", DEFAULT_UA)
                .header("X-IG-App-ID", DEFAULT_APP_ID)
                .header("X-Requested-With", "XMLHttpRequest")
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    body.contains("geoblock_required") || body.contains("gating_type") ->
                        "This post is age- or audience-restricted and requires an eligible logged-in Instagram account."
                    body.contains("\"require_login\":true") || response.code == 401 || response.code == 403 ->
                        "Instagram requires login to view this post."
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
