package com.devson.vedinsta.viewmodel

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.devson.vedinsta.VedInstaApplication
import com.devson.vedinsta.database.AppDatabase
import com.devson.vedinsta.database.NotificationDao
import com.devson.vedinsta.database.NotificationEntity
import com.devson.vedinsta.database.NotificationStatus
import com.devson.vedinsta.database.NotificationType
import com.devson.vedinsta.service.SharedLinkProcessingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationViewModel(application: Application) : AndroidViewModel(application) {
    private val notificationDao: NotificationDao = AppDatabase.getDatabase(application).notificationDao()

    val allNotifications: LiveData<List<NotificationEntity>> = notificationDao.getAllNotifications()
    val unreadNotifications: LiveData<List<NotificationEntity>> = notificationDao.getUnreadNotifications()
    val unreadCount: LiveData<Int> = notificationDao.getUnreadCount(NotificationType.DOWNLOAD_PROGRESS)

    init {
        cleanStaleDownloads()
    }

    fun cleanStaleDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                notificationDao.markStaleInProgressAsCancelled()
                notificationDao.cleanupMediaFoundAndDuplicates()
                com.devson.vedinsta.notification.VedInstaNotificationManager.getInstance(getApplication())
                    .cancelAllDownloadProgressNotifications()
            } catch (e: Exception) {
                Log.e("NotificationViewModel", "Failed to clean stale downloads", e)
            }
        }
    }

    fun cancelDownload(notification: NotificationEntity) {
        viewModelScope.launch {
            val postId = notification.postId
            if (postId != null) {
                try {
                    // Cancel WorkManager tasks by tag
                    androidx.work.WorkManager.getInstance(getApplication()).cancelAllWorkByTag(postId)
                    // Cancel DownloadService active jobs
                    com.devson.vedinsta.service.DownloadService.cancelDownload(postId)
                    // Cancel system notifications for this post and service progress
                    val notificationMgr = com.devson.vedinsta.notification.VedInstaNotificationManager.getInstance(getApplication())
                    notificationMgr.cancelDownloadNotification(postId.hashCode())
                    notificationMgr.cancelDownloadNotification(com.devson.vedinsta.service.DownloadService.NOTIFICATION_ID_DOWNLOAD_SERVICE)
                } catch (e: Exception) {
                    Log.e("NotificationViewModel", "Failed to cancel running downloads for $postId", e)
                }
            }
            // Delete notification from DB
            notificationDao.deleteNotificationById(notification.id)
        }
    }

    suspend fun resolvePostUrl(notification: NotificationEntity): String? = withContext(Dispatchers.IO) {
        if (notification.sourceUrl.isNotBlank()) {
            return@withContext notification.sourceUrl
        }
        if (!notification.postUrl.isNullOrBlank()) {
            return@withContext notification.postUrl
        }
        val postId = notification.postId
        if (!postId.isNullOrBlank()) {
            if (postId.startsWith("http://") || postId.startsWith("https://")) {
                return@withContext postId
            }
            if (!postId.startsWith("batch_") && !postId.startsWith("single_") && !postId.contains(" ") && !postId.contains("/")) {
                return@withContext "https://www.instagram.com/p/$postId/"
            }
            try {
                val db = AppDatabase.getDatabase(getApplication())
                val post = db.downloadedPostDao().getPostById(postId)
                if (!post?.postUrl.isNullOrBlank()) {
                    return@withContext post?.postUrl
                }
            } catch (e: Exception) {
                Log.e("NotificationViewModel", "Error resolving postUrl from DB for $postId", e)
            }
        }
        null
    }

    fun retryNotification(entity: NotificationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val url = entity.sourceUrl.ifBlank { resolvePostUrl(entity).orEmpty() }
            if (url.isBlank()) {
                Log.w("NotificationViewModel", "Cannot retry notification ${entity.id}: sourceUrl is blank")
                return@launch
            }
            try {
                notificationDao.updateLifecycleStatus(
                    id = entity.id,
                    status = NotificationStatus.EXTRACTING,
                    type = NotificationType.DOWNLOAD_PROGRESS,
                    title = "Retrying...",
                    message = url,
                    errorDetail = null,
                    timestamp = System.currentTimeMillis()
                )
                val app = getApplication<VedInstaApplication>()
                val intent = Intent(app, SharedLinkProcessingService::class.java).apply {
                    putExtra(SharedLinkProcessingService.EXTRA_INSTAGRAM_URL, url)
                    putExtra(SharedLinkProcessingService.EXTRA_NOTIFICATION_RECORD_ID, entity.id)
                }
                app.startService(intent)
            } catch (e: Exception) {
                Log.e("NotificationViewModel", "Failed to retry notification for $url", e)
            }
        }
    }

    fun retryDownload(notification: NotificationEntity) {
        retryNotification(notification)
    }

    fun markAsRead(id: Long) {
        viewModelScope.launch {
            notificationDao.markAsRead(id)
        }
    }

    fun markAllAsRead() {
        viewModelScope.launch {
            notificationDao.markAllAsRead(NotificationType.DOWNLOAD_PROGRESS)
        }
    }

    fun deleteNotification(id: Long) {
        viewModelScope.launch {
            notificationDao.deleteNotificationById(id)
        }
    }

    fun getNotificationsByType(type: NotificationType): LiveData<List<NotificationEntity>> {
        return notificationDao.getNotificationsByType(type)
    }

    fun cleanOldNotifications() {
        viewModelScope.launch {
            val cutoffTime = System.currentTimeMillis() - (30 * 24 * 60 * 60 * 1000L) // 30 days
            notificationDao.deleteOldNotifications(cutoffTime)
        }
    }

    fun pruneNotifications(limit: Int) {
        if (limit <= 0) return
        viewModelScope.launch {
            notificationDao.pruneNotifications(limit)
        }
    }
}