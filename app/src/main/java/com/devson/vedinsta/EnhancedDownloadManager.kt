package com.devson.vedinsta

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.devson.vedinsta.notification.VedInstaNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay // Import delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import com.devson.vedinsta.extractor.facebook.FacebookPublicExtractor
import com.devson.vedinsta.repository.SecurePreferences

class EnhancedDownloadManager(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val notificationManagerCompat = NotificationManagerCompat.from(applicationContext)

    companion object {
        private const val TAG = "EnhancedDownloadManager"
        const val KEY_MEDIA_URL = "media_url"
        const val KEY_FILE_PATH = "file_path"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_POST_ID = "post_id"
        const val KEY_MEDIA_TYPE = "media_type"
        const val PROGRESS = "Progress"
        private const val NOTIFICATION_ID_OFFSET = 1000
        // PERF FIX: 500 ms cap matches DownloadService – ensures max 2 UI updates/sec
        // regardless of connection speed, protecting system_server from frame drops.
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L

        private val sharedHttpClient by lazy { createEnhancedOkHttpClient() }

        private fun createEnhancedOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .addInterceptor { chain ->
                    val originalRequest = chain.request()
                    val host = originalRequest.url.host.lowercase()
                    val isFacebookCdn = host.contains("fbcdn.net") || host.contains("facebook.com")

                    val newRequest = if (isFacebookCdn) {
                        originalRequest.newBuilder()
                            .header("User-Agent", FacebookPublicExtractor.USER_AGENT)
                            .header("Accept", "*/*")
                            .header("Accept-Language", "en-US,en;q=0.9")
                            .header("Referer", "https://www.facebook.com/")
                            .header("Origin", "https://www.facebook.com")
                            .removeHeader("DNT")
                            .build()
                    } else {
                        val context = VedInstaApplication.instance
                        val securePrefs = SecurePreferences(context)
                        val userAgent = securePrefs.getUserAgent()
                            ?: "Mozilla/5.0 (Linux; Android 12; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 Instagram 308.0.0.34.113 Android"
                        originalRequest.newBuilder()
                            .header("User-Agent", userAgent)
                            .header("Accept", "*/*")
                            .header("Accept-Language", "en-US,en;q=0.9")
                            .header("Accept-Encoding", "gzip, deflate, br")
                            .header("Connection", "keep-alive")
                            .header("Referer", "https://www.instagram.com/")
                            .header("Origin", "https://www.instagram.com")
                            .header("Sec-Fetch-Dest", "empty")
                            .header("Sec-Fetch-Mode", "cors")
                            .header("Sec-Fetch-Site", "cross-site")
                            .header("sec-ch-ua", "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
                            .header("sec-ch-ua-mobile", "?1")
                            .header("sec-ch-ua-platform", "\"Android\"")
                            .removeHeader("DNT")
                            .build()
                    }
                    chain.proceed(newRequest)
                }
                .build()
        }
    }

    private val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    } else {
        PendingIntent.FLAG_UPDATE_CURRENT
    }


    override suspend fun getForegroundInfo(): ForegroundInfo {
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "downloading_file"
        val isBatch = inputData.getBoolean("is_batch", false)
        val postId = inputData.getString(KEY_POST_ID)
        val notificationId = id.hashCode() + NOTIFICATION_ID_OFFSET
        val finalNotificationId = if (isBatch && postId != null) postId.hashCode() else notificationId

        val notification = if (isBatch) {
            NotificationCompat.Builder(applicationContext, VedInstaNotificationManager.CHANNEL_ID_SILENT)
                .setContentTitle("VedInsta · Downloading")
                .setContentText("Preparing files…")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        } else {
            createProgressNotification(fileName, 0, isBatch)
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                finalNotificationId,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(finalNotificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        val mediaUrl = inputData.getString(KEY_MEDIA_URL) ?: return Result.failure()
        val filePath = inputData.getString(KEY_FILE_PATH) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "downloading_file"
        val isBatch = inputData.getBoolean("is_batch", false)
        val postId = inputData.getString(KEY_POST_ID)
        
        val notificationId = id.hashCode() + NOTIFICATION_ID_OFFSET
        val finalNotificationId = if (isBatch && postId != null) postId.hashCode() else notificationId

        try {
            setForeground(getForegroundInfo())
            Log.d(TAG, "Foreground service started for worker $id with notification ID $finalNotificationId")
        } catch (e: Exception) {
            Log.e(TAG, "Error setting foreground info (permission or other issue)", e)
        }

        setProgress(workDataOf(
            PROGRESS to 0,
            KEY_FILE_NAME to fileName,
            KEY_MEDIA_TYPE to inputData.getString(KEY_MEDIA_TYPE)
        ))

        return try {
            Log.d(TAG, "Starting download for: $mediaUrl")
            val success = downloadWithProgress(mediaUrl, filePath, fileName, finalNotificationId, isBatch)
            if (success) {
                Log.d(TAG, "Download finished successfully: $filePath")
                setProgress(workDataOf(PROGRESS to 100))
                try {
                    notificationManagerCompat.cancel(finalNotificationId)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to cancel worker progress notification", e)
                }
                val outputData = workDataOf(
                    PROGRESS to 100,
                    KEY_FILE_PATH to filePath
                )
                Result.success(outputData)
            } else {
                Log.w(TAG, "Download failed or cancelled for: $filePath")
                try {
                    notificationManagerCompat.cancel(finalNotificationId)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to cancel worker progress notification on failure", e)
                }
                Result.failure()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Download failed with exception for $filePath", e)
            try {
                notificationManagerCompat.cancel(finalNotificationId)
            } catch (ex: Exception) {
                Log.w(TAG, "Failed to cancel worker progress notification on exception", ex)
            }
            Result.failure()
        }
    }

    private suspend fun downloadWithProgress(
        url: String,
        filePath: String,
        fileName: String,
        notificationId: Int,
        isBatch: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val client = sharedHttpClient
        val request = createEnhancedRequest(url)
        var file: File? = null
        var currentTotalBytesRead = 0L
        var contentLength = -1L
        var lastNotificationUpdateTime = 0L

        try {
            file = File(filePath)
            file.parentFile?.mkdirs()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "Download failed - Code: ${response.code} for $url")
                    return@withContext false
                }
                val body = response.body ?: run {
                    Log.e(TAG, "Empty response body for $url"); return@withContext false
                }
                contentLength = body.contentLength()
                Log.d(TAG, "File size: ${if (contentLength > 0) "${contentLength / 1024} KB" else "Unknown"}")

                body.byteStream().use { inputStream ->
                    FileOutputStream(file).use { outputStream ->
                        val buffer = ByteArray(64 * 1024)
                        var bytesRead: Int
                        currentTotalBytesRead = 0L

                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            if (isStopped) {
                                Log.d(TAG, "Download cancelled for $filePath")
                                runCatching { outputStream.close(); inputStream.close(); file.delete() }
                                return@withContext false
                            }
                            outputStream.write(buffer, 0, bytesRead)
                            currentTotalBytesRead += bytesRead

                            if (!isBatch && contentLength > 0) {
                                val now = System.currentTimeMillis()
                                if (now - lastNotificationUpdateTime >= NOTIFICATION_UPDATE_INTERVAL_MS) {
                                    val progress = (currentTotalBytesRead * 100 / contentLength).toInt()
                                    setProgress(workDataOf(
                                        PROGRESS to progress,
                                        KEY_FILE_NAME to fileName,
                                        KEY_MEDIA_TYPE to inputData.getString(KEY_MEDIA_TYPE)
                                    ))
                                    val notification = createProgressNotification(fileName, progress, isBatch)
                                    try {
                                        notificationManagerCompat.notify(notificationId, notification)
                                    } catch (e: SecurityException) {
                                        Log.w(TAG, "Permission denied updating notification")
                                    }
                                    lastNotificationUpdateTime = now
                                }
                            }
                        }
                    }
                }
            }

            if (contentLength <= 0 && currentTotalBytesRead == 0L && file.exists() && file.length() == 0L) {
                Log.w(TAG, "Downloaded zero-byte file (unknown or zero size): $filePath")
            } else if (contentLength > 0 && currentTotalBytesRead != contentLength) {
                Log.e(TAG, "Size mismatch: Expected=$contentLength, Got=$currentTotalBytesRead for $filePath")
                runCatching { file.delete() }
                return@withContext false
            }

            return@withContext true
        } catch (e: IOException) {
            Log.e(TAG, "IOException during download for $filePath", e)
            runCatching { file?.delete() }
            return@withContext false
        } catch (e: Exception) {
            Log.e(TAG, "Generic Exception during download for $filePath", e)
            runCatching { file?.delete() }
            return@withContext false
        }
    }


    private fun createProgressNotification(fileName: String, progress: Int, isBatch: Boolean = false): Notification {
        val title = "Downloading Media"
        val contentText = if (isBatch) {
            if (progress >= 100) "Downloading safely (Anti-Ban active)... (1/1 files)" else "Downloading safely (Anti-Ban active)... (0/1 files)"
        } else {
            "Downloading safely (Anti-Ban active)... $progress%"
        }
        val indeterminate = isBatch && progress < 100

        val mainActivityIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val contentPendingIntent: PendingIntent = PendingIntent.getActivity(
            applicationContext,
            id.hashCode(),
            mainActivityIntent,
            pendingIntentFlags
        )

        val cancelPendingIntent: PendingIntent = WorkManager.getInstance(applicationContext)
            .createCancelPendingIntent(id)

        // USE SILENT CHANNEL FOR PROGRESS
        val builder = NotificationCompat.Builder(applicationContext, VedInstaNotificationManager.CHANNEL_ID_SILENT)
            .setContentTitle(title)
            .setTicker(title)
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW) // Silent
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)

        if (isBatch) {
            builder.setProgress(0, 0, indeterminate)
        } else {
            builder.setProgress(100, progress, false)
        }

        return builder.build()
    }

    private fun createEnhancedRequest(url: String): Request {
        return Request.Builder()
            .url(url)
            .get()
            .build()
    }
}