package com.instadownloader.data

import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Instagram session created by logging in on Instagram's own page in [com.instadownloader.ui.LoginActivity].
 * The app never sees the password. The session lives only in the WebView cookie store, which is in the
 * app's private storage (and excluded from backups); Log out removes it.
 */
@Singleton
class InstagramSession @Inject constructor() {

    private val _loggedIn = MutableStateFlow(false)
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    init {
        refresh()
    }

    fun refresh(): Boolean {
        val value = cookie(SESSION_COOKIE) != null
        _loggedIn.value = value
        return value
    }

    fun csrfToken(): String? = cookie("csrftoken")

    /** Called when Instagram rejects the session (expired or logged out elsewhere). */
    fun clearSession() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setCookie(BASE, "$SESSION_COOKIE=; Domain=.instagram.com; Path=/; Max-Age=0")
            cm.setCookie(BASE, "$SESSION_COOKIE=; Path=/; Max-Age=0")
            cm.flush()
        }
        refresh()
    }

    fun logOut() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        _loggedIn.value = false
    }

    private fun cookie(name: String): String? = runCatching {
        CookieManager.getInstance().getCookie(BASE)
            ?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotEmpty() && it != "\"\"" }
    }.getOrNull()

    companion object {
        const val BASE = "https://www.instagram.com"
        const val SESSION_COOKIE = "sessionid"

        fun isInstagramHost(host: String): Boolean = host == "instagram.com" || host.endsWith(".instagram.com")
    }
}

/**
 * Shares the WebView's Instagram cookies with OkHttp. Only instagram.com gets them: the video CDN and
 * every other host get no cookies.
 */
@Singleton
class WebViewCookieJar @Inject constructor() : CookieJar {

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!InstagramSession.isInstagramHost(url.host)) return emptyList()
        val header = runCatching { CookieManager.getInstance().getCookie(url.toString()) }.getOrNull() ?: return emptyList()
        return header.split(';').mapNotNull { Cookie.parse(url, it.trim()) }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!InstagramSession.isInstagramHost(url.host) || cookies.isEmpty()) return
        runCatching {
            val cm = CookieManager.getInstance()
            cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
        }
    }
}
