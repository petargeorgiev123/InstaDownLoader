package com.instadownloader.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.instadownloader.data.InstagramSession
import com.instadownloader.data.WebViewUserAgent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shows Instagram's own login page. The password is typed into Instagram's page and goes only to
 * Instagram; the app only checks for the session cookie and closes once it appears.
 */
@AndroidEntryPoint
class LoginActivity : ComponentActivity() {

    @Inject lateinit var session: InstagramSession

    @Inject lateinit var userAgent: WebViewUserAgent

    private lateinit var web: WebView
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CookieManager.getInstance().setAcceptCookie(true)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true // Instagram's login page needs it
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            // Without "; wv" (some sites refuse embedded WebViews), and the same value the downloads send.
            settings.userAgentString = userAgent.value
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val host = request.url.host ?: return true
                    // Stay on Instagram (and Facebook, for "Log in with Facebook"); block everything else.
                    return !(InstagramSession.isInstagramHost(host) || isFacebookHost(host))
                }

                override fun onPageFinished(view: WebView, url: String?) = checkLoggedIn()

                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = checkLoggedIn()
            }
        }
        setContentView(web)
        if (savedInstanceState == null) web.loadUrl(LOGIN_URL) else web.restoreState(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        // Instagram's page is a single-page app: also poll, in case login completes without a navigation.
        lifecycleScope.launch {
            while (!done) {
                delay(1_000)
                checkLoggedIn()
            }
        }
    }

    private fun checkLoggedIn() {
        if (done || !session.refresh()) return
        done = true
        CookieManager.getInstance().flush()
        setResult(Activity.RESULT_OK)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private fun isFacebookHost(host: String) = host == "facebook.com" || host.endsWith(".facebook.com")

    private companion object {
        const val LOGIN_URL = "https://www.instagram.com/accounts/login/"
    }
}
