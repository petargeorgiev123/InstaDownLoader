package com.instadownloader.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** The file is bigger than the free space. */
class NoSpaceException : IOException("Not enough free space")

/** The video server answered with an error status (an expired CDN link, for example). */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

@Singleton
class FileDownloader @Inject constructor(
    private val client: OkHttpClient,
) {
    /**
     * Streams [url] into the stream returned by [open] in 64 KB chunks.
     * [beforeWrite] gets the size (null when unknown) and may throw, e.g. [NoSpaceException].
     * [onProgress] gets 0..100, or null when the size is unknown, at most every [progressIntervalMs].
     */
    suspend fun download(
        url: String,
        beforeWrite: (sizeBytes: Long?) -> Unit,
        open: () -> OutputStream,
        progressIntervalMs: Long = 500,
        nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
        onProgress: suspend (percent: Int?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        // Cancellation is checked between chunks; a stalled connection ends at the 30 s read timeout.
        val call = client.newCall(Request.Builder().url(url).get().build())
        run {
            call.execute().use { response ->
                if (!response.isSuccessful) throw HttpStatusException(response.code)
                val body = response.body ?: throw IOException("Empty body")
                val size = body.contentLength().takeIf { it > 0 }
                beforeWrite(size)
                onProgress(if (size != null) 0 else null)
                open().use { out ->
                    val input = body.byteStream()
                    val buffer = ByteArray(CHUNK)
                    var done = 0L
                    var lastReport = nowMs()
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val now = nowMs()
                        if (now - lastReport >= progressIntervalMs) {
                            lastReport = now
                            onProgress(size?.let { ((done * 100) / it).toInt().coerceIn(0, 100) })
                        }
                    }
                    out.flush()
                    if (size != null && done < size) throw IOException("Connection closed at $done of $size bytes")
                }
                onProgress(if (size != null) 100 else null)
            }
        }
    }

    private companion object {
        const val CHUNK = 64 * 1024
    }
}
