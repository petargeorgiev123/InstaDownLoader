package com.instadownloader.download

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {

    @Test fun ownerAndShortcode() = assertEquals("some.user_Cabc-1_x.mp4", FileNames.forVideo("some.user", "Cabc-1_x"))

    @Test fun unknownOwner() {
        assertEquals("Cabc.mp4", FileNames.forVideo(null, "Cabc"))
        assertEquals("Cabc.mp4", FileNames.forVideo("  ", "Cabc"))
    }

    @Test fun unsafeCharactersReplaced() {
        assertEquals("a_b_c_d_Cabc.mp4", FileNames.forVideo("a/b c:d", "Cabc"))
        assertEquals("jos__Cabc.mp4", FileNames.forVideo("josé", "Cabc"))
    }
}
