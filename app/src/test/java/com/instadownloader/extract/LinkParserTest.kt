package com.instadownloader.extract

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkParserTest {

    private fun post(code: String) = ParsedLink.Post(code, "https://www.instagram.com/p/$code/")

    @Test fun reel() = assertEquals(post("Cabc123_-x"), LinkParser.parse("https://www.instagram.com/reel/Cabc123_-x/"))

    @Test fun reelsPath() = assertEquals(post("Cabc"), LinkParser.parse("https://www.instagram.com/reels/Cabc/"))

    @Test fun post() = assertEquals(post("Bxyz"), LinkParser.parse("https://instagram.com/p/Bxyz"))

    @Test fun tv() = assertEquals(post("Tv1"), LinkParser.parse("https://www.instagram.com/tv/Tv1/"))

    @Test fun mobileHost() = assertEquals(post("Mob1"), LinkParser.parse("https://m.instagram.com/p/Mob1/"))

    @Test fun linkInsideCaption() =
        assertEquals(post("Cap1"), LinkParser.parse("Look at this! https://www.instagram.com/reel/Cap1/ so good"))

    @Test fun trackingParamsRemoved() {
        assertEquals(post("Trk1"), LinkParser.parse("https://www.instagram.com/reel/Trk1/?igsh=abc123"))
        assertEquals(post("Trk2"), LinkParser.parse("https://www.instagram.com/p/Trk2/?utm_source=ig_web#frag"))
    }

    @Test fun storyRejected() =
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("https://www.instagram.com/stories/someone/123456/"))

    @Test fun profileRejected() =
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("https://www.instagram.com/someone/"))

    @Test fun otherHostRejected() {
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("https://example.com/reel/abc/"))
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("https://notinstagram.com/p/abc/"))
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("https://instagram.com.evil.com/p/abc/"))
    }

    @Test fun emptyRejected() {
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse(""))
        assertEquals(ParsedLink.NotInstagram, LinkParser.parse("no link here"))
    }
}
