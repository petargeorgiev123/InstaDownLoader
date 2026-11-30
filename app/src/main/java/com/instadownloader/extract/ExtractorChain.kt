package com.instadownloader.extract

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tries each extractor in order and returns the first success. When all fail, returns the most useful
 * failure: Private / NotFound / NoVideo, then LoginRequired, then Blocked, then a network error (worth
 * retrying), then Unrecognized.
 */
class ExtractorChain(private val extractors: List<VideoExtractor>) : VideoExtractor {

    override suspend fun extract(shortcode: String): Result<VideoInfo> {
        var best: Throwable? = null
        for (extractor in extractors) {
            val result = try {
                extractor.extract(shortcode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val failure = result.exceptionOrNull() ?: return result
            if (failure is CancellationException) throw failure
            if (best == null || rank(failure) > rank(best)) best = failure
        }
        return Result.failure(best ?: ExtractException(ExtractError.Unrecognized))
    }

    private fun rank(t: Throwable): Int = when {
        t is ExtractException -> when (t.error) {
            ExtractError.Private, ExtractError.NotFound, ExtractError.NoVideo -> 5
            ExtractError.LoginRequired -> 4
            ExtractError.Blocked -> 3
            ExtractError.Unrecognized -> 1
        }
        t is IOException -> 2
        else -> 0
    }
}
