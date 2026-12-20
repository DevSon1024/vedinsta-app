package com.devson.vedinsta.core.contract

/**
 * Abstraction for scanning large HTML responses for embedded script payloads and Open Graph tags.
 * Allows pure-Kotlin extractor modules to use native C++ acceleration when available.
 */
interface ScriptScanner {
    val isAvailable: Boolean
    suspend fun extractDataSjsScripts(html: String): List<String>?
    suspend fun extractMetaTag(html: String, propertyName: String): String?
}
