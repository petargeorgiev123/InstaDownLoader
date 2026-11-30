package com.instadownloader.extract

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ExtractorChainTest {

    private val info = VideoInfo("abc", "https://cdn.example/v.mp4", "someone", null)

    private class Fake(private val result: () -> Result<VideoInfo>) : VideoExtractor {
        var calls = 0
        override suspend fun extract(shortcode: String): Result<VideoInfo> {
            calls++
            return result()
        }
    }

    private fun fails(error: ExtractError) = Fake { Result.failure(ExtractException(error)) }

    private fun Result<VideoInfo>.error(): ExtractError? = (exceptionOrNull() as? ExtractException)?.error

    @Test fun firstSuccessWinsAndLaterExtractorsAreSkipped() = runTest {
        val second = Fake { Result.success(info) }
        val third = Fake { Result.success(info.copy(owner = "other")) }
        val result = ExtractorChain(listOf(fails(ExtractError.Blocked), second, third)).extract("abc")
        assertEquals(info, result.getOrNull())
        assertEquals(1, second.calls)
        assertEquals(0, third.calls)
    }

    @Test fun specificErrorWinsOverBlockedAndUnrecognized() = runTest {
        val chain = ExtractorChain(
            listOf(fails(ExtractError.Unrecognized), fails(ExtractError.NotFound), fails(ExtractError.Blocked)),
        )
        assertEquals(ExtractError.NotFound, chain.extract("abc").error())
    }

    @Test fun loginRequiredWinsOverBlockedButNotOverNotFound() = runTest {
        val blocked = ExtractorChain(listOf(fails(ExtractError.Blocked), fails(ExtractError.LoginRequired)))
        assertEquals(ExtractError.LoginRequired, blocked.extract("abc").error())
        val notFound = ExtractorChain(listOf(fails(ExtractError.LoginRequired), fails(ExtractError.NotFound)))
        assertEquals(ExtractError.NotFound, notFound.extract("abc").error())
    }

    @Test fun blockedWinsOverUnrecognized() = runTest {
        val chain = ExtractorChain(listOf(fails(ExtractError.Unrecognized), fails(ExtractError.Blocked)))
        assertEquals(ExtractError.Blocked, chain.extract("abc").error())
    }

    @Test fun networkErrorWinsOverUnrecognized() = runTest {
        val chain = ExtractorChain(listOf(fails(ExtractError.Unrecognized), Fake { Result.failure(IOException()) }))
        assertTrue(chain.extract("abc").exceptionOrNull() is IOException)
    }

    @Test fun thrownExceptionIsTreatedAsFailure() = runTest {
        val throwing = object : VideoExtractor {
            override suspend fun extract(shortcode: String): Result<VideoInfo> = throw IOException("boom")
        }
        val result = ExtractorChain(listOf(throwing, Fake { Result.success(info) })).extract("abc")
        assertEquals(info, result.getOrNull())
    }

    @Test fun emptyChainIsUnrecognized() = runTest {
        assertEquals(ExtractError.Unrecognized, ExtractorChain(emptyList()).extract("abc").error())
    }
}
