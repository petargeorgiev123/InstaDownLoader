package com.instadownloader.extract

data class VideoInfo(
    val shortcode: String,
    val videoUrl: String,
    /** Account name, used for the file name. */
    val owner: String?,
    val thumbnailUrl: String?,
)

sealed class ExtractError {
    data object Private : ExtractError()
    data object NotFound : ExtractError()
    /** Photo post or unsupported carousel. */
    data object NoVideo : ExtractError()
    /** Instagram wants a logged-in session (none, or it expired). */
    data object LoginRequired : ExtractError()
    /** Rate-limited, challenge, or Instagram's generic error page. */
    data object Blocked : ExtractError()
    /** The page format changed. */
    data object Unrecognized : ExtractError()
}

/** Failure carried by [VideoExtractor.extract]'s [Result]. */
class ExtractException(val error: ExtractError) : Exception(error.toString())

interface VideoExtractor {
    /**
     * Returns the video of the post, or a failure holding an [ExtractException].
     * Network problems are returned as a failure holding the `IOException`.
     */
    suspend fun extract(shortcode: String): Result<VideoInfo>
}
