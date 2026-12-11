package com.instadownloader.extract

import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Request tag that links an Instagram request to the post and extractor it belongs to. */
data class ShortcodeTag(val shortcode: String, val extractor: String)

/**
 * Keeps a short summary of each Instagram response, per post, so a failed download can produce a
 * report the user can send. Only instagram.com responses are kept (never the video CDN), only in
 * memory, and only until the worker takes them.
 */
@Singleton
class HttpRecorder @Inject constructor() : Interceptor {

    private val entries = ConcurrentHashMap<String, MutableList<String>>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val tag = request.tag(ShortcodeTag::class.java)
        val response = chain.proceed(request)
        if (tag != null) {
            val body = runCatching { response.peekBody(MAX_PEEK).string() }.getOrDefault("")
            val list = entries.getOrPut(tag.shortcode) { mutableListOf() }
            synchronized(list) {
                list += summarize(tag, request.method, response, body)
                while (list.size > MAX_ENTRIES) list.removeAt(0)
            }
        }
        return response
    }

    /** Returns and forgets what was recorded for [shortcode]. */
    fun take(shortcode: String): List<String> = entries.remove(shortcode)?.let { synchronized(it) { it.toList() } }.orEmpty()

    companion object {
        private const val MAX_PEEK = 1_500_000L
        private const val MAX_ENTRIES = 12

        private val markers = listOf(
            "video_url", "video_versions", "og:video", "contextJSON", "xdt_shortcode_media",
            "xdt_api__v1__media__shortcode__web_info", "EmbedBrokenMedia", "EmbedIsBroken",
            "require_login", "httpErrorPage", "is_video", "media_type", "Please wait a few minutes",
            "login_required", "checkpoint_required", "/challenge/", "Sorry, this page", "isn't available",
        )

        internal fun summarize(tag: ShortcodeTag, method: String, response: Response, body: String): String = buildString {
            appendLine("### ${tag.extractor}: $method ${response.request.url.redact()} -> HTTP ${response.code}")
            response.priorResponse?.let { prior ->
                appendLine("redirected from: ${prior.request.url.redact()} (HTTP ${prior.code})")
                // Where Instagram sent the request: login page, security check or the home page.
                prior.header("Location")?.let { appendLine("redirect location: ${it.substringBefore('?')}") }
            }
            appendLine("content-type: ${response.header("Content-Type")} size: ${body.length}")
            Regex("""<title[^>]*>([^<]*)""").find(body)?.let { appendLine("title: ${it.groupValues[1].trim().take(120)}") }
            Regex(""""pageID":"([A-Za-z]+)"""").find(body)?.let { appendLine("pageID: ${it.groupValues[1]}") }
            val found = markers.mapNotNull { m -> countOf(body, m).takeIf { it > 0 }?.let { "$m=$it" } }
            appendLine("markers: ${found.joinToString().ifEmpty { "none" }}")
            Regex("""<meta property="og:[^>]{0,300}>""").findAll(body).take(8).forEach { appendLine("meta: ${it.value}") }
            val trimmed = body.trimStart()
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                appendLine("json: ${trimmed.take(4_000)}")
            } else {
                for (m in listOf("video_url", "contextJSON", "xdt_shortcode_media", "og:video", "EmbedBrokenMedia")) {
                    val i = body.indexOf(m)
                    if (i >= 0) appendLine("around $m: ${body.substring((i - 200).coerceAtLeast(0), (i + 600).coerceAtMost(body.length))}")
                }
            }
        }

        private fun countOf(text: String, needle: String): Int {
            var count = 0
            var i = text.indexOf(needle)
            while (i >= 0) {
                count++
                i = text.indexOf(needle, i + needle.length)
            }
            return count
        }

        /** Drops tracking query parameters (they may identify the person who shared the link). */
        private fun okhttp3.HttpUrl.redact(): String = newBuilder().query(null).build().toString()
    }
}
