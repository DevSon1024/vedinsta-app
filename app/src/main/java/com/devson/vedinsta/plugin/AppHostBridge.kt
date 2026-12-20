package com.devson.vedinsta.plugin

import android.content.Context
import android.util.Log
import com.devson.vedinsta.core.contract.HostBridge
import com.devson.vedinsta.extractor.facebook.FacebookPublicExtractor
import com.devson.vedinsta.nativeengine.NativeEngine
import com.devson.vedinsta.repository.SecurePreferences

/**
 * Host capability bridge provided by :app to dynamically loaded .dex extractors.
 */
class AppHostBridge(context: Context) : HostBridge {

    private val appContext = context.applicationContext
    private val securePrefs = SecurePreferences(appContext)

    override fun getInstagramSession(): Pair<String, String>? {
        if (!securePrefs.hasValidSession() || !securePrefs.isSessionActive()) {
            return null
        }
        val sessionId = securePrefs.getSessionId()?.takeIf { it.isNotBlank() } ?: return null
        val parts = mutableListOf("sessionid=$sessionId")
        securePrefs.getCsrfToken()?.takeIf { it.isNotBlank() }?.let { parts.add("csrftoken=$it") }
        securePrefs.getDsUserId()?.takeIf { it.isNotBlank() }?.let { parts.add("ds_user_id=$it") }
        val userAgent = securePrefs.getUserAgent().orEmpty()
        return parts.joinToString("; ") to userAgent
    }

    override fun getFacebookSession(): Pair<String, String>? {
        if (!securePrefs.hasValidFacebookSession() || !securePrefs.isFacebookSessionActive()) {
            return null
        }
        val cookies = securePrefs.getFacebookCookies()?.takeIf { it.isNotBlank() } ?: return null
        val userAgent = securePrefs.getFacebookUserAgent() ?: FacebookPublicExtractor.USER_AGENT
        return cookies to userAgent
    }

    override fun extractDataSjsScripts(html: String): List<String>? {
        if (!NativeEngine.isAvailable) return null
        return try {
            NativeEngine.nativeExtractDataSjsScripts(html).toList()
        } catch (_: UnsatisfiedLinkError) {
            null
        }
    }

    override fun extractMetaTag(html: String, propertyName: String): String? {
        if (!NativeEngine.isAvailable) return null
        return try {
            NativeEngine.nativeExtractMetaTag(html, propertyName)
        } catch (_: UnsatisfiedLinkError) {
            null
        }
    }

    override fun log(tag: String, message: String) {
        Log.d(tag, message)
    }
}
