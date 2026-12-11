package com.instadownloader.data

import android.content.Context
import android.webkit.WebSettings
import com.instadownloader.di.BROWSER_USER_AGENT
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The user agent of the phone's WebView without the "; wv" marker. The login page and every request
 * to Instagram use it, so the session is always used with the browser identity it was created with.
 * Instagram refuses requests when a session created on an Android browser is used by "desktop Chrome".
 */
@Singleton
class WebViewUserAgent @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val value: String by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrNull()
            ?.replace("; wv", "")
            ?.takeIf { it.isNotBlank() }
            ?: BROWSER_USER_AGENT
    }
}
