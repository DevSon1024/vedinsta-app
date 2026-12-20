package com.devson.vedinsta.nativeengine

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
}
