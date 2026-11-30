package com.instadownloader.extract

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * Synthetic responses shaped like Instagram's (task 2 will replace them with recorded fixtures).
 */
class InstagramExtractorsTest {

    private val server = MockWebServer()
    private val client = OkHttpClient()
    private val routes = mutableMapOf<String, MockResponse>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                routes[request.requestUrl!!.encodedPath] ?: MockResponse().setResponseCode(404)
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private val base get() = server.url("/")
    private fun route(path: String, body: String, code: Int = 200) {
        routes[path] = MockResponse().setResponseCode(code).setBody(body)
    }

    private fun Result<VideoInfo>.error() = (exceptionOrNull() as? ExtractException)?.error

    // --- GraphQL ---

    @Test fun graphQlVideo() = runTest {
        route(
            "/graphql/query",
            """{"data":{"xdt_shortcode_media":{"__typename":"XDTGraphVideo","shortcode":"ABC","is_video":true,
               "video_url":"https://scontent.cdninstagram.com/v.mp4?a=1\u0026b=2",
               "display_url":"https://scontent.cdninstagram.com/t.jpg","owner":{"username":"some.user"}}},"status":"ok"}""",
        )
        val info = GraphQlExtractor(client, base).extract("ABC").getOrThrow()
        assertEquals(VideoInfo("ABC", "https://scontent.cdninstagram.com/v.mp4?a=1&b=2", "some.user", "https://scontent.cdninstagram.com/t.jpg"), info)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals(IG_APP_ID, request.getHeader("X-IG-App-ID"))
        val form = request.body.readUtf8()
        assertTrue(form.contains("doc_id=${GraphQlExtractor.DOC_ID}"))
        assertTrue(form.contains("ABC"))
    }

    @Test fun graphQlPhoto() = runTest {
        route("/graphql/query", """{"data":{"xdt_shortcode_media":{"is_video":false,"display_url":"https://x/t.jpg","owner":{"username":"u"}}}}""")
        assertEquals(ExtractError.NoVideo, GraphQlExtractor(client, base).extract("ABC").error())
    }

    @Test fun graphQlNullMediaIsNotFound() = runTest {
        route("/graphql/query", """{"data":{"xdt_shortcode_media":null},"status":"ok"}""")
        assertEquals(ExtractError.NotFound, GraphQlExtractor(client, base).extract("ABC").error())
    }

    @Test fun graphQlRateLimitedIsBlocked() = runTest {
        route("/graphql/query", "<html>Page Not Found</html>", code = 429)
        assertEquals(ExtractError.Blocked, GraphQlExtractor(client, base).extract("ABC").error())
        route("/graphql/query", "<html>Page Not Found</html>", code = 403)
        assertEquals(ExtractError.Blocked, GraphQlExtractor(client, base).extract("ABC").error())
    }

    @Test fun graphQlHtmlIsUnrecognized() = runTest {
        route("/graphql/query", "<html><body>something else</body></html>")
        assertEquals(ExtractError.Unrecognized, GraphQlExtractor(client, base).extract("ABC").error())
    }

    @Test fun serverErrorIsNetworkFailure() = runTest {
        route("/graphql/query", "oops", code = 503)
        assertTrue(GraphQlExtractor(client, base).extract("ABC").exceptionOrNull() is IOException)
    }

    // --- Embed ---

    @Test fun embedContextJson() = runTest {
        val inner = """{"context":{"media":{"shortcode":"ABC","is_video":true,"video_url":"https://cdn/v.mp4","owner":{"username":"emb"},"display_url":"https://cdn/t.jpg"}}}"""
        val literal = kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(inner))
        route(
            "/p/ABC/embed/captioned/",
            """<html><body><script>window.__additionalDataLoaded('extra',{"shortcode":"ABC","contextJSON":$literal});</script></body></html>""",
        )
        assertEquals(VideoInfo("ABC", "https://cdn/v.mp4", "emb", "https://cdn/t.jpg"), EmbedExtractor(client, base).extract("ABC").getOrThrow())
    }

    @Test fun embedVideoTag() = runTest {
        route(
            "/p/ABC/embed/captioned/",
            """<html><body><div class="Embed"><span class="UsernameText">tagger</span>
               <div class="EmbeddedMedia"><video class="EmbeddedMediaVideo" src="https://cdn/v2.mp4?x=1&amp;y=2"></video>
               <img class="EmbeddedMediaImage" src="https://cdn/t2.jpg"></div></div></body></html>""",
        )
        assertEquals(VideoInfo("ABC", "https://cdn/v2.mp4?x=1&y=2", "tagger", "https://cdn/t2.jpg"), EmbedExtractor(client, base).extract("ABC").getOrThrow())
    }

    @Test fun embedEscapedVideoUrlInScript() = runTest {
        route(
            "/p/ABC/embed/captioned/",
            """<html><script>var d = "{\"video_url\":\"https:\/\/cdn\/v3.mp4?a=1\\u0026b=2\"}";</script></html>""",
        )
        assertEquals("https://cdn/v3.mp4?a=1&b=2", EmbedExtractor(client, base).extract("ABC").getOrThrow().videoUrl)
    }

    @Test fun embedBrokenIsBlocked() = runTest {
        route("/p/ABC/embed/captioned/", """<html><body><div class="EmbedBrokenMedia">This post is unavailable</div></body></html>""")
        assertEquals(ExtractError.Blocked, EmbedExtractor(client, base).extract("ABC").error())
    }

    @Test fun genericErrorPageIsBlocked() = runTest {
        // What Instagram returned for a public Reel to an anonymous request on 2026-11-30.
        route("/p/ABC/", """<html><script>{"polarisRouteConfig":{"pageID":"httpErrorPage"},"url":"\/p\/ABC\/"}</script></html>""")
        assertEquals(ExtractError.Blocked, OgMetaExtractor(client, base).extract("ABC").error())
    }

    @Test fun rateLimitJsonIsBlocked() = runTest {
        route("/graphql/query", """{"message":"Please wait a few minutes before you try again.","require_login":true,"status":"fail"}""")
        assertEquals(ExtractError.Blocked, GraphQlExtractor(client, base).extract("ABC").error())
    }

    @Test fun requestsAreTaggedWithShortcode() = runTest {
        var tag: ShortcodeTag? = null
        val tagging = client.newBuilder().addInterceptor { chain ->
            tag = chain.request().tag(ShortcodeTag::class.java)
            chain.proceed(chain.request())
        }.build()
        route("/p/ABC/", "<html></html>")
        OgMetaExtractor(tagging, base).extract("ABC")
        assertEquals(ShortcodeTag("ABC", "OgMetaExtractor"), tag)
    }

    @Test fun embedPhotoIsNoVideo() = runTest {
        route(
            "/p/ABC/embed/captioned/",
            """<html><body><div class="EmbeddedMedia"><img class="EmbeddedMediaImage" src="https://cdn/p.jpg"></div></body></html>""",
        )
        assertEquals(ExtractError.NoVideo, EmbedExtractor(client, base).extract("ABC").error())
    }

    @Test fun loginRedirectIsBlocked() = runTest {
        routes["/p/ABC/embed/captioned/"] = MockResponse().setResponseCode(302).setHeader("Location", "/accounts/login/?next=x")
        route("/accounts/login/", "<html>Log in</html>")
        assertEquals(ExtractError.Blocked, EmbedExtractor(client, base).extract("ABC").error())
    }

    // --- og:video ---

    @Test fun ogVideo() = runTest {
        route(
            "/p/ABC/",
            """<html><head><meta property="og:title" content="Name (@og.user) • Instagram">
               <meta property="og:url" content="https://www.instagram.com/reel/ABC/">
               <meta property="og:image" content="https://cdn/t.jpg">
               <meta property="og:video" content="https://cdn/v.mp4?a=1&amp;b=2"></head></html>""",
        )
        assertEquals(VideoInfo("ABC", "https://cdn/v.mp4?a=1&b=2", "og.user", "https://cdn/t.jpg"), OgMetaExtractor(client, base).extract("ABC").getOrThrow())
    }

    @Test fun ogPhotoIsNoVideo() = runTest {
        route(
            "/p/ABC/",
            """<html><head><meta property="og:url" content="https://www.instagram.com/p/ABC/">
               <meta property="og:image" content="https://cdn/t.jpg"></head></html>""",
        )
        assertEquals(ExtractError.NoVideo, OgMetaExtractor(client, base).extract("ABC").error())
    }

    @Test fun ogGenericShellIsUnrecognized() = runTest {
        route("/p/ABC/", "<html><head><title>Instagram</title></head><body></body></html>")
        assertEquals(ExtractError.Unrecognized, OgMetaExtractor(client, base).extract("ABC").error())
    }

    @Test fun notFoundStatus() = runTest {
        route("/p/ABC/", "<html>Page Not Found</html>", code = 404)
        assertEquals(ExtractError.NotFound, OgMetaExtractor(client, base).extract("ABC").error())
    }
}
