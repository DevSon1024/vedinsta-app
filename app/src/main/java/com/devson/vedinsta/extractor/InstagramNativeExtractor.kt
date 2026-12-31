package com.devson.vedinsta.extractor

import android.content.Context
import android.util.Log
import com.devson.vedinsta.model.MediaQuality
import com.devson.vedinsta.model.ThumbnailQuality
import com.devson.vedinsta.model.MediaVariant
import com.devson.vedinsta.model.ExtractedMediaNode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import kotlin.text.iterator
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

class InstagramRateLimitException(message: String) : Exception(message)
class HTTPException(val statusCode: Int, message: String) : Exception(message)

object InstagramNativeExtractor {

    private const val TAG = "InstagramNativeExtr"
    private val extractionMutex = Mutex()

    private val requestTimestamps = mutableListOf<Long>()
    private const val ROLLING_WINDOW_MS = 10 * 60 * 1000L // 10 minutes
    private const val MAX_REQUESTS_IN_WINDOW = 15 // safe limit

    private fun checkRollingLimit(): Boolean {
        val now = System.currentTimeMillis()
        requestTimestamps.removeAll { now - it > ROLLING_WINDOW_MS }
        if (requestTimestamps.size >= MAX_REQUESTS_IN_WINDOW) {
            return false
        }
        requestTimestamps.add(now)
        return true
    }

    private suspend fun applyAntiBanJitter() {
        val delayTime = Random.nextLong(1500L, 4500L)
        delay(delayTime)
    }

    suspend fun getMediaUrls(
        url: String, 
        cookieFilePath: String,
        userAgent: String? = null,
        appId: String? = null,
        timeoutSeconds: Int = 15,
        userQualityPreference: MediaQuality = MediaQuality.HIGH,
        thumbnailQualityPreference: ThumbnailQuality = ThumbnailQuality.LOWEST
    ): String = withContext(Dispatchers.IO) {
        extractionMutex.withLock {
            val context = try { com.devson.vedinsta.VedInstaApplication.instance } catch (e: Exception) { null }
            val securePrefs = context?.let { com.devson.vedinsta.repository.SecurePreferences(it) }
            val prefs = context?.getSharedPreferences("VedInstaPrefs", Context.MODE_PRIVATE)
            val overshadowRateLimit = prefs?.getBoolean("overshadow_rate_limit", false) ?: false

            val isSessionActive = securePrefs?.isSessionActive() ?: true

            // 1. Check Suspension Expiry (only if session is active)
            if (isSessionActive && securePrefs?.isSuspended() == true && !overshadowRateLimit) {
                val expiry = securePrefs.getSuspensionExpiry()
                val remainingMin = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(expiry - System.currentTimeMillis()) + 1
                return@withLock JSONObject().apply {
                    put("status", "rate_limit_429")
                    put("message", "Instagram has asked us to slow down. To keep your account completely safe, Vedinsta will pause downloads for $remainingMin minutes. Please take a short break!")
                }.toString()
            }

            // 2. Check Rolling Window Limit (only if session is active)
            if (isSessionActive && !checkRollingLimit() && !overshadowRateLimit) {
                return@withLock JSONObject().apply {
                    put("status", "rate_limit")
                    put("message", "Too many downloads at once! Please slow down the pace and wait a few minutes before trying again to keep your account safe.")
                }.toString()
            }

            // 3. Enforce Jitter (only if session is active)
            if (isSessionActive) {
                applyAntiBanJitter()
            }

            val result = withTimeoutOrNull(30000L) {
                val targetUrl = if (com.devson.vedinsta.util.UrlSanitizer.isInstagramShareRedirect(url)) {
                    UnauthenticatedNetworkModule.resolveShareRedirectUrl(url)
                } else {
                    url
                }
                if (targetUrl.contains("/stories/", ignoreCase = true)) {
                    InstagramStoryExtractor.extractStory(
                        url = targetUrl,
                        cookieFilePath = cookieFilePath,
                        userAgent = userAgent,
                        appId = appId,
                        timeoutSeconds = timeoutSeconds,
                        userQualityPreference = userQualityPreference,
                        thumbnailQualityPreference = thumbnailQualityPreference
                    )
                } else {
                    val sc = extractShortcode(targetUrl)
                    val cookieFile = File(cookieFilePath)
                    val cookies = if (cookieFile.exists()) parseCookies(cookieFile).toMutableMap() else mutableMapOf()
                    if (!cookies.containsKey("sessionid") && securePrefs?.hasValidSession() == true) {
                        securePrefs.getSessionId()?.takeIf { it.isNotBlank() }?.let { cookies["sessionid"] = it }
                        securePrefs.getCsrfToken()?.takeIf { it.isNotBlank() }?.let { cookies["csrftoken"] = it }
                        securePrefs.getDsUserId()?.takeIf { it.isNotBlank() }?.let { cookies["ds_user_id"] = it }
                    }
                    if (!cookies.containsKey("sessionid") || !isSessionActive) {
                        extractPublicWithGatingCheck(url, sc, userQualityPreference, thumbnailQualityPreference)
                    } else {
                        var apiNotFound = false
                        var apiAuthError = false
                        var apiFailureMessage: String? = null
                        val authResult: String? = try {
                            val mediaId = shortcodeToId(sc)
                            val endpoints = listOf(
                                "https://www.instagram.com/api/v1/media/$mediaId/info/" to true,
                                "https://i.instagram.com/api/v1/media/$mediaId/info/" to false
                            )
                            var parsedResult: String? = null
                            for ((apiUrl, isAjax) in endpoints) {
                                try {
                                    val jsonResponseStr = performGetRequest(
                                        urlStr = apiUrl,
                                        cookies = cookies,
                                        userAgent = userAgent,
                                        appId = appId,
                                        timeoutSeconds = timeoutSeconds,
                                        isAjax = isAjax
                                    )
                                    val data = JSONObject(jsonResponseStr)
                                    val items = data.optJSONArray("items")
                                    if (items != null && items.length() > 0) {
                                        val item = items.getJSONObject(0)
                                        val username = item.optJSONObject("user")?.optString("username", "unknown") ?: "unknown"
                                        val caption = item.optJSONObject("caption")?.optString("text", "") ?: ""
                                        val mediaList = parseItems(data, userQualityPreference, thumbnailQualityPreference)
                                        if (mediaList.length() > 0) {
                                            parsedResult = JSONObject().apply {
                                                put("status", "success")
                                                put("username", username)
                                                put("caption", caption)
                                                put("media", mediaList)
                                                put("media_count", mediaList.length())
                                                put("shortcode", sc)
                                            }.toString()
                                            break
                                        }
                                    } else {
                                        apiNotFound = true
                                    }
                                } catch (e: HTTPException) {
                                    if (e.statusCode == 401 || e.statusCode == 403) {
                                        apiAuthError = true
                                        apiFailureMessage = "API returned ${e.statusCode}. Login required."
                                    } else if (e.statusCode == 404) {
                                        apiNotFound = true
                                        apiFailureMessage = "API returned 404"
                                    } else {
                                        apiFailureMessage = "API returned ${e.statusCode}"
                                    }
                                    Log.w(TAG, "Authenticated API ($apiUrl) failed with ${e.statusCode} for $sc")
                                }
                            }

                            // If media/info endpoints did not return items, try authenticated webpage HTML
                            if (parsedResult == null && sc.isNotEmpty()) {
                                parsedResult = tryAuthenticatedWebpage(
                                    url = url,
                                    shortcode = sc,
                                    cookies = cookies,
                                    userAgent = userAgent,
                                    appId = appId,
                                    timeoutSeconds = timeoutSeconds,
                                    userQualityPreference = userQualityPreference,
                                    thumbnailQualityPreference = thumbnailQualityPreference
                                )
                            }
                            parsedResult
                        } catch (e: InstagramRateLimitException) {
                            throw e
                        } catch (e: Exception) {
                            apiFailureMessage = "Extraction failed: ${e.message}"
                            Log.w(TAG, "Authenticated extraction failed for $sc (${e.message}), falling back to public extractor")
                            null
                        }

                        if (authResult != null) {
                            authResult
                        } else {
                            // Fall back to public extraction (webpage embedded JSON / GraphQL / HTML)
                            val fallbackJson = extractPublicWithGatingCheck(
                                url = url,
                                shortcode = sc,
                                userQualityPreference = userQualityPreference,
                                thumbnailQualityPreference = thumbnailQualityPreference
                            )
                            val fallbackStatus = try {
                                JSONObject(fallbackJson).optString("status", "error")
                            } catch (_: Exception) {
                                "error"
                            }

                            if (fallbackStatus == "success" || fallbackStatus == "login_required") {
                                fallbackJson
                            } else if (apiAuthError) {
                                JSONObject().apply {
                                    put("status", "login_required")
                                    put("message", apiFailureMessage ?: "Session expired or login required.")
                                }.toString()
                            } else if (apiNotFound) {
                                JSONObject().apply {
                                    put("status", "not_found")
                                    put("message", "Post not found, deleted, or restricted.")
                                }.toString()
                            } else if (apiFailureMessage != null) {
                                JSONObject().apply {
                                    put("status", "error")
                                    put("message", apiFailureMessage)
                                }.toString()
                            } else {
                                fallbackJson
                            }
                        }
                    }
                }
            }

            result ?: JSONObject().apply {
                put("status", "error")
                put("message", "Request timed out after 30 seconds")
            }.toString()
        }
    }

    private suspend fun extractPublicAsJson(
        url: String,
        userQualityPreference: MediaQuality,
        thumbnailQualityPreference: ThumbnailQuality
    ): String {
        return try {
            val extracted = PublicExtractionOrchestrator.extract(
                url,
                userQualityPreference,
                thumbnailQualityPreference
            )
            JSONObject().apply {
                put("status", "success")
                put("username", extracted.username)
                put("caption", extracted.caption)
                put("shortcode", extracted.postId)

                val mediaArray = JSONArray()
                extracted.mediaList.forEach { node ->
                    val nodeJson = JSONObject().apply {
                        put("thumbnail_url", node.thumbnailUrl)
                        put("url", node.url)
                        put("type", node.type)
                        put("width", node.width ?: 1080)
                        put("height", node.height ?: 1080)
                        put("index", node.index ?: 1)

                        val downloadUrlsArray = JSONArray()
                        node.downloadUrls.forEach { downloadUrlsArray.put(it) }
                        put("download_urls", downloadUrlsArray)

                        val downloadVariantsArray = JSONArray()
                        node.downloadVariants.forEach { variant ->
                            downloadVariantsArray.put(JSONObject().apply {
                                put("url", variant.url)
                                put("resolution_label", variant.resolutionLabel)
                            })
                        }
                        put("download_variants", downloadVariantsArray)

                        node.qualities?.let { qualitiesList ->
                            val qualitiesArray = JSONArray()
                            qualitiesList.forEach { q ->
                                qualitiesArray.put(JSONObject().apply {
                                    put("url", q.url)
                                    put("width", q.width ?: 1080)
                                    put("height", q.height ?: 1080)
                                })
                            }
                            put("qualities", qualitiesArray)
                        }

                        node.thumbnailQualities?.let { tQualitiesList ->
                            val tQualitiesArray = JSONArray()
                            tQualitiesList.forEach { q ->
                                tQualitiesArray.put(JSONObject().apply {
                                    put("url", q.url)
                                    put("width", q.width ?: 1080)
                                    put("height", q.height ?: 1080)
                                })
                            }
                            put("thumbnail_qualities", tQualitiesArray)
                        }
                    }
                    mediaArray.put(nodeJson)
                }
                put("media", mediaArray)
                put("media_count", mediaArray.length())
            }.toString()
        } catch (e: AuthRequiredException) {
            JSONObject().apply {
                put("status", "login_required")
                put("message", e.message ?: "Authentication required")
            }.toString()
        } catch (e: Exception) {
            JSONObject().apply {
                put("status", "error")
                put("message", "Unauthenticated extraction failed: ${e.message}")
            }.toString()
        }
    }

    private suspend fun extractPublicWithGatingCheck(
        url: String,
        shortcode: String,
        userQualityPreference: MediaQuality,
        thumbnailQualityPreference: ThumbnailQuality
    ): String {
        val publicJson = extractPublicAsJson(url, userQualityPreference, thumbnailQualityPreference)
        val status = try {
            JSONObject(publicJson).optString("status", "error")
        } catch (_: Exception) {
            "error"
        }
        if (status == "success" || status == "login_required") {
            return publicJson
        }
        if (shortcode.isNotEmpty()) {
            val gatingMsg = checkOembedGatingReason(shortcode)
            if (gatingMsg != null) {
                return JSONObject().apply {
                    put("status", "login_required")
                    put("message", gatingMsg)
                }.toString()
            }
        }
        return publicJson
    }

    private fun tryAuthenticatedWebpage(
        url: String,
        shortcode: String,
        cookies: Map<String, String>,
        userAgent: String?,
        appId: String?,
        timeoutSeconds: Int,
        userQualityPreference: MediaQuality,
        thumbnailQualityPreference: ThumbnailQuality
    ): String? {
        // 1. Try authenticated ?__a=1&__d=dis JSON endpoint first
        try {
            val a1Url = "https://www.instagram.com/p/$shortcode/?__a=1&__d=dis"
            val jsonStr = performGetRequest(
                urlStr = a1Url,
                cookies = cookies,
                userAgent = userAgent,
                appId = appId,
                timeoutSeconds = timeoutSeconds,
                isAjax = true
            )
            if (jsonStr.trimStart().startsWith("{")) {
                val data = JSONObject(jsonStr)
                val items = data.optJSONArray("items")
                if (items != null && items.length() > 0) {
                    val item = items.getJSONObject(0)
                    val username = item.optJSONObject("user")?.optString("username", "unknown") ?: "unknown"
                    val caption = item.optJSONObject("caption")?.optString("text", "") ?: ""
                    val mediaList = parseItems(data, userQualityPreference, thumbnailQualityPreference)
                    if (mediaList.length() > 0) {
                        return JSONObject().apply {
                            put("status", "success")
                            put("username", username)
                            put("caption", caption)
                            put("media", mediaList)
                            put("media_count", mediaList.length())
                            put("shortcode", shortcode)
                        }.toString()
                    }
                }
            }
        } catch (e: InstagramRateLimitException) {
            throw e
        } catch (_: Exception) {
            // Fall through to authenticated webpage HTML
        }

        val isReel = url.contains("/reel/", ignoreCase = true) || url.contains("/reels/", ignoreCase = true)
        val pageUrls = if (isReel) {
            listOf("https://www.instagram.com/reel/$shortcode/", "https://www.instagram.com/p/$shortcode/")
        } else {
            listOf("https://www.instagram.com/p/$shortcode/")
        }
        for (pageUrl in pageUrls) {
            try {
                val html = performGetRequest(
                    urlStr = pageUrl,
                    cookies = cookies,
                    userAgent = userAgent,
                    appId = appId,
                    timeoutSeconds = timeoutSeconds,
                    isDocument = true
                )
                if (html.isEmpty() || html.contains("\"login_required\":true")) continue
                val extracted = JsonApiStrategy.parseWebpageHtml(
                    htmlBody = html,
                    shortcode = shortcode,
                    qualityPref = userQualityPreference,
                    thumbPref = thumbnailQualityPreference
                )
                if (extracted != null && extracted.mediaList.isNotEmpty()) {
                    return JSONObject().apply {
                        put("status", "success")
                        put("username", extracted.username)
                        put("caption", extracted.caption)
                        put("shortcode", extracted.postId)
                        val mediaArray = JSONArray()
                        extracted.mediaList.forEach { node ->
                            mediaArray.put(JSONObject().apply {
                                put("thumbnail_url", node.thumbnailUrl)
                                put("url", node.url)
                                put("type", node.type)
                                put("width", node.width ?: 1080)
                                put("height", node.height ?: 1080)
                                put("index", node.index ?: 1)
                                put("download_urls", JSONArray(node.downloadUrls))
                                put("download_variants", JSONArray().apply {
                                    node.downloadVariants.forEach { v ->
                                        put(JSONObject().apply {
                                            put("url", v.url)
                                            put("resolution_label", v.resolutionLabel)
                                        })
                                    }
                                })
                                node.qualities?.let { qualitiesList ->
                                    put("qualities", JSONArray().apply {
                                        qualitiesList.forEach { q ->
                                            put(JSONObject().apply {
                                                put("url", q.url)
                                                put("width", q.width ?: 1080)
                                                put("height", q.height ?: 1080)
                                            })
                                        }
                                    })
                                }
                                node.thumbnailQualities?.let { tQualitiesList ->
                                    put("thumbnail_qualities", JSONArray().apply {
                                        tQualitiesList.forEach { q ->
                                            put(JSONObject().apply {
                                                put("url", q.url)
                                                put("width", q.width ?: 1080)
                                                put("height", q.height ?: 1080)
                                            })
                                        }
                                    })
                                }
                            })
                        }
                        put("media", mediaArray)
                        put("media_count", mediaArray.length())
                    }.toString()
                }
            } catch (e: InstagramRateLimitException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Authenticated webpage fallback failed for $pageUrl: ${e.message}")
            }
        }
        return null
    }

    private fun checkOembedGatingReason(shortcode: String): String? {
        return try {
            val oembedUrl = "https://www.instagram.com/api/v1/oembed/?url=https://www.instagram.com/p/$shortcode/"
            val conn = (URL(oembedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                setRequestProperty("X-IG-App-ID", "936619743392459")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (body.contains("geoblock_required") || body.contains("gating_type")) {
                "This post is age- or audience-restricted and requires an eligible logged-in Instagram account."
            } else if (body.contains("\"require_login\":true") || code == 401 || code == 403) {
                "Instagram requires login to view this post."
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getLoggedInUsername(cookieFilePath: String): String = withContext(Dispatchers.IO) {
        val cookieFile = File(cookieFilePath)
        if (!cookieFile.exists()) return@withContext ""
        try {
            val cookies = parseCookies(cookieFile)
            if (!cookies.containsKey("sessionid")) return@withContext ""

            val dsUserId = cookies["ds_user_id"] ?: return@withContext ""
            val apiUrl = "https://i.instagram.com/api/v1/users/$dsUserId/info/"
            val jsonResponseStr = performGetRequest(apiUrl, cookies)
            val data = JSONObject(jsonResponseStr)
            data.optJSONObject("user")?.optString("username", "") ?: ""
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching username: ${e.message}")
            ""
        }
    }

    private fun extractShortcode(input: String): String {
        var sc = input.trim()
        if (sc.contains("instagram.com/")) {
            for (segment in listOf("/p/", "/reel/", "/reels/", "/tv/")) {
                if (sc.contains(segment)) {
                    sc = sc.substringAfter(segment).trimStart('/')
                    sc = sc.substringBefore('/')
                    sc = sc.substringBefore('?')
                    break
                }
            }
        }
        return sc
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

    internal fun parseCookies(cookieFile: File): Map<String, String> {
        val cookies = mutableMapOf<String, String>()
        try {
            cookieFile.forEachLine { line ->
                val trimmed = line.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                    val parts = trimmed.split("\t")
                    if (parts.size >= 7) {
                        val domain = parts[0].trimStart('.')
                        if (domain.contains("instagram.com")) {
                            val name = parts[5]
                            val value = parts[6]
                            cookies[name] = value
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing cookies: ${e.message}")
        }
        return cookies
    }

    internal fun performGetRequest(
        urlStr: String, 
        cookies: Map<String, String>,
        userAgent: String? = null,
        appId: String? = null,
        timeoutSeconds: Int = 15,
        forceUserAgent: Boolean = false,
        isAjax: Boolean = false,
        recordSuspensionOn429: Boolean = true,
        isDocument: Boolean = false
    ): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = timeoutSeconds * 1000
        conn.readTimeout = timeoutSeconds * 1000
        conn.instanceFollowRedirects = true

        val context = try { com.devson.vedinsta.VedInstaApplication.instance } catch (e: Exception) { null }
        val securePrefs = context?.let { com.devson.vedinsta.repository.SecurePreferences(it) }
        val savedUA = securePrefs?.getUserAgent()

        val prefs = context?.getSharedPreferences("VedInstaPrefs", Context.MODE_PRIVATE)
        val customAcceptLanguage = prefs?.getString("accept_language", "") ?: ""
        val customXAsbdId = prefs?.getString("x_asbd_id", "") ?: ""
        val customViewportWidth = prefs?.getString("viewport_width", "") ?: ""
        val customAppId = prefs?.getString("custom_ig_app_id", "") ?: ""

        val finalUserAgent = if (forceUserAgent && !userAgent.isNullOrBlank()) {
            userAgent
        } else if (!savedUA.isNullOrBlank()) {
            savedUA
        } else if (!userAgent.isNullOrBlank()) {
            userAgent
        } else {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        }
        
        val finalAppId = if (!appId.isNullOrBlank()) {
            appId
        } else if (customAppId.isNotEmpty()) {
            customAppId
        } else {
            "936619743392459"
        }

        conn.setRequestProperty("User-Agent", finalUserAgent)
        if (!isDocument) {
            conn.setRequestProperty("X-IG-App-ID", finalAppId)
            conn.setRequestProperty("X-CSRFToken", cookies["csrftoken"] ?: "")
            conn.setRequestProperty("Referer", "https://www.instagram.com/")
        }

        val finalAcceptLanguage = if (customAcceptLanguage.isNotEmpty()) customAcceptLanguage else "en-US,en;q=0.9"
        conn.setRequestProperty("Accept-Language", finalAcceptLanguage)

        if (!isDocument) {
            val finalAsbdId = if (customXAsbdId.isNotEmpty()) customXAsbdId else "198387"
            conn.setRequestProperty("X-ASBD-ID", finalAsbdId)
        }

        val isNativeMobileAppUa = finalUserAgent.startsWith("Instagram ", ignoreCase = true)
        if (!isNativeMobileAppUa) {
            val finalViewportWidth = if (customViewportWidth.isNotEmpty()) customViewportWidth else "1080"
            conn.setRequestProperty("Viewport-Width", finalViewportWidth)

            // Meta-Headers (Sec-Ch-Ua, Sec-Ch-Ua-Mobile, Sec-Ch-Ua-Platform)
            val isMobile = finalUserAgent.contains("Mobile", ignoreCase = true) || finalUserAgent.contains("Android", ignoreCase = true)
            val platform = when {
                finalUserAgent.contains("Windows", ignoreCase = true) -> "\"Windows\""
                finalUserAgent.contains("Macintosh", ignoreCase = true) || finalUserAgent.contains("OS X", ignoreCase = true) -> "\"macOS\""
                finalUserAgent.contains("Android", ignoreCase = true) -> "\"Android\""
                finalUserAgent.contains("iPhone", ignoreCase = true) || finalUserAgent.contains("iPad", ignoreCase = true) -> "\"iOS\""
                else -> "\"Android\""
            }
            conn.setRequestProperty("Sec-Ch-Ua-Mobile", if (isMobile) "?1" else "?0")
            conn.setRequestProperty("Sec-Ch-Ua-Platform", platform)

            var chromeVersion = "120"
            val chromeRegex = Regex("Chrome/(\\d+)")
            chromeRegex.find(finalUserAgent)?.let {
                chromeVersion = it.groupValues[1]
            }
            conn.setRequestProperty("Sec-Ch-Ua", "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"$chromeVersion\", \"Google Chrome\";v=\"$chromeVersion\"")
        }

        if (isDocument) {
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            conn.setRequestProperty("Sec-Fetch-Dest", "document")
            conn.setRequestProperty("Sec-Fetch-Mode", "navigate")
            conn.setRequestProperty("Sec-Fetch-Site", "none")
        } else {
            if (isAjax) {
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                conn.setRequestProperty("Sec-Fetch-Dest", "empty")
                conn.setRequestProperty("Sec-Fetch-Mode", "cors")
                conn.setRequestProperty("Sec-Fetch-Site", "same-origin")
                conn.setRequestProperty("Origin", "https://www.instagram.com")
            }

            // App Fingerprinting claim header
            val savedClaim = securePrefs?.getXIgWwwClaim() ?: "0"
            conn.setRequestProperty("X-IG-WWW-Claim", savedClaim)

            conn.setRequestProperty("Accept", "*/*")
        }

        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (cookieString.isNotEmpty()) {
            conn.setRequestProperty("Cookie", cookieString)
        }

        val responseCode = conn.responseCode
        
        // 429 Too Many Requests Backoff
        if (responseCode == 429) {
            val overshadowRateLimit = prefs?.getBoolean("overshadow_rate_limit", false) ?: false
            if (recordSuspensionOn429 && !overshadowRateLimit) {
                securePrefs?.saveSuspensionExpiry(System.currentTimeMillis() + 15 * 60 * 1000L)
            }
            throw InstagramRateLimitException("Too many downloads at once! Instagram has asked us to slow down. Vedinsta will pause downloads for 15 minutes to keep your account safe.")
        }

        // Cache incoming claim header
        val responseClaim = conn.getHeaderField("x-ig-www-claim") ?: conn.getHeaderField("X-IG-WWW-Claim")
        if (!responseClaim.isNullOrEmpty()) {
            securePrefs?.saveXIgWwwClaim(responseClaim)
        }

        if (responseCode >= 400) {
            val errorResponse = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            throw HTTPException(responseCode, errorResponse)
        }

        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    internal fun selectDownloadUrls(versionsArray: JSONArray?, preference: MediaQuality): List<String> {
        val urls = mutableListOf<String>()
        if (versionsArray == null) return urls
        val size = versionsArray.length()
        if (size == 0) return urls

        when (preference) {
            MediaQuality.LOW -> {
                versionsArray.optJSONObject(size - 1)?.optString("url", "")?.let {
                    if (it.isNotEmpty()) urls.add(it)
                }
            }
            MediaQuality.MEDIUM -> {
                val medianIndex = size / 2
                versionsArray.optJSONObject(medianIndex)?.optString("url", "")?.let {
                    if (it.isNotEmpty()) urls.add(it)
                }
            }
            MediaQuality.HIGH -> {
                versionsArray.optJSONObject(0)?.optString("url", "")?.let {
                    if (it.isNotEmpty()) urls.add(it)
                }
            }
            MediaQuality.CUSTOM -> {
                for (i in 0 until size) {
                    versionsArray.optJSONObject(i)?.optString("url", "")?.let {
                        if (it.isNotEmpty()) urls.add(it)
                    }
                }
            }
        }
        return urls
    }

    internal fun parseItems(data: JSONObject, userQualityPreference: MediaQuality, thumbnailQualityPreference: ThumbnailQuality): JSONArray {
        val results = JSONArray()
        val items = data.optJSONArray("items") ?: return results
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val mediaType = item.optInt("media_type")
            if (mediaType == 8) {
                val carouselMedia = item.optJSONArray("carousel_media") ?: continue
                for (j in 0 until carouselMedia.length()) {
                    val node = carouselMedia.getJSONObject(j)
                    val entry = parseBest(node, j + 1, userQualityPreference, thumbnailQualityPreference)
                    if (entry != null) {
                        results.put(entry)
                    }
                }
            } else {
                val entry = parseBest(item, i + 1, userQualityPreference, thumbnailQualityPreference)
                if (entry != null) {
                    results.put(entry)
                }
            }
        }
        return results
    }

    internal fun parseBest(
        item: JSONObject,
        index: Int,
        userQualityPreference: MediaQuality,
        thumbnailQualityPreference: ThumbnailQuality
    ): JSONObject? {
        val mediaType = item.optInt("media_type")
        val candidates = item.optJSONObject("image_versions2")?.optJSONArray("candidates")
        val thumbnailSize = candidates?.length() ?: 0

        val targetThumbnailIndex = when (thumbnailQualityPreference) {
            ThumbnailQuality.LOWEST -> thumbnailSize - 1
            ThumbnailQuality.MEDIUM -> thumbnailSize / 2
            ThumbnailQuality.HIGHEST -> 0
            ThumbnailQuality.SAME_AS_DOWNLOAD -> when (userQualityPreference) {
                MediaQuality.LOW -> thumbnailSize - 1
                MediaQuality.MEDIUM -> thumbnailSize / 2
                MediaQuality.HIGH, MediaQuality.CUSTOM -> 0
            }
        }.coerceIn(0, thumbnailSize - 1)

        val thumbnailUrl = if (candidates != null && thumbnailSize > 0) {
            candidates.optJSONObject(targetThumbnailIndex)?.optString("url", "") ?: ""
        } else {
            ""
        }

        if (mediaType == 2) {
            val versions = item.optJSONArray("video_versions") ?: return null
            val size = versions.length()
            if (size == 0) return null

            val downloadUrls = selectDownloadUrls(versions, userQualityPreference)

            // Construct downloadVariants
            val downloadVariantsArray = JSONArray()
            if (userQualityPreference == MediaQuality.CUSTOM) {
                for (i in 0 until size) {
                    val ver = versions.optJSONObject(i) ?: continue
                    val verUrl = ver.optString("url", "")
                    if (verUrl.isNotEmpty()) {
                        val h = ver.optInt("height")
                        val label = if (h > 0) "${h}px" else "1080px"
                        downloadVariantsArray.put(JSONObject().apply {
                            put("url", verUrl)
                            put("resolution_label", label)
                        })
                    }
                }
            } else {
                val targetIndex = when (userQualityPreference) {
                    MediaQuality.LOW -> size - 1
                    MediaQuality.MEDIUM -> size / 2
                    MediaQuality.HIGH -> 0
                    else -> 0
                }.coerceIn(0, size - 1)
                val targetVer = versions.optJSONObject(targetIndex) ?: versions.getJSONObject(0)
                val primaryUrl = targetVer.optString("url", "")
                val h = targetVer.optInt("height")
                val label = if (h > 0) "${h}px" else "1080px"
                downloadVariantsArray.put(JSONObject().apply {
                    put("url", primaryUrl)
                    put("resolution_label", label)
                })
            }

            val targetIndex = when (userQualityPreference) {
                MediaQuality.LOW -> size - 1
                MediaQuality.MEDIUM -> size / 2
                MediaQuality.HIGH, MediaQuality.CUSTOM -> 0
            }.coerceIn(0, size - 1)

            val targetVer = versions.optJSONObject(targetIndex) ?: versions.getJSONObject(0)
            val primaryUrl = targetVer.optString("url", "")
            val width = targetVer.optInt("width")
            val height = targetVer.optInt("height")

            val qualities = JSONArray()
            if (userQualityPreference == MediaQuality.CUSTOM) {
                for (i in 0 until size) {
                    val ver = versions.optJSONObject(i) ?: continue
                    val verUrl = ver.optString("url", "")
                    if (verUrl.isNotEmpty()) {
                        qualities.put(JSONObject().apply {
                            put("url", verUrl)
                            put("width", ver.optInt("width"))
                            put("height", ver.optInt("height"))
                        })
                    }
                }
            } else {
                qualities.put(JSONObject().apply {
                    put("url", primaryUrl)
                    put("width", width)
                    put("height", height)
                })
            }

            val thumbnailQualities = JSONArray()
            if (candidates != null && thumbnailSize > 0) {
                val lastCand = candidates.optJSONObject(targetThumbnailIndex) ?: candidates.optJSONObject(thumbnailSize - 1)
                thumbnailQualities.put(JSONObject().apply {
                    put("url", thumbnailUrl)
                    put("width", lastCand?.optInt("width") ?: 0)
                    put("height", lastCand?.optInt("height") ?: 0)
                })
            }

            val downloadUrlsArray = JSONArray()
            for (url in downloadUrls) {
                downloadUrlsArray.put(url)
            }

            return JSONObject().apply {
                put("url", primaryUrl)
                put("download_urls", downloadUrlsArray)
                put("download_variants", downloadVariantsArray)
                put("type", "video")
                put("width", width)
                put("height", height)
                put("index", index)
                put("thumbnail_url", thumbnailUrl)
                put("thumbnail_qualities", thumbnailQualities)
                put("qualities", qualities)
            }
        } else {
            if (candidates == null || thumbnailSize == 0) return null

            val downloadUrls = selectDownloadUrls(candidates, userQualityPreference)

            // Construct downloadVariants
            val downloadVariantsArray = JSONArray()
            if (userQualityPreference == MediaQuality.CUSTOM) {
                for (i in 0 until thumbnailSize) {
                    val cand = candidates.optJSONObject(i) ?: continue
                    val candUrl = cand.optString("url", "")
                    if (candUrl.isNotEmpty()) {
                        val h = cand.optInt("height")
                        val label = if (h > 0) "${h}px" else "1080px"
                        downloadVariantsArray.put(JSONObject().apply {
                            put("url", candUrl)
                            put("resolution_label", label)
                        })
                    }
                }
            } else {
                val targetIndex = when (userQualityPreference) {
                    MediaQuality.LOW -> thumbnailSize - 1
                    MediaQuality.MEDIUM -> thumbnailSize / 2
                    MediaQuality.HIGH -> 0
                    else -> 0
                }.coerceIn(0, thumbnailSize - 1)
                val targetCand = candidates.optJSONObject(targetIndex) ?: candidates.getJSONObject(0)
                val primaryUrl = targetCand.optString("url", "")
                val h = targetCand.optInt("height")
                val label = if (h > 0) "${h}px" else "1080px"
                downloadVariantsArray.put(JSONObject().apply {
                    put("url", primaryUrl)
                    put("resolution_label", label)
                })
            }

            val targetIndex = when (userQualityPreference) {
                MediaQuality.LOW -> thumbnailSize - 1
                MediaQuality.MEDIUM -> thumbnailSize / 2
                MediaQuality.HIGH, MediaQuality.CUSTOM -> 0
            }.coerceIn(0, thumbnailSize - 1)

            val targetCand = candidates.optJSONObject(targetIndex) ?: candidates.getJSONObject(0)
            val primaryUrl = targetCand.optString("url", "")
            val width = targetCand.optInt("width")
            val height = targetCand.optInt("height")

            val qualities = JSONArray()
            if (userQualityPreference == MediaQuality.CUSTOM) {
                for (i in 0 until thumbnailSize) {
                    val cand = candidates.optJSONObject(i) ?: continue
                    val candUrl = cand.optString("url", "")
                    if (candUrl.isNotEmpty()) {
                        qualities.put(JSONObject().apply {
                            put("url", candUrl)
                            put("width", cand.optInt("width"))
                            put("height", cand.optInt("height"))
                        })
                    }
                }
            } else {
                qualities.put(JSONObject().apply {
                    put("url", primaryUrl)
                    put("width", width)
                    put("height", height)
                })
            }

            val downloadUrlsArray = JSONArray()
            for (url in downloadUrls) {
                downloadUrlsArray.put(url)
            }

            return JSONObject().apply {
                put("url", primaryUrl)
                put("download_urls", downloadUrlsArray)
                put("download_variants", downloadVariantsArray)
                put("type", "image")
                put("width", width)
                put("height", height)
                put("index", index)
                put("thumbnail_url", thumbnailUrl)
                put("qualities", qualities)
            }
        }
    }
}
