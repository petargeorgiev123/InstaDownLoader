package com.instadownloader.domain

import android.net.Uri
import com.instadownloader.data.DownloadRepository
import com.instadownloader.data.DownloadStatus
import com.instadownloader.download.VideoStore
import com.instadownloader.extract.LinkParser
import com.instadownloader.extract.ParsedLink
import javax.inject.Inject

sealed interface StartResult {
    data class Started(val shortcode: String) : StartResult
    data object NotInstagram : StartResult
    data class AlreadyDownloaded(val shortcode: String, val fileUri: Uri) : StartResult
}

/** Enqueues the unique work for one post. Implemented with WorkManager in [DownloadScheduler]. */
interface DownloadQueue {
    fun enqueue(shortcode: String, url: String)
    fun cancel(shortcode: String)
}

/** Posts the "Already downloaded" notification. */
fun interface AlreadyDownloadedNotice {
    fun show(shortcode: String, fileUri: Uri)
}

class StartDownloadUseCase @Inject constructor(
    private val repository: DownloadRepository,
    private val store: VideoStore,
    private val queue: DownloadQueue,
    private val alreadyDownloaded: AlreadyDownloadedNotice,
) {
    /** [force] skips the "already downloaded" check ("Download again"). */
    suspend operator fun invoke(sharedText: String, force: Boolean = false): StartResult {
        val post = LinkParser.parse(sharedText) as? ParsedLink.Post ?: return StartResult.NotInstagram
        val existing = repository.findByShortcode(post.shortcode)

        if (!force && existing?.status == DownloadStatus.DONE) {
            val uri = existing.fileUri?.let(Uri::parse)
            if (uri != null && store.exists(uri)) {
                alreadyDownloaded.show(post.shortcode, uri)
                return StartResult.AlreadyDownloaded(post.shortcode, uri)
            }
        }

        val running = existing?.status in setOf(DownloadStatus.QUEUED, DownloadStatus.EXTRACTING, DownloadStatus.DOWNLOADING)
        if (!running) repository.upsertQueued(post.shortcode, post.cleanUrl)
        // Unique work with KEEP: sharing the same post twice runs it once.
        queue.enqueue(post.shortcode, post.cleanUrl)
        return StartResult.Started(post.shortcode)
    }

    /** Retry / Download again from a notification or the history, by shortcode. */
    suspend fun restart(shortcode: String): StartResult = invoke("https://www.instagram.com/p/$shortcode/", force = true)

    /** Marks the row CANCELLED first, so the worker knows the stop came from the user. */
    suspend fun cancel(shortcode: String) {
        repository.updateStatus(shortcode, DownloadStatus.CANCELLED)
        queue.cancel(shortcode)
    }
}
