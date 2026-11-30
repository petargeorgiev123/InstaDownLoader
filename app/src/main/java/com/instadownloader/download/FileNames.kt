package com.instadownloader.download

object FileNames {

    private val unsafe = Regex("[^A-Za-z0-9._-]")

    /** `<owner>_<shortcode>.mp4`, or `<shortcode>.mp4` when the owner is unknown. */
    fun forVideo(owner: String?, shortcode: String): String {
        val base = if (owner.isNullOrBlank()) shortcode else "${owner.trim()}_$shortcode"
        return sanitize(base) + ".mp4"
    }

    /** Replaces every character other than ASCII letters, digits, `.`, `_` and `-` with `_`. */
    fun sanitize(name: String): String = unsafe.replace(name, "_")
}
