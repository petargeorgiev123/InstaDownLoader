package com.instadownloader.extract

sealed interface ParsedLink {
    data class Post(val shortcode: String, val cleanUrl: String) : ParsedLink
    data object NotInstagram : ParsedLink
}

object LinkParser {

    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    // scheme://(www.|m.)instagram.com/(p|reel|reels|tv)/<code>, then end, '/', '?' or '#'
    private val postRegex = Regex(
        """^https?://(?:www\.|m\.)?instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)(?:[/?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )

    /** Uses the first URL found in [sharedText]; Instagram may add a caption around it. */
    fun parse(sharedText: String): ParsedLink {
        val url = urlRegex.find(sharedText)?.value?.trimEnd('.', ',', ')', ';', '!') ?: return ParsedLink.NotInstagram
        val code = postRegex.matchEntire(url)?.groupValues?.get(1) ?: return ParsedLink.NotInstagram
        return ParsedLink.Post(code, "https://www.instagram.com/p/$code/")
    }
}
