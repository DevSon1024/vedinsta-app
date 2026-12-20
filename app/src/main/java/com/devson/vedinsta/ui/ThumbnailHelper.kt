package com.devson.vedinsta.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.devson.vedinsta.nativeengine.NativeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ThumbnailHelper {
    private const val TAG = "ThumbnailHelper"
    private const val MAX_THUMB_DIM = 720

    data class VideoMetadata(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val bitrate: Int
    )

    /**
     * Probes video metadata (`durationMs`, `width`, `height`, `bitrate`) using native NDK
     * `AMediaExtractor` via `ParcelFileDescriptor` (Scoped Storage compatible) with an
     * automatic fallback to [MediaMetadataRetriever].
     */
    suspend fun probeVideo(context: Context, uriOrPath: String): VideoMetadata? =
        withContext(Dispatchers.IO) {
            if (uriOrPath.isBlank()) return@withContext null

            val isContentUri = uriOrPath.startsWith("content://", ignoreCase = true)
            try {
                if (NativeEngine.isAvailable) {
                    val pfd = if (isContentUri) {
                        context.contentResolver.openFileDescriptor(Uri.parse(uriOrPath), "r")
                    } else {
                        val file = File(uriOrPath)
                        if (file.exists()) {
                            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                        } else {
                            null
                        }
                    }

                    pfd?.use { descriptor ->
                        val probed = NativeEngine.probeVideo(descriptor.fd)
                        if (probed != null && probed.size >= 4) {
                            return@withContext VideoMetadata(
                                durationMs = probed[0],
                                width = probed[1].toInt(),
                                height = probed[2].toInt(),
                                bitrate = probed[3].toInt()
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Native probeVideo failed for $uriOrPath, falling back", e)
            }

            // Fallback to MediaMetadataRetriever
            val retriever = MediaMetadataRetriever()
            try {
                if (isContentUri) {
                    retriever.setDataSource(context, Uri.parse(uriOrPath))
                } else {
                    retriever.setDataSource(uriOrPath)
                }
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull() ?: 0
                VideoMetadata(duration, width, height, bitrate)
            } catch (e: Exception) {
                Log.e(TAG, "Fallback probeVideo failed for $uriOrPath", e)
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                    // Ignored
                }
            }
        }

    /**
     * Downscales [src] to [targetWidth] x [targetHeight] using zero-GC native bilinear box
     * filtering when available, falling back to [Bitmap.createScaledBitmap].
     */
    suspend fun fastDownscale(src: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap =
        withContext(Dispatchers.IO) {
            if (targetWidth <= 0 || targetHeight <= 0 ||
                (src.width == targetWidth && src.height == targetHeight)
            ) {
                return@withContext src
            }

            try {
                if (NativeEngine.isAvailable && src.config == Bitmap.Config.ARGB_8888) {
                    val dst = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    if (NativeEngine.fastDownscale(src, dst)) {
                        return@withContext dst
                    }
                    dst.recycle()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Native fastDownscale failed, falling back", e)
            }

            Bitmap.createScaledBitmap(src, targetWidth, targetHeight, true)
        }

    /**
     * Checks if the file path points to a video. If so, extracts the first frame
     * and saves it as a static JPEG image in the cache directory, returning the path of the JPEG.
     * Otherwise, returns the original path.
     */
    fun getSafeThumbnailPath(context: Context, filePath: String): String {
        if (filePath.isBlank()) return filePath

        val file = File(filePath)
        if (!file.exists()) return filePath

        val ext = file.extension.lowercase()
        val isVideo = ext in listOf("mp4", "mov", "avi", "mkv", "webm")

        if (!isVideo) {
            return filePath
        }

        try {
            val thumbsDir = File(context.cacheDir, "post_thumbnails")
            if (!thumbsDir.exists()) {
                thumbsDir.mkdirs()
            }

            // Create a unique name for this video's thumbnail
            val thumbFile = File(thumbsDir, "${file.nameWithoutExtension}_thumb.jpg")
            if (thumbFile.exists() && thumbFile.length() > 0) {
                return thumbFile.absolutePath
            }

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                // Retrieve the frame at 0 microseconds (first frame)
                val bitmap = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bitmap != null) {
                    val scaled = downscaleSyncIfNeeded(bitmap)
                    try {
                        FileOutputStream(thumbFile).use { out ->
                            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        }
                    } finally {
                        if (scaled !== bitmap) {
                            scaled.recycle()
                        }
                        bitmap.recycle()
                    }
                    Log.d(TAG, "Successfully generated video thumbnail: ${thumbFile.absolutePath}")
                    return thumbFile.absolutePath
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to extract video frame from: $filePath", e)
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                    // Ignored
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in getSafeThumbnailPath for $filePath", e)
        }

        return filePath
    }

    private fun downscaleSyncIfNeeded(src: Bitmap): Bitmap {
        val maxDim = maxOf(src.width, src.height)
        if (maxDim <= MAX_THUMB_DIM) return src

        val ratio = MAX_THUMB_DIM.toFloat() / maxDim.toFloat()
        val dstW = maxOf(1, (src.width * ratio).toInt())
        val dstH = maxOf(1, (src.height * ratio).toInt())

        try {
            if (NativeEngine.isAvailable && src.config == Bitmap.Config.ARGB_8888) {
                val dst = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                if (NativeEngine.nativeFastDownscale(src, dst)) {
                    return dst
                }
                dst.recycle()
            }
        } catch (_: Exception) {
            // Fall through to Android Bitmap scaling
        }

        return Bitmap.createScaledBitmap(src, dstW, dstH, true)
    }
}
