package com.instadownloader.data

import kotlinx.coroutines.flow.Flow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepository @Inject constructor(
    private val dao: DownloadDao,
    private val clock: Clock,
) {
    private fun now() = clock.millis()

    /** Newest first. */
    fun observeAll(): Flow<List<DownloadEntity>> = dao.observeAll()

    suspend fun findByShortcode(shortcode: String): DownloadEntity? = dao.findByShortcode(shortcode)

    suspend fun upsertQueued(shortcode: String, sourceUrl: String): Long =
        dao.upsertQueued(shortcode, sourceUrl, now())

    suspend fun updateStatus(shortcode: String, status: DownloadStatus) =
        dao.updateStatus(shortcode, status, now())

    suspend fun updateProgress(shortcode: String, progress: Int?) =
        dao.updateProgress(shortcode, progress?.coerceIn(0, 100), now())

    suspend fun updateVideoInfo(shortcode: String, owner: String?, thumbnailUrl: String?) =
        dao.updateVideoInfo(shortcode, owner, thumbnailUrl, now())

    suspend fun markDone(shortcode: String, fileUri: String, fileName: String) =
        dao.markDone(shortcode, fileUri, fileName, now())

    suspend fun markFailed(shortcode: String, errorType: ErrorType) =
        dao.markFailed(shortcode, errorType, now())

    suspend fun delete(shortcode: String) = dao.delete(shortcode)
}
