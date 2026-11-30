package com.instadownloader.download

import android.content.Context
import android.os.Build
import com.instadownloader.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text reports of failed downloads, kept in the app's private storage until the user shares or
 * deletes them. They hold the post code and summaries of Instagram's answers, nothing else.
 */
@Singleton
class ReportStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dir get() = File(context.filesDir, "reports").apply { mkdirs() }

    private fun file(shortcode: String) = File(dir, "${FileNames.sanitize(shortcode)}.txt")

    fun save(shortcode: String, error: String, attempt: Int, entries: List<String>) {
        if (entries.isEmpty()) return
        val header = buildString {
            appendLine("InstaDownLoader report")
            appendLine("app: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("post: https://www.instagram.com/p/$shortcode/")
            appendLine("result: $error (attempt $attempt)")
            appendLine()
        }
        runCatching { file(shortcode).writeText(header + entries.joinToString("\n")) }
    }

    fun read(shortcode: String): String? = file(shortcode).takeIf { it.exists() }?.readText()

    fun has(shortcode: String): Boolean = file(shortcode).exists()

    fun delete(shortcode: String) {
        file(shortcode).delete()
    }
}
