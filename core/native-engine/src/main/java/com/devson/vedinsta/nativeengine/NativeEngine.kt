package com.devson.vedinsta.nativeengine

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * JNI bridge for the vedinsta_native C++ library.
 */
object NativeEngine {

    val isAvailable: Boolean = try {
        System.loadLibrary("vedinsta_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    external fun nativePing(): String

    external fun nativeExtractDataSjsScripts(html: String): Array<String>

    external fun nativeExtractMetaTag(html: String, propertyName: String): String?

    external fun nativeProbeVideo(fd: Int): LongArray?

    external fun nativeFastDownscale(src: Bitmap, dst: Bitmap): Boolean

    external fun nativeSha256File(filePath: String): String?

    /**
     * Safely verifies that the native library is loaded and reachable.
     */
    fun ping(): String {
        return if (isAvailable) {
            try {
                nativePing()
            } catch (_: UnsatisfiedLinkError) {
                "vedinsta_native_unavailable"
            }
        } else {
            "vedinsta_native_unavailable"
        }
    }

    /**
     * Extracts all `<script ... data-sjs ...>...</script>` JSON blocks on [Dispatchers.Default].
     * Returns `null` if the native library is unavailable.
     */
    suspend fun extractDataSjsScripts(html: String): List<String>? = withContext(Dispatchers.Default) {
        if (!isAvailable) return@withContext null
        try {
            nativeExtractDataSjsScripts(html).toList()
        } catch (_: UnsatisfiedLinkError) {
            null
        }
    }

    /**
     * Extracts and HTML-unescapes the `content` attribute of a `<meta property|name="...">` tag
     * on [Dispatchers.Default]. Returns `null` if the native library is unavailable or tag is absent.
     */
    suspend fun extractMetaTag(html: String, propertyName: String): String? =
        withContext(Dispatchers.Default) {
            if (!isAvailable) return@withContext null
            try {
                nativeExtractMetaTag(html, propertyName)
            } catch (_: UnsatisfiedLinkError) {
                null
            }
        }

    /**
     * Probes video metadata (`[durationMs, width, height, bitrate]`) from a file descriptor
     * on [Dispatchers.Default]. Returns `null` if unavailable or no video track is found.
     */
    suspend fun probeVideo(fd: Int): LongArray? = withContext(Dispatchers.Default) {
        if (!isAvailable || fd < 0) return@withContext null
        try {
            nativeProbeVideo(fd)
        } catch (_: UnsatisfiedLinkError) {
            null
        }
    }

    /**
     * Downscales [src] into pre-allocated [dst] using native bilinear box filtering
     * on [Dispatchers.Default]. Returns `false` if unavailable or formats are unsupported.
     */
    suspend fun fastDownscale(src: Bitmap, dst: Bitmap): Boolean = withContext(Dispatchers.Default) {
        if (!isAvailable) return@withContext false
        try {
            nativeFastDownscale(src, dst)
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    /**
     * Computes the lowercase hex SHA-256 digest of [file] on [Dispatchers.IO] using the
     * native C++ streaming implementation, falling back to [MessageDigest] if unavailable.
     */
    suspend fun sha256File(file: File): String = withContext(Dispatchers.IO) {
        if (isAvailable) {
            try {
                val nativeDigest = nativeSha256File(file.absolutePath)
                if (nativeDigest != null) {
                    return@withContext nativeDigest
                }
            } catch (_: UnsatisfiedLinkError) {
                // Fall through to JVM MessageDigest
            }
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
