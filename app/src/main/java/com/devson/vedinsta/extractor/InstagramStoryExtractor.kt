package com.devson.vedinsta.extractor

import android.util.Log
import com.devson.vedinsta.model.MediaQuality
import com.devson.vedinsta.model.ThumbnailQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class StoryUrlInfo(
    val cleanUrl: String,
    val username: String? = null,
    val highlightId: String? = null,
    val storyId: String? = null
)

object InstagramStoryExtractor {

    private const val TAG = "InstagramStoryExtractor"
    private const val MOBILE_USER_AGENT = "Instagram 275.0.0.27.98 Android (33/13; 420dpi; 1080x2400; Google/google; Pixel 7; cheetah; arm64-v8a; en_US; 458229440)"

    /**
     * Cleans an Instagram story URL, strips tracking parameters, and extracts story metadata.
     */
    fun cleanAndParseStoryUrl(inputUrl: String): StoryUrlInfo {
        var rawUrl = inputUrl.trim()
        val fragmentIndex = rawUrl.indexOf("#")
        if (fragmentIndex != -1) {
            rawUrl = rawUrl.substring(0, fragmentIndex)
        }

        val urlNoQuery = if (rawUrl.contains("?")) rawUrl.substringBefore("?") else rawUrl
        val queryStr = if (rawUrl.contains("?")) rawUrl.substringAfter("?") else ""

        val queryParams = mutableMapOf<String, String>()
        if (queryStr.isNotEmpty()) {
            queryStr.split("&").forEach { param ->
                val parts = param.split("=")
                if (parts.size == 2) {
                    queryParams[parts[0].trim()] = parts[1].trim()
                }
            }
        }

        val storyMediaIdFromQuery = queryParams["story_media_id"]

        val cleanPath = urlNoQuery
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .removePrefix("instagram.com")
            .trim('/')

        val segments = cleanPath.split("/").filter { it.isNotEmpty() }

        var username: String? = null
        var highlightId: String? = null
        var storyId: String? = storyMediaIdFromQuery

        if (segments.size >= 2 && segments[0].equals("stories", ignoreCase = true)) {
            val second = segments[1]
            if (second.equals("highlights", ignoreCase = true)) {
                if (segments.size >= 3) {
                    highlightId = segments[2]
                }
                if (segments.size >= 4) {
                    storyId = segments[3]
                }
            } else {
                username = second
                if (segments.size >= 3) {
                    storyId = segments[2]
                }
            }
        }

        val cleanUrl = when {
            highlightId != null -> {
                val base = "https://www.instagram.com/stories/highlights/$highlightId/"
                if (storyId != null) "$base?story_media_id=$storyId" else base
            }
            username != null -> {
                val base = "https://www.instagram.com/stories/$username/"
                if (storyId != null) "$base$storyId/" else base
            }
            else -> rawUrl
        }

        return StoryUrlInfo(
            cleanUrl = cleanUrl,
            username = username,
            highlightId = highlightId,
            storyId = storyId
        )
    }

    /**
     * Downloads and extracts an Instagram story using account cookies.
     * Ensures only the specific target story item is extracted if a storyId is provided.
     */
    suspend fun extractStory(
        url: String,
        cookieFilePath: String,
        userAgent: String? = null,
        appId: String? = null,
        timeoutSeconds: Int = 15,
        userQualityPreference: MediaQuality = MediaQuality.HIGH,
        thumbnailQualityPreference: ThumbnailQuality = ThumbnailQuality.LOWEST
    ): String = withContext(Dispatchers.IO) {
        val cookieFile = File(cookieFilePath)
        if (!cookieFile.exists()) {
            return@withContext JSONObject().apply {
                put("status", "login_required")
                put("message", "Authentication required to download Instagram stories. Please log into your Instagram account.")
            }.toString()
        }

        val cookies = InstagramNativeExtractor.parseCookies(cookieFile)
        if (!cookies.containsKey("sessionid")) {
            return@withContext JSONObject().apply {
                put("status", "login_required")
                put("message", "Session cookie (sessionid) not found. Please log into Instagram again.")
            }.toString()
        }

        val storyInfo = cleanAndParseStoryUrl(url)

        // 1. Direct Single Story Lookup via media info endpoint if storyId is numeric
        val targetStoryId = storyInfo.storyId
        if (!targetStoryId.isNullOrEmpty() && targetStoryId.all { it.isDigit() }) {
            val mediaInfoAttempts = listOf(
                Triple("https://www.instagram.com/api/v1/media/$targetStoryId/info/", userAgent, Pair(false, true)),
                Triple("https://i.instagram.com/api/v1/media/$targetStoryId/info/", MOBILE_USER_AGENT, Pair(true, false))
            )
            for ((mediaInfoUrl, ua, flags) in mediaInfoAttempts) {
                try {
                    val mediaInfoStr = InstagramNativeExtractor.performGetRequest(
                        urlStr = mediaInfoUrl,
                        cookies = cookies,
                        userAgent = ua,
                        appId = appId,
                        timeoutSeconds = timeoutSeconds,
                        forceUserAgent = flags.first,
                        isAjax = flags.second,
                        recordSuspensionOn429 = false
                    )
                    if (isHtmlResponse(mediaInfoStr)) {
                        Log.w(TAG, "media info returned HTML from $mediaInfoUrl")
                        continue
                    }
                    val mediaInfoJson = JSONObject(mediaInfoStr)
                    val items = mediaInfoJson.optJSONArray("items")
                    if (items != null && items.length() > 0) {
                        val mediaList = InstagramNativeExtractor.parseItems(
                            data = mediaInfoJson,
                            userQualityPreference = userQualityPreference,
                            thumbnailQualityPreference = thumbnailQualityPreference
                        )
                        val ownerUsername = items.getJSONObject(0).optJSONObject("user")?.optString("username")
                            ?: storyInfo.username ?: "unknown"

                        return@withContext JSONObject().apply {
                            put("status", "success")
                            put("username", ownerUsername)
                            put("caption", "Story by @$ownerUsername")
                            put("media", mediaList)
                            put("media_count", mediaList.length())
                            put("shortcode", targetStoryId)
                            put("clean_url", storyInfo.cleanUrl)
                        }.toString()
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Direct story media info lookup failed at $mediaInfoUrl for $targetStoryId: ${e.message}")
                }
            }
        }

        // 2. Reel Feed Lookup via username or highlight ID
        val targetId = when {
            !storyInfo.highlightId.isNullOrEmpty() -> "highlight:${storyInfo.highlightId}"
            !storyInfo.username.isNullOrEmpty() -> {
                resolveUserIdFromUsername(storyInfo.username, cookies, userAgent, appId, timeoutSeconds)
            }
            else -> null
        }

        if (targetId.isNullOrEmpty()) {
            return@withContext JSONObject().apply {
                put("status", "error")
                put("message", "Could not resolve Instagram story account or highlight ID from link.")
            }.toString()
        }

        try {
            val isHighlight = targetId.startsWith("highlight:")
            val storyFeedAttempts = mutableListOf(
                Triple("https://www.instagram.com/api/v1/feed/reels_media/?reel_ids=$targetId", userAgent, Pair(false, true)),
                Triple("https://i.instagram.com/api/v1/feed/reels_media/?reel_ids=$targetId", MOBILE_USER_AGENT, Pair(true, false))
            )
            if (!isHighlight && targetId.all { it.isDigit() }) {
                storyFeedAttempts.add(
                    Triple("https://i.instagram.com/api/v1/feed/user/$targetId/story/", MOBILE_USER_AGENT, Pair(true, false))
                )
            }

            var data: JSONObject? = null
            var lastRateLimit: InstagramRateLimitException? = null
            var lastHttpError: HTTPException? = null
            var lastErrorMsg: String? = null

            for ((apiUrl, ua, flags) in storyFeedAttempts) {
                try {
                    val responseStr = InstagramNativeExtractor.performGetRequest(
                        urlStr = apiUrl,
                        cookies = cookies,
                        userAgent = ua,
                        appId = appId,
                        timeoutSeconds = timeoutSeconds,
                        forceUserAgent = flags.first,
                        isAjax = flags.second,
                        recordSuspensionOn429 = false
                    )
                    if (isHtmlResponse(responseStr)) {
                        Log.w(TAG, "Story API returned HTML from $apiUrl, trying next fallback")
                        lastErrorMsg = "Instagram returned HTML instead of story JSON"
                        continue
                    }
                    val parsed = JSONObject(responseStr)
                    if (parsed.optString("status") == "fail") {
                        lastErrorMsg = parsed.optString("message", "Instagram story API failed")
                        Log.w(TAG, "Story API returned fail from $apiUrl: $lastErrorMsg")
                        continue
                    }
                    data = parsed
                    break
                } catch (e: InstagramRateLimitException) {
                    lastRateLimit = e
                    Log.w(TAG, "Rate limit hit at $apiUrl, trying next fallback")
                } catch (e: HTTPException) {
                    lastHttpError = e
                    Log.w(TAG, "HTTP ${e.statusCode} at $apiUrl: ${e.message}")
                } catch (e: Exception) {
                    lastErrorMsg = e.message
                    Log.w(TAG, "Story API failed at $apiUrl: ${e.message}")
                }
            }

            if (data == null) {
                if (lastRateLimit != null && lastHttpError == null && lastErrorMsg == null) {
                    throw lastRateLimit
                }
                if (lastHttpError != null) {
                    throw lastHttpError
                }
                if (lastRateLimit != null) {
                    throw lastRateLimit
                }
                return@withContext JSONObject().apply {
                    put("status", "error")
                    put("message", lastErrorMsg ?: "Failed to fetch story data from Instagram.")
                }.toString()
            }

            val reelsObj = data.optJSONObject("reels")
            val reelKey = targetId.removePrefix("highlight:")
            val reelData = data.optJSONObject("reel")
                ?: reelsObj?.optJSONObject(targetId)
                ?: reelsObj?.optJSONObject(reelKey)
                ?: reelsObj?.keys()?.asSequence()?.firstOrNull()?.let { reelsObj.optJSONObject(it) }
                ?: data.optJSONArray("reels_media")?.optJSONObject(0)

            if (reelData == null) {
                return@withContext JSONObject().apply {
                    put("status", "not_found")
                    put("message", "Story data not found for target user or highlight.")
                }.toString()
            }

            val items = reelData.optJSONArray("items")
            if (items == null || items.length() == 0) {
                return@withContext JSONObject().apply {
                    put("status", "not_found")
                    put("message", "No active stories found for this account or highlight.")
                }.toString()
            }

            val filteredItems = JSONArray()

            if (!targetStoryId.isNullOrEmpty()) {
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    val pk = item.optString("pk")
                    val itemId = item.optString("id")
                    val code = item.optString("code")

                    val isMatch = pk == targetStoryId ||
                            itemId == targetStoryId ||
                            itemId.startsWith("${targetStoryId}_") ||
                            code.equals(targetStoryId, ignoreCase = true)

                    if (isMatch) {
                        filteredItems.put(item)
                        break
                    }
                }

                if (filteredItems.length() == 0) {
                    return@withContext JSONObject().apply {
                        put("status", "not_found")
                        put("message", "Requested story item ($targetStoryId) was not found or has expired.")
                    }.toString()
                }
            } else {
                for (i in 0 until items.length()) {
                    filteredItems.put(items.getJSONObject(i))
                }
            }

            val wrapperJson = JSONObject().apply {
                put("items", filteredItems)
            }

            val mediaList = InstagramNativeExtractor.parseItems(
                data = wrapperJson,
                userQualityPreference = userQualityPreference,
                thumbnailQualityPreference = thumbnailQualityPreference
            )

            val ownerUsername = reelData.optJSONObject("user")?.optString("username", "") ?: storyInfo.username ?: "unknown"
            val shortcode = targetStoryId ?: "story_${System.currentTimeMillis()}"

            JSONObject().apply {
                put("status", "success")
                put("username", ownerUsername)
                put("caption", "Story by @$ownerUsername")
                put("media", mediaList)
                put("media_count", mediaList.length())
                put("shortcode", shortcode)
                put("clean_url", storyInfo.cleanUrl)
            }.toString()

        } catch (e: InstagramRateLimitException) {
            throw e
        } catch (e: HTTPException) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                JSONObject().apply {
                    put("status", "login_required")
                    put("message", "Authentication required by Instagram API (${e.statusCode}).")
                }.toString()
            } else {
                JSONObject().apply {
                    put("status", "error")
                    put("message", "Instagram Story API returned HTTP ${e.statusCode}")
                }.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching story: ${e.message}", e)
            JSONObject().apply {
                put("status", "error")
                put("message", "Story extraction failed: ${e.message}")
            }.toString()
        }
    }

    private fun isHtmlResponse(body: String): Boolean {
        val trimmed = body.trimStart()
        return trimmed.startsWith("<") || trimmed.startsWith("<!DOCTYPE", ignoreCase = true)
    }

    private fun resolveUserIdFromPublicWebpage(username: String): String? {
        try {
            val request = Request.Builder()
                .url("https://www.instagram.com/$username/")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .get()
                .build()

            UnauthenticatedNetworkModule.okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Public profile HTML returned HTTP ${response.code} for @$username")
                    return null
                }
                val html = response.body?.string() ?: return null
                val escapedUsername = Regex.escape(username)
                val patterns = listOf(
                    Regex(""""profilePage_(\d+)""""),
                    Regex(""""user_id"\s*:\s*"(\d+)""""),
                    Regex(""""props"\s*:\s*\{\s*"id"\s*:\s*"(\d+)""""),
                    Regex(""""id"\s*:\s*"(\d+)"\s*,\s*"username"\s*:\s*"$escapedUsername"""", RegexOption.IGNORE_CASE),
                    Regex(""""username"\s*:\s*"$escapedUsername"[^}]{0,200}"id"\s*:\s*"(\d+)"""", RegexOption.IGNORE_CASE)
                )
                for (pattern in patterns) {
                    val match = pattern.find(html)
                    val id = match?.groupValues?.getOrNull(1)
                    if (!id.isNullOrEmpty() && id.all { it.isDigit() }) {
                        return id
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Public profile HTML lookup failed for @$username: ${e.message}")
        }
        return null
    }

    private fun resolveUserIdFromUsername(
        username: String,
        cookies: Map<String, String>,
        userAgent: String?,
        appId: String?,
        timeoutSeconds: Int
    ): String? {
        if (username.all { it.isDigit() }) {
            return username
        }

        // 1. Unauthenticated webpage HTML lookup (avoids account rate limits and 429 on web_profile_info)
        resolveUserIdFromPublicWebpage(username)?.let { return it }

        var lastRateLimit: InstagramRateLimitException? = null

        // 2. Web AJAX web_profile_info on www.instagram.com
        try {
            val apiUrl = "https://www.instagram.com/api/v1/users/web_profile_info/?username=$username"
            val responseStr = InstagramNativeExtractor.performGetRequest(
                urlStr = apiUrl,
                cookies = cookies,
                userAgent = userAgent,
                appId = appId,
                timeoutSeconds = timeoutSeconds,
                isAjax = true,
                recordSuspensionOn429 = false
            )
            if (!isHtmlResponse(responseStr)) {
                val json = JSONObject(responseStr)
                val userId = json.optJSONObject("data")?.optJSONObject("user")?.optString("id")
                if (!userId.isNullOrEmpty()) {
                    return userId
                }
            }
        } catch (e: InstagramRateLimitException) {
            lastRateLimit = e
            Log.w(TAG, "web_profile_info hit 429 for @$username, trying search fallbacks")
        } catch (e: Exception) {
            Log.w(TAG, "web_profile_info failed for @$username: ${e.message}")
        }

        // 3. Web topsearch on www.instagram.com
        try {
            val topSearchUrl = "https://www.instagram.com/web/search/topsearch/?query=$username"
            val responseStr = InstagramNativeExtractor.performGetRequest(
                urlStr = topSearchUrl,
                cookies = cookies,
                userAgent = userAgent,
                appId = appId,
                timeoutSeconds = timeoutSeconds,
                isAjax = true,
                recordSuspensionOn429 = false
            )
            if (!isHtmlResponse(responseStr)) {
                val json = JSONObject(responseStr)
                val users = json.optJSONArray("users")
                if (users != null) {
                    for (i in 0 until users.length()) {
                        val userObj = users.optJSONObject(i)?.optJSONObject("user")
                        if (userObj?.optString("username")?.equals(username, ignoreCase = true) == true) {
                            val pk = userObj.optString("pk")
                            if (pk.isNotEmpty()) return pk
                        }
                    }
                }
            }
        } catch (e: InstagramRateLimitException) {
            lastRateLimit = e
            Log.w(TAG, "topsearch hit 429 for @$username")
        } catch (e: Exception) {
            Log.w(TAG, "topsearch failed for @$username: ${e.message}")
        }

        // 4. Mobile users/search on i.instagram.com
        try {
            val searchUrl = "https://i.instagram.com/api/v1/users/search/?q=$username"
            val responseStr = InstagramNativeExtractor.performGetRequest(
                urlStr = searchUrl,
                cookies = cookies,
                userAgent = MOBILE_USER_AGENT,
                appId = appId,
                timeoutSeconds = timeoutSeconds,
                forceUserAgent = true,
                recordSuspensionOn429 = false
            )
            if (!isHtmlResponse(responseStr)) {
                val json = JSONObject(responseStr)
                val users = json.optJSONArray("users")
                if (users != null) {
                    for (i in 0 until users.length()) {
                        val userObj = users.optJSONObject(i)?.optJSONObject("user")
                            ?: users.optJSONObject(i)
                        if (userObj?.optString("username")?.equals(username, ignoreCase = true) == true) {
                            val pk = userObj.optString("pk")
                            if (pk.isNotEmpty()) return pk
                        }
                    }
                }
            }
        } catch (e: InstagramRateLimitException) {
            lastRateLimit = e
        } catch (e: Exception) {
            Log.w(TAG, "users/search failed for @$username: ${e.message}")
        }

        if (lastRateLimit != null) {
            throw lastRateLimit
        }

        return null
    }
}
