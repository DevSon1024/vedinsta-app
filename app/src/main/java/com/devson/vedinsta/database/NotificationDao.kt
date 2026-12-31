package com.devson.vedinsta.database

import androidx.lifecycle.LiveData
import androidx.room.*
import com.devson.vedinsta.util.UrlSanitizer

@Dao
interface NotificationDao {
    @Query(
        "SELECT * FROM notifications " +
            "WHERE status != 'SAVED' AND title NOT LIKE '%Media Found%' " +
            "ORDER BY (status IN ('EXTRACTING', 'DOWNLOADING') OR type = 'DOWNLOAD_PROGRESS' OR type = 'DOWNLOAD_STARTED') DESC, timestamp DESC"
    )
    fun getAllNotifications(): LiveData<List<NotificationEntity>>

    @Query("SELECT * FROM notifications WHERE isRead = 0 ORDER BY timestamp DESC")
    fun getUnreadNotifications(): LiveData<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0 AND type != :excludeType")
    fun getUnreadCount(excludeType: NotificationType): LiveData<Int>

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0 AND type != :excludeType")
    suspend fun getUnreadCountSync(excludeType: NotificationType): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: NotificationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAndReturnId(entity: NotificationEntity): Long

    @Update
    suspend fun updateNotification(notification: NotificationEntity)

    @Query("SELECT * FROM notifications WHERE id = :id LIMIT 1")
    suspend fun getNotificationById(id: Long): NotificationEntity?

    @Query(
        "UPDATE notifications SET status = :status, title = :title, message = :message, " +
            "errorDetail = :errorDetail, thumbnailPath = COALESCE(:thumbnailPath, thumbnailPath), " +
            "timestamp = :timestamp WHERE id = :id"
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        title: String,
        message: String,
        errorDetail: String? = null,
        thumbnailPath: String? = null,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE notifications SET status = :status, type = :type, title = :title, message = :message, " +
            "errorDetail = :errorDetail, thumbnailPath = COALESCE(:thumbnailPath, thumbnailPath), " +
            "postId = COALESCE(:postId, postId), timestamp = :timestamp WHERE id = :id"
    )
    suspend fun updateLifecycleStatus(
        id: Long,
        status: String,
        type: NotificationType,
        title: String,
        message: String,
        errorDetail: String? = null,
        thumbnailPath: String? = null,
        postId: String? = null,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE notifications SET status = 'CANCELLED', type = 'DOWNLOAD_FAILED', " +
            "title = 'Download Cancelled', message = 'Download was interrupted. Tap Retry to try again.' " +
            "WHERE status IN ('EXTRACTING', 'DOWNLOADING') OR type = 'DOWNLOAD_PROGRESS'"
    )
    suspend fun markStaleInProgressAsCancelled()

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markAsRead(id: Long)

    @Query("UPDATE notifications SET isRead = 1 WHERE type != :excludeType")
    suspend fun markAllAsRead(excludeType: NotificationType)

    @Query("SELECT * FROM notifications WHERE postId = :postId AND type = :type LIMIT 1")
    suspend fun getNotificationByPostIdAndType(postId: String, type: NotificationType): NotificationEntity?

    @Query("DELETE FROM notifications WHERE postId = :postId AND type = :type")
    suspend fun deleteNotificationByPostIdAndType(postId: String, type: NotificationType)

    @Delete
    suspend fun deleteNotification(notification: NotificationEntity)

    @Query("DELETE FROM notifications WHERE id = :id")
    suspend fun deleteNotificationById(id: Long)

    @Query("DELETE FROM notifications WHERE id IN (:ids)")
    suspend fun deleteNotificationsByIds(ids: List<Long>)

    @Query(
        "SELECT * FROM notifications " +
            "WHERE (status IN ('FAILED', 'CANCELLED') OR type = 'DOWNLOAD_FAILED') " +
            "AND title = :title " +
            "AND (sourceUrl = :normalizedUrl OR sourceUrl = :normalizedUrlWithSlash OR postUrl = :normalizedUrl OR postUrl = :normalizedUrlWithSlash) " +
            "ORDER BY timestamp DESC, id DESC"
    )
    suspend fun findMatchingFailures(
        normalizedUrl: String,
        normalizedUrlWithSlash: String,
        title: String
    ): List<NotificationEntity>

    @Query(
        "DELETE FROM notifications " +
            "WHERE (status IN ('FAILED', 'CANCELLED') OR type = 'DOWNLOAD_FAILED') " +
            "AND (sourceUrl = :normalizedUrl OR sourceUrl = :normalizedUrlWithSlash OR postUrl = :normalizedUrl OR postUrl = :normalizedUrlWithSlash)"
    )
    suspend fun deleteFailuresForUrl(normalizedUrl: String, normalizedUrlWithSlash: String)

    @Query("DELETE FROM notifications WHERE title LIKE '%Media Found%' OR (status = 'SAVED' AND (message LIKE 'Tap%' OR message LIKE 'Select from%' OR title = 'Link Saved'))")
    suspend fun deleteLegacyMediaFoundNotifications()

    @Query("SELECT * FROM notifications WHERE status IN ('FAILED', 'CANCELLED') OR type = 'DOWNLOAD_FAILED' ORDER BY timestamp DESC, id DESC")
    suspend fun getAllFailureNotifications(): List<NotificationEntity>

    @Transaction
    suspend fun upsertFailureNotification(
        existingRecordId: Long = -1L,
        sourceUrl: String,
        title: String,
        message: String,
        errorDetail: String? = null,
        platform: String = "INSTAGRAM",
        postId: String? = null,
        status: String = NotificationStatus.FAILED,
        timestamp: Long = System.currentTimeMillis()
    ): Long {
        val normalizedUrl = UrlSanitizer.normalizeUrlForDeduplication(sourceUrl)
        val normalizedWithSlash = if (normalizedUrl.isNotEmpty()) "$normalizedUrl/" else ""
        val existingMatches = if (normalizedUrl.isNotEmpty()) {
            findMatchingFailures(normalizedUrl, normalizedWithSlash, title)
        } else {
            emptyList()
        }
        val primaryExisting = existingMatches.firstOrNull { it.id != existingRecordId }
            ?: existingMatches.firstOrNull()

        return if (primaryExisting != null) {
            updateLifecycleStatus(
                id = primaryExisting.id,
                status = status,
                type = NotificationType.DOWNLOAD_FAILED,
                title = title,
                message = message,
                errorDetail = errorDetail,
                postId = postId,
                timestamp = timestamp
            )
            val duplicateIds = existingMatches.filter { it.id != primaryExisting.id }.map { it.id }
            if (duplicateIds.isNotEmpty()) {
                deleteNotificationsByIds(duplicateIds)
            }
            if (existingRecordId > 0L && existingRecordId != primaryExisting.id) {
                deleteNotificationById(existingRecordId)
            }
            primaryExisting.id
        } else if (existingRecordId > 0L) {
            updateLifecycleStatus(
                id = existingRecordId,
                status = status,
                type = NotificationType.DOWNLOAD_FAILED,
                title = title,
                message = message,
                errorDetail = errorDetail,
                postId = postId,
                timestamp = timestamp
            )
            existingRecordId
        } else {
            insertAndReturnId(
                NotificationEntity(
                    title = title,
                    message = message,
                    type = NotificationType.DOWNLOAD_FAILED,
                    timestamp = timestamp,
                    postId = postId,
                    postUrl = normalizedUrl.ifBlank { sourceUrl },
                    sourceUrl = normalizedUrl.ifBlank { sourceUrl },
                    status = status,
                    platform = platform,
                    errorDetail = errorDetail,
                    priority = NotificationPriority.HIGH
                )
            )
        }
    }

    @Transaction
    suspend fun cleanupMediaFoundAndDuplicates() {
        deleteLegacyMediaFoundNotifications()
        val failures = getAllFailureNotifications()
        val seenKeys = HashSet<String>()
        val duplicateIds = mutableListOf<Long>()
        for (item in failures) {
            val rawUrl = item.sourceUrl.ifBlank { item.postUrl.orEmpty() }
            val normalized = UrlSanitizer.normalizeUrlForDeduplication(rawUrl)
            if (normalized.isBlank()) continue
            val key = "${normalized.lowercase()}|${item.title.trim()}"
            if (!seenKeys.add(key)) {
                duplicateIds.add(item.id)
            }
        }
        if (duplicateIds.isNotEmpty()) {
            duplicateIds.chunked(500).forEach { chunk ->
                deleteNotificationsByIds(chunk)
            }
        }
    }

    @Query("DELETE FROM notifications WHERE timestamp < :cutoffTime")
    suspend fun deleteOldNotifications(cutoffTime: Long)

    @Query("DELETE FROM notifications WHERE status NOT IN ('EXTRACTING', 'DOWNLOADING') AND type != 'DOWNLOAD_PROGRESS' AND id NOT IN (SELECT id FROM (SELECT id FROM notifications WHERE status NOT IN ('EXTRACTING', 'DOWNLOADING') AND type != 'DOWNLOAD_PROGRESS' ORDER BY timestamp DESC LIMIT :limit))")
    suspend fun pruneNotifications(limit: Int)

    @Query("SELECT * FROM notifications WHERE type = :type ORDER BY timestamp DESC")
    fun getNotificationsByType(type: NotificationType): LiveData<List<NotificationEntity>>

    @Query("UPDATE notifications SET type = 'DOWNLOAD_FAILED', title = 'Download Failed', message = 'The download was interrupted or timed out.' WHERE type = 'DOWNLOAD_PROGRESS' AND timestamp < :cutoffTime")
    suspend fun markStaleDownloadsAsFailed(cutoffTime: Long)
}