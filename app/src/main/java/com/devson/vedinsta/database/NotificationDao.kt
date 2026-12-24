package com.devson.vedinsta.database

import androidx.lifecycle.LiveData
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY (status IN ('EXTRACTING', 'DOWNLOADING') OR type = 'DOWNLOAD_PROGRESS' OR type = 'DOWNLOAD_STARTED') DESC, timestamp DESC")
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

    @Query("DELETE FROM notifications WHERE timestamp < :cutoffTime")
    suspend fun deleteOldNotifications(cutoffTime: Long)

    @Query("DELETE FROM notifications WHERE status NOT IN ('EXTRACTING', 'DOWNLOADING') AND type != 'DOWNLOAD_PROGRESS' AND id NOT IN (SELECT id FROM (SELECT id FROM notifications WHERE status NOT IN ('EXTRACTING', 'DOWNLOADING') AND type != 'DOWNLOAD_PROGRESS' ORDER BY timestamp DESC LIMIT :limit))")
    suspend fun pruneNotifications(limit: Int)

    @Query("SELECT * FROM notifications WHERE type = :type ORDER BY timestamp DESC")
    fun getNotificationsByType(type: NotificationType): LiveData<List<NotificationEntity>>

    @Query("UPDATE notifications SET type = 'DOWNLOAD_FAILED', title = 'Download Failed', message = 'The download was interrupted or timed out.' WHERE type = 'DOWNLOAD_PROGRESS' AND timestamp < :cutoffTime")
    suspend fun markStaleDownloadsAsFailed(cutoffTime: Long)
}