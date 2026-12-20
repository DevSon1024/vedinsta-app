package com.devson.vedinsta.core.contract

/**
 * Host capability bridge exposed by :app to dynamically loaded extractor plugins.
 */
interface HostBridge {
    fun getInstagramSession(): Pair<String, String>?

    fun getFacebookSession(): Pair<String, String>?

    fun extractDataSjsScripts(html: String): List<String>?

    fun extractMetaTag(html: String, propertyName: String): String?

    fun log(tag: String, message: String)
}
