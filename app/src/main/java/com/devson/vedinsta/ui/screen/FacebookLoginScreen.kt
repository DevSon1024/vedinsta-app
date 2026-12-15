package com.devson.vedinsta.ui.screen

import android.graphics.Bitmap
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.devson.vedinsta.repository.SecurePreferences
import com.devson.vedinsta.ui.VedInstaTopAppBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FacebookLoginScreen(
    onBackClick: () -> Unit,
    onLoginSuccess: () -> Unit = onBackClick
) {
    var isLoading by remember { mutableStateOf(true) }
    var hasCapturedLogin by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            VedInstaTopAppBar(
                title = "Facebook Sign In",
                showBackButton = true,
                onBackClick = onBackClick
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        val webView = this
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            @Suppress("DEPRECATION")
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            cacheMode = WebSettings.LOAD_NO_CACHE
                        }

                        val cookieManager = CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(webView, true)
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                if (hasCapturedLogin) return

                                val cookies = cookieManager.getCookie("https://www.facebook.com")
                                    ?: cookieManager.getCookie("https://m.facebook.com")
                                if (!cookies.isNullOrEmpty() && cookies.contains("c_user=") && cookies.contains("xs=")) {
                                    hasCapturedLogin = true
                                    val cUser = Regex("""c_user=(\d+)""").find(cookies)?.groupValues?.getOrNull(1)
                                    val displayName = if (!cUser.isNullOrEmpty()) "FB User ($cUser)" else "Facebook Account"
                                    val ua = webView.settings.userAgentString
                                    SecurePreferences(context).saveFacebookSession(
                                        cookies = cookies,
                                        userAgent = ua,
                                        username = displayName
                                    )
                                    Log.d("FacebookLoginWebView", "Captured Facebook session for $displayName")
                                    Toast.makeText(context, "Facebook session saved", Toast.LENGTH_SHORT).show()
                                    onLoginSuccess()
                                }
                            }
                        }

                        cookieManager.removeAllCookies {
                            cookieManager.flush()
                            post {
                                loadUrl("https://m.facebook.com/login/")
                            }
                        }
                    }
                }
            )

            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
