package com.devson.vedinsta.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.devson.vedinsta.core.contract.ExtractionException
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.core.contract.MediaType
import com.devson.vedinsta.model.ImageCard
import com.devson.vedinsta.model.MediaItem
import com.devson.vedinsta.viewmodel.SettingsViewModel
import com.devson.vedinsta.VedInstaApplication
import com.devson.vedinsta.extractor.InstagramNativeExtractor
import com.devson.vedinsta.notification.VedInstaNotificationManager
import kotlinx.coroutines.*
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import com.devson.vedinsta.repository.DownloadQuotaManager
import com.devson.vedinsta.repository.UnifiedMediaRouter

class SharedLinkProcessingService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var notificationManager: VedInstaNotificationManager
    private lateinit var settingsViewModel: SettingsViewModel
    private val mediaRouter by lazy { UnifiedMediaRouter.createDefault(applicationContext) }

    companion object {
        private const val TAG = "SharedLinkService"
        const val EXTRA_INSTAGRAM_URL = "instagram_url"
        const val EXTRA_NOTIFICATION_RECORD_ID = "notification_record_id"
        const val ACTION_DOWNLOAD_ALL = "com.devson.vedinsta.ACTION_DOWNLOAD_ALL"
        const val ACTION_ACTIVATE_SESSION_AND_RETRY = "com.devson.vedinsta.ACTION_ACTIVATE_SESSION_AND_RETRY"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = VedInstaNotificationManager.getInstance(this)
        settingsViewModel = SettingsViewModel(application)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.let {
            val recordId = it.getLongExtra(EXTRA_NOTIFICATION_RECORD_ID, -1L)
            when (it.action) {
                ACTION_DOWNLOAD_ALL -> {
                    val url = it.getStringExtra(EXTRA_INSTAGRAM_URL)
                    handleDownloadAll(url, startId, recordId)
                }
                ACTION_ACTIVATE_SESSION_AND_RETRY -> {
                    val url = it.getStringExtra(EXTRA_INSTAGRAM_URL)
                    val notificationId = it.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                    if (notificationId != -1) {
                        notificationManager.cancelDownloadNotification(notificationId)
                    }
                    if (!url.isNullOrEmpty()) {
                        val securePrefs = com.devson.vedinsta.repository.SecurePreferences(applicationContext)
                        securePrefs.setSessionActive(true)
                        processSharedLink(url, startId, recordId)
                    } else {
                        stopSelfResult(startId)
                    }
                }
                else -> {
                    val url = it.getStringExtra(EXTRA_INSTAGRAM_URL)
                    if (url != null) {
                        processSharedLink(url, startId, recordId)
                    } else {
                        stopSelfResult(startId)
                    }
                }
            }
        } ?: stopSelfResult(startId)

        return START_NOT_STICKY
    }

    private fun processSharedLink(url: String, startId: Int, existingRecordId: Long = -1L) {
        serviceScope.launch {
            var shouldStopSelf = true
            val db = com.devson.vedinsta.database.AppDatabase.getDatabase(applicationContext)
            val notificationDao = db.notificationDao()
            val detectedPlatform = mediaRouter.detectPlatform(url)
            val extractedFirst = mediaRouter.extractFirstUrl(url) ?: url.trim()
            val initialSanitizedUrl = if (detectedPlatform == MediaPlatform.FACEBOOK) {
                extractedFirst
            } else {
                com.devson.vedinsta.util.UrlSanitizer.sanitizeInstagramUrl(extractedFirst).ifBlank { extractedFirst }
            }
            val sanitizedUrl = if (detectedPlatform == MediaPlatform.INSTAGRAM &&
                com.devson.vedinsta.util.UrlSanitizer.isInstagramShareRedirect(initialSanitizedUrl)
            ) {
                com.devson.vedinsta.extractor.UnauthenticatedNetworkModule.resolveShareRedirectUrl(initialSanitizedUrl)
            } else {
                initialSanitizedUrl
            }

            // Persist link immediately before any duplicate/quota/network work
            val recordId: Long = try {
                if (existingRecordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = existingRecordId,
                        status = com.devson.vedinsta.database.NotificationStatus.EXTRACTING,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                        title = "Extracting media...",
                        message = sanitizedUrl,
                        errorDetail = null
                    )
                    existingRecordId
                } else {
                    notificationDao.insertAndReturnId(
                        com.devson.vedinsta.database.NotificationEntity(
                            title = "Extracting media...",
                            message = sanitizedUrl,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                            postUrl = sanitizedUrl,
                            sourceUrl = sanitizedUrl,
                            status = com.devson.vedinsta.database.NotificationStatus.EXTRACTING,
                            platform = detectedPlatform.name
                        )
                    )
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Error persisting initial shared link record", ex)
                -1L
            }

            try {
                notificationManager.showLinkProcessing()

                val processedUrl = sanitizedUrl

                // Check duplicate before starting extraction/download
                val duplicateShortcode = mediaRouter.getCanonicalId(processedUrl)
                if (!duplicateShortcode.isNullOrBlank()) {
                    val isDuplicate = db.downloadedPostDao().checkPostExists(duplicateShortcode)
                    if (isDuplicate) {
                        notificationManager.cancelLinkProcessingNotification()
                        notificationManager.showLinkError("Already downloaded! This post is saved in your history.")
                        if (recordId > 0L) {
                            notificationDao.updateLifecycleStatus(
                                id = recordId,
                                status = com.devson.vedinsta.database.NotificationStatus.COMPLETED,
                                type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_COMPLETED,
                                title = "Already Downloaded",
                                message = "This post/reel is already saved in your history.",
                                postId = duplicateShortcode
                            )
                        }
                        return@launch
                    }
                }

                if (detectedPlatform != MediaPlatform.FACEBOOK) {
                    val quotaManager = DownloadQuotaManager(applicationContext)
                    val quotaStatus = quotaManager.checkQuota()
                    if (quotaStatus is DownloadQuotaManager.QuotaStatus.Exceeded) {
                        val msg = "You have already used more than your set up downloading limit. Please wait for the limit to reset before downloading again."
                        notificationManager.showLinkError(msg)
                        if (recordId > 0L) {
                            notificationDao.updateLifecycleStatus(
                                id = recordId,
                                status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                                type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                                title = "Download Limit Reached",
                                message = msg,
                                errorDetail = msg
                            )
                        }
                        return@launch
                    }
                }

                val postDataJson = fetchPostData(processedUrl)

                val postData = JSONObject(postDataJson)
                val mediaArray = postData.optJSONArray("media")
                val mediaCount = mediaArray?.length() ?: 0
                val username = postData.optString("username", "unknown")
                val caption = postData.optString("caption", "")

                // Cache data so Activity/App can use it without re-fetching
                (application as VedInstaApplication).cachePostMetadata(processedUrl, username, caption)

                notificationManager.cancelLinkProcessingNotification()

                // Check media count and settings
                if (mediaCount == 1) {
                    val mediaObj = mediaArray!!.getJSONObject(0)
                    val downloadUrl = mediaObj.getString("url")
                    val mediaType = mediaObj.getString("type")
                    val itemId = mediaObj.optString("story_item_id", postData.optString("shortcode", processedUrl))

                    if (recordId > 0L) {
                        notificationDao.updateLifecycleStatus(
                            id = recordId,
                            status = com.devson.vedinsta.database.NotificationStatus.DOWNLOADING,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                            title = "Downloading media...",
                            message = "0%",
                            postId = itemId
                        )
                    }
                    (application as VedInstaApplication).downloadSelectedMedia(
                        mediaItems = listOf(MediaItem(url = downloadUrl, type = mediaType, index = 1, isSelected = true)),
                        postUrl = processedUrl,
                        username = username,
                        caption = caption,
                        postId = itemId,
                        notificationRecordId = recordId
                    )
                } else if (mediaCount > 1) {
                    when (settingsViewModel.defaultLinkAction) {
                        SettingsViewModel.ACTION_DOWNLOAD_ALL -> {
                            handleDownloadAll(processedUrl, startId, recordId)
                            shouldStopSelf = false
                        }
                        SettingsViewModel.ACTION_OPEN_SELECTION -> {
                            if (recordId > 0L) {
                                notificationDao.updateLifecycleStatus(
                                    id = recordId,
                                    status = com.devson.vedinsta.database.NotificationStatus.SAVED,
                                    type = com.devson.vedinsta.database.NotificationType.SYSTEM_INFO,
                                    title = "Link Saved",
                                    message = "Select from $mediaCount items from @$username",
                                    postId = postData.optString("shortcode", null)
                                )
                            }
                            notificationManager.showMultipleContentOptions(processedUrl, mediaCount, autoOpenSelection = true)
                        }
                        else -> {
                            if (recordId > 0L) {
                                notificationDao.updateLifecycleStatus(
                                    id = recordId,
                                    status = com.devson.vedinsta.database.NotificationStatus.SAVED,
                                    type = com.devson.vedinsta.database.NotificationType.SYSTEM_INFO,
                                    title = "Multiple Media Found",
                                    message = "Tap notification to choose from $mediaCount items",
                                    postId = postData.optString("shortcode", null)
                                )
                            }
                            notificationManager.showMultipleContentOptions(processedUrl, mediaCount)
                        }
                    }
                } else {
                    notificationManager.showLinkError("No media found in link.")
                    if (recordId > 0L) {
                        notificationDao.updateLifecycleStatus(
                            id = recordId,
                            status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                            title = "Shared Link Error",
                            message = "No downloadable media found in shared link.",
                            errorDetail = "mediaArray was empty"
                        )
                    }
                }

            } catch (e: com.devson.vedinsta.extractor.AuthRequiredException) {
                Log.e(TAG, "AuthRequiredException processing link", e)
                val securePrefs = com.devson.vedinsta.repository.SecurePreferences(applicationContext)
                notificationManager.showPrivatePostNotification(sanitizedUrl, securePrefs.hasValidSession())
                if (recordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                        title = "Private Post Detected",
                        message = "Private or age-restricted content. Authentication required.",
                        errorDetail = e.message ?: "Authentication required"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing link", e)
                notificationManager.showLinkError("Error: ${e.message}")
                if (recordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                        title = "Link Processing Failed",
                        message = e.message ?: "Failed to fetch content for shared link",
                        errorDetail = e.stackTraceToString().take(500)
                    )
                }
            } finally {
                if (shouldStopSelf) {
                    stopSelfResult(startId)
                }
            }
        }
    }

    private fun handleDownloadAll(url: String?, startId: Int, existingRecordId: Long = -1L) {
        if (url.isNullOrEmpty()) {
            if (startId != -1) stopSelfResult(startId)
            return
        }

        serviceScope.launch {
            val db = com.devson.vedinsta.database.AppDatabase.getDatabase(applicationContext)
            val notificationDao = db.notificationDao()
            val detectedPlatform = mediaRouter.detectPlatform(url)
            val resolvedUrl = if (detectedPlatform == MediaPlatform.INSTAGRAM &&
                com.devson.vedinsta.util.UrlSanitizer.isInstagramShareRedirect(url)
            ) {
                com.devson.vedinsta.extractor.UnauthenticatedNetworkModule.resolveShareRedirectUrl(url)
            } else {
                url
            }
            val recordId = if (existingRecordId > 0L) {
                existingRecordId
            } else {
                try {
                    notificationDao.insertAndReturnId(
                        com.devson.vedinsta.database.NotificationEntity(
                            title = "Extracting media...",
                            message = resolvedUrl,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                            postUrl = resolvedUrl,
                            sourceUrl = resolvedUrl,
                            status = com.devson.vedinsta.database.NotificationStatus.EXTRACTING,
                            platform = detectedPlatform.name
                        )
                    )
                } catch (_: Exception) {
                    -1L
                }
            }

            try {
                notificationManager.cancelMultipleContentNotification()

                val processedUrl = resolvedUrl

                // Check duplicate before batch processing
                val duplicateShortcode = mediaRouter.getCanonicalId(processedUrl)
                if (!duplicateShortcode.isNullOrBlank()) {
                    val isDuplicate = db.downloadedPostDao().checkPostExists(duplicateShortcode)
                    if (isDuplicate) {
                        notificationManager.showLinkError("Already downloaded! This post is saved in your history.")
                        if (recordId > 0L) {
                            notificationDao.updateLifecycleStatus(
                                id = recordId,
                                status = com.devson.vedinsta.database.NotificationStatus.COMPLETED,
                                type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_COMPLETED,
                                title = "Already Downloaded",
                                message = "This post/reel is already saved in your history.",
                                postId = duplicateShortcode
                            )
                        }
                        return@launch
                    }
                }

                if (detectedPlatform != MediaPlatform.FACEBOOK) {
                    val quotaManager = DownloadQuotaManager(applicationContext)
                    val quotaStatus = quotaManager.checkQuota()
                    if (quotaStatus is DownloadQuotaManager.QuotaStatus.Exceeded) {
                        val msg = "You have already used more than your set up downloading limit. Please wait for the limit to reset before downloading again."
                        notificationManager.showLinkError(msg)
                        if (recordId > 0L) {
                            notificationDao.updateLifecycleStatus(
                                id = recordId,
                                status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                                type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                                title = "Download Limit Reached",
                                message = msg,
                                errorDetail = msg
                            )
                        }
                        return@launch
                    }
                }

                val postDataJson = fetchPostData(processedUrl)

                val postData = JSONObject(postDataJson)
                val mediaArray = postData.optJSONArray("media")
                val username = postData.optString("username", "unknown")
                val caption = postData.optString("caption", "")
                val shortcode = postData.optString("shortcode", "batch_${System.currentTimeMillis()}")

                if (mediaArray == null || mediaArray.length() == 0) {
                    if (recordId > 0L) {
                        notificationDao.updateLifecycleStatus(
                            id = recordId,
                            status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                            type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                            title = "Download Failed",
                            message = "No media found in link.",
                            errorDetail = "mediaArray was empty"
                        )
                    }
                    return@launch
                }

                val itemsToDownload = mutableListOf<MediaItem>()
                for (i in 0 until mediaArray.length()) {
                    val obj = mediaArray.getJSONObject(i)
                    itemsToDownload.add(
                        MediaItem(
                            url = obj.getString("url"),
                            type = obj.getString("type"),
                            index = i + 1,
                            isSelected = true
                        )
                    )
                }

                if (recordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.DOWNLOADING,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_PROGRESS,
                        title = "Downloading media...",
                        message = "0/${itemsToDownload.size}",
                        postId = shortcode
                    )
                }

                (application as VedInstaApplication).downloadSelectedMedia(
                    mediaItems = itemsToDownload,
                    postUrl = url,
                    username = username,
                    caption = caption,
                    postId = shortcode,
                    notificationRecordId = recordId
                )

            } catch (e: com.devson.vedinsta.extractor.AuthRequiredException) {
                Log.e(TAG, "AuthRequiredException in download all", e)
                val securePrefs = com.devson.vedinsta.repository.SecurePreferences(applicationContext)
                notificationManager.showPrivatePostNotification(url, securePrefs.hasValidSession())
                if (recordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                        title = "Private Post Detected",
                        message = "Private or age-restricted content. Authentication required.",
                        errorDetail = e.message ?: "Authentication required"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in download all", e)
                notificationManager.showLinkError("Batch download failed")
                if (recordId > 0L) {
                    notificationDao.updateLifecycleStatus(
                        id = recordId,
                        status = com.devson.vedinsta.database.NotificationStatus.FAILED,
                        type = com.devson.vedinsta.database.NotificationType.DOWNLOAD_FAILED,
                        title = "Download Failed",
                        message = e.message ?: "Batch download of shared post failed",
                        errorDetail = e.stackTraceToString().take(500)
                    )
                }
            } finally {
                if (startId != -1) stopSelfResult(startId)
            }
        }
    }

    private suspend fun fetchPostData(url: String): String {
        return withContext(Dispatchers.IO) {
            if (mediaRouter.detectPlatform(url) == MediaPlatform.FACEBOOK) {
                val result = try {
                    mediaRouter.extractMedia(url)
                } catch (e: ExtractionException.AuthRequired) {
                    throw com.devson.vedinsta.extractor.AuthRequiredException(e.message ?: "Login required")
                } catch (e: ExtractionException) {
                    throw Exception(e.message ?: "Facebook extraction failed", e)
                }

                val mediaArray = JSONArray()
                result.media.forEach { item ->
                    mediaArray.put(
                        JSONObject().apply {
                            put("url", item.url)
                            put("type", if (item.mediaType == MediaType.VIDEO) "video" else "image")
                        }
                    )
                }

                return@withContext JSONObject().apply {
                    put("status", "success")
                    put("username", result.author)
                    put("caption", result.caption)
                    put("shortcode", result.postId)
                    put("media", mediaArray)
                }.toString()
            }

            val cookieFile = File(filesDir, "instagram_cookies.txt").absolutePath
            val resultString = InstagramNativeExtractor.getMediaUrls(
                url = url,
                cookieFilePath = cookieFile,
                userAgent = settingsViewModel.customUserAgent,
                appId = settingsViewModel.customIgAppId,
                timeoutSeconds = settingsViewModel.networkTimeoutSeconds
            )

            if (resultString.isNotEmpty()) {
                val jsonResult = JSONObject(resultString)
                val status = jsonResult.optString("status")
                if (status == "success") {
                    return@withContext resultString
                } else if (status == "login_required") {
                    throw com.devson.vedinsta.extractor.AuthRequiredException(jsonResult.optString("message", "Login required"))
                } else {
                    throw Exception(jsonResult.optString("message", "Unknown error"))
                }
            }
            throw Exception("Empty response from extractor")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}