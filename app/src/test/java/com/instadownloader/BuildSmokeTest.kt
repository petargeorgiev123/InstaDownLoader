package com.instadownloader

import com.instadownloader.di.BROWSER_USER_AGENT
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placeholder so the unit-test task runs in CI until the real tests land (task 3 onwards). */
class BuildSmokeTest {
    @Test
    fun userAgentLooksLikeADesktopBrowser() {
        assertTrue(BROWSER_USER_AGENT.contains("Chrome/"))
    }
}
