package com.instadownloader.extract

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

val INSTAGRAM_BASE_URL: HttpUrl = "https://www.instagram.com/".toHttpUrl()

/** Public web app id sent by instagram.com itself. */
internal const val IG_APP_ID = "936619743392459"

/** Shared HTTP handling: maps status codes and login redirects to [ExtractError]s. */
abstract class InstagramExtractor(
    protected val client: OkHttpClient,
    protected val baseUrl: HttpUrl,
) : VideoExtractor {

    /** Shown in failure reports. */
    private val name: String = this::class.java.simpleName

    protected abstract fun request(shortcode: String): Request

    /** Reads a 200 response body that is not a login page. */
    protected abstract fun parse(shortcode: String, body: String): Result<VideoInfo>

    override suspend fun extract(shortcode: String): Result<VideoInfo> = withContext(Dispatchers.IO) {
        try {
            val request = request(shortcode).newBuilder()
                .tag(ShortcodeTag::class.java, ShortcodeTag(shortcode, name))
                .build()
            client.newCall(request).execute().use { response ->
                statusError(response)?.let { return@withContext fail(it) }
                val body = response.body?.string().orEmpty()
                if (isLoginPage(response, body)) return@withContext fail(ExtractError.Blocked)
                parse(shortcode, body)
            }
        } catch (e: IOException) {
            Result.failure(e)
        }
    }

    private fun statusError(response: Response): ExtractError? = when (response.code) {
        200 -> null
        404, 410 -> ExtractError.NotFound
        401, 403, 429 -> ExtractError.Blocked
        in 500..599 -> throw IOException("Instagram returned HTTP ${response.code}")
        else -> ExtractError.Unrecognized
    }

    /**
     * Login wall, rate limit, or the generic error page. Instagram serves the error page with HTTP 200
     * (`"pageID":"httpErrorPage"`) both for missing posts and for requests it refuses without login,
     * so it can't be told apart from a block and is treated as one (retryable).
     */
    private fun isLoginPage(response: Response, body: String): Boolean {
        val path = response.request.url.encodedPath
        return path.startsWith("/accounts/login") || path.startsWith("/challenge") ||
            body.contains("\"require_login\":true") ||
            body.contains("\"pageID\":\"httpErrorPage\"") ||
            body.contains("Please wait a few minutes before you try again")
    }

    protected fun page(path: String): HttpUrl = baseUrl.resolve(path) ?: error("bad path $path")

    protected fun fail(error: ExtractError): Result<VideoInfo> = Result.failure(ExtractException(error))

    internal fun toResult(shortcode: String, media: MediaFields): Result<VideoInfo>? = when {
        media.videoUrl != null -> Result.success(
            VideoInfo(shortcode, media.videoUrl.unescapeUrl(), media.owner, media.thumbnailUrl?.unescapeUrl()),
        )
        media.isVideo == false -> fail(ExtractError.NoVideo)
        else -> null
    }
}

/** `video_url` inside escaped JSON in a script, as a last resort for HTML pages. */
private val escapedVideoUrl = Regex("""\\?"video_url\\?"\s*:\s*\\?"(https?:[^"]+?)\\?"""")

/** Undoes JSON / HTML escaping of a URL taken from page source. URLs never contain backslashes. */
internal fun String.unescapeUrl(): String =
    replace("\\u0026", "&").replace("&amp;", "&").replace("\\", "")

internal fun findEscapedVideoUrl(html: String): String? = escapedVideoUrl.find(html)?.groupValues?.get(1)?.unescapeUrl()

/** POST to the public web GraphQL endpoint with the post query. No cookies, no login. */
class GraphQlExtractor(
    client: OkHttpClient,
    baseUrl: HttpUrl = INSTAGRAM_BASE_URL,
    private val docId: String = DOC_ID,
) : InstagramExtractor(client, baseUrl) {

    override fun request(shortcode: String): Request = Request.Builder()
        .url(page("graphql/query"))
        .header("X-IG-App-ID", IG_APP_ID)
        .header("X-FB-Friendly-Name", "PolarisPostActionLoadPostQueryQuery")
        .header("X-ASBD-ID", "129477")
        .header("Origin", baseUrl.toString().trimEnd('/'))
        .header("Referer", page("p/$shortcode/").toString())
        .post(
            FormBody.Builder()
                .add(
                    "variables",
                    """{"shortcode":"$shortcode","fetch_tagged_user_count":null,""" +
                        """"hoisted_comment_id":null,"hoisted_reply_id":null}""",
                )
                .add("doc_id", docId)
                .build(),
        )
        .build()

    override fun parse(shortcode: String, body: String): Result<VideoInfo> {
        val root = MediaJson.parse(body) ?: return fail(ExtractError.Unrecognized)
        val data = (root as? JsonObject)?.get("data") as? JsonObject ?: return fail(ExtractError.Unrecognized)
        // {"data":{"xdt_shortcode_media":null}} : deleted, private or not visible without login.
        val media = data["xdt_shortcode_media"] ?: data["shortcode_media"]
        if (media == null || media is JsonNull) return fail(ExtractError.NotFound)
        return toResult(shortcode, MediaJson.find(media)) ?: fail(ExtractError.Unrecognized)
    }

    companion object {
        /** Query id used by instagram.com for a single post. Confirm in the spike (task 2). */
        const val DOC_ID = "8845758582119845"
    }
}

/** GET `/p/<code>/embed/captioned/`, the page used to embed posts on other websites. */
class EmbedExtractor(
    client: OkHttpClient,
    baseUrl: HttpUrl = INSTAGRAM_BASE_URL,
) : InstagramExtractor(client, baseUrl) {

    override fun request(shortcode: String): Request =
        Request.Builder().url(page("p/$shortcode/embed/captioned/")).get().build()

    override fun parse(shortcode: String, body: String): Result<VideoInfo> {
        val doc = Jsoup.parse(body, page("p/$shortcode/embed/captioned/").toString())
        val owner = doc.selectFirst(".UsernameText, .Username")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val image = doc.selectFirst("img.EmbeddedMediaImage")?.absUrl("src")?.takeIf { it.isNotEmpty() }

        // 1. JSON with the media, embedded as an escaped string in a script.
        contextJson(doc)?.let { MediaJson.parse(it) }?.let { MediaJson.find(it) }?.let { media ->
            toResult(shortcode, media.copy(owner = media.owner ?: owner, thumbnailUrl = media.thumbnailUrl ?: image))
                ?.let { return it }
        }
        // 2. <video src> element, or a video_url anywhere in the scripts.
        val videoSrc = doc.selectFirst("video[src]")?.absUrl("src")?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("video source[src]")?.absUrl("src")?.takeIf { it.isNotEmpty() }
            ?: findEscapedVideoUrl(body)
        if (videoSrc != null) return Result.success(VideoInfo(shortcode, videoSrc.unescapeUrl(), owner, image))

        // 3. No video: work out why. The "broken embed" page is also shown for public posts when
        // Instagram refuses the request, so it is not proof that the post is gone.
        if (doc.selectFirst(".EmbedIsBroken, .EmbedBrokenMedia") != null) return fail(ExtractError.Blocked)
        if (image != null && doc.selectFirst(".EmbeddedMedia, .EmbeddedMediaImage") != null &&
            doc.selectFirst(".VideoContainer, .EmbeddedMediaVideo, [data-media-type=GraphVideo]") == null
        ) {
            return fail(ExtractError.NoVideo)
        }
        return fail(ExtractError.Unrecognized)
    }

    private fun contextJson(doc: Document): String? {
        val marker = "\"contextJSON\":"
        for (script in doc.select("script")) {
            val data = script.data()
            val start = data.indexOf(marker)
            if (start < 0) continue
            // The value is a JSON string literal holding more JSON: decode the literal first.
            val literal = readJsonStringLiteral(data, start + marker.length) ?: continue
            return runCatching { (MediaJson.json.parseToJsonElement(literal) as JsonPrimitive).content }.getOrNull()
        }
        return null
    }

    private fun readJsonStringLiteral(s: String, from: Int): String? {
        var i = from
        while (i < s.length && s[i].isWhitespace()) i++
        if (i >= s.length || s[i] != '"') return null
        val begin = i
        i++
        while (i < s.length) {
            when (s[i]) {
                '\\' -> i += 2
                '"' -> return s.substring(begin, i + 1)
                else -> i++
            }
        }
        return null
    }
}

/** GET the post page and read the `og:video` meta tags. */
class OgMetaExtractor(
    client: OkHttpClient,
    baseUrl: HttpUrl = INSTAGRAM_BASE_URL,
) : InstagramExtractor(client, baseUrl) {

    override fun request(shortcode: String): Request = Request.Builder().url(page("p/$shortcode/")).get().build()

    override fun parse(shortcode: String, body: String): Result<VideoInfo> {
        val doc = Jsoup.parse(body)
        fun meta(property: String) = doc.selectFirst("meta[property=$property], meta[name=$property]")
            ?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }

        val image = meta("og:image")
        val owner = (meta("og:title") ?: meta("twitter:title") ?: meta("og:description"))
            ?.let { Regex("""@([A-Za-z0-9._]+)""").find(it)?.groupValues?.get(1) }
        val video = meta("og:video:secure_url") ?: meta("og:video") ?: meta("og:video:url") ?: findEscapedVideoUrl(body)
        if (video != null) return Result.success(VideoInfo(shortcode, video.unescapeUrl(), owner, image))

        // A real post page has og:url pointing at the post; without og:video it's a photo.
        val ogUrl = meta("og:url").orEmpty()
        if (image != null && (ogUrl.contains("/p/") || ogUrl.contains("/reel/") || ogUrl.contains("/tv/"))) {
            return fail(ExtractError.NoVideo)
        }
        return fail(ExtractError.Unrecognized)
    }
}
