package com.devson.vedinsta

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.devson.vedinsta.core.contract.MediaPlatform
import com.devson.vedinsta.repository.UnifiedMediaRouter
import com.devson.vedinsta.service.SharedLinkProcessingService
import kotlinx.coroutines.launch

class SharedLinkHandlerActivity : AppCompatActivity() {

    private val mediaRouter by lazy { UnifiedMediaRouter.createDefault(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Handle the shared intent
        when {
            intent?.action == Intent.ACTION_SEND && intent.type == "text/plain" -> {
                handleSharedText(intent)
            }
            intent?.action == Intent.ACTION_VIEW -> {
                handleViewIntent(intent)
            }
            else -> {
                Toast.makeText(this, "Unable to process shared content", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun handleSharedText(intent: Intent) {
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
            processSharedLink(sharedText)
        } ?: run {
            Toast.makeText(this, "No link found in shared content", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun handleViewIntent(intent: Intent) {
        intent.data?.toString()?.let { url ->
            processSharedLink(url)
        } ?: run {
            Toast.makeText(this, "Invalid link", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun processSharedLink(rawText: String) {
        lifecycleScope.launch {
            val extractedUrl = mediaRouter.extractFirstUrl(rawText)
            val platform = extractedUrl?.let { mediaRouter.detectPlatform(it) } ?: MediaPlatform.UNKNOWN

            if (extractedUrl != null && platform != MediaPlatform.UNKNOWN) {
                val serviceIntent = Intent(this@SharedLinkHandlerActivity, SharedLinkProcessingService::class.java).apply {
                    putExtra(SharedLinkProcessingService.EXTRA_INSTAGRAM_URL, extractedUrl)
                }
                startService(serviceIntent)

                Toast.makeText(
                    this@SharedLinkHandlerActivity,
                    "Processing ${platform.displayName} link...",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    this@SharedLinkHandlerActivity,
                    "Not a supported Instagram or Facebook link",
                    Toast.LENGTH_SHORT
                ).show()
            }

            finish()
        }
    }
}
