package com.devson.vedinsta.nativeengine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
}
