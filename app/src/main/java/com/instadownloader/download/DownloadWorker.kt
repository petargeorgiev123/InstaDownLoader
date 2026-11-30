package com.instadownloader.download

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.instadownloader.data.DownloadRepository
import com.instadownloader.data.DownloadStatus
import com.instadownloader.data.ErrorType
import com.instadownloader.domain.toErrorType
import com.instadownloader.data.InstagramSession
import com.instadownloader.extract.ExtractError
import com.instadownloader.extract.ExtractException
import com.instadownloader.extract.HttpRecorder
import com.instadownloader.extract.VideoExtractor
import com.instadownloader.extract.VideoInfo
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Finds the video, streams it into a pending Gallery file, publishes it and notifies.
 * Runs as a foreground worker so it continues when the user leaves the app.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val extractor: VideoExtractor,
    private val downloader: FileDownloader,
    private val store: VideoStore,
    private val repository: DownloadRepository,
    private val notifier: DownloadNotifier,
    private val recorder: HttpRecorder,
    private val reports: ReportStore,
    private val session: InstagramSession,
) : CoroutineWorker(context, params) {

    private val shortcode get() = inputData.getString(KEY_SHORTCODE).orEmpty()

    override suspend fun getForegroundInfo(): ForegroundInfo =
        notifier.foregroundInfo(shortcode, notifier.progressNotification(shortcode, null, null, preparing = true))

    override suspend fun doWork(): Result {
        val code = shortcode
        if (code.isEmpty()) return Result.failure()
        var pending: PendingVideo? = null
        try {
            showProgress(owner = null, percent = null, preparing = true)
            repository.updateStatus(code, DownloadStatus.EXTRACTING)

            val extracted = extractor.extract(code)
            val recorded = recorder.take(code)
            val info = extracted.getOrElse { e ->
                val error = (e as? ExtractException)?.error?.toString() ?: e.toString()
                reports.save(code, error, runAttemptCount + 1, recorded)
                return when (e) {
                    is ExtractException -> {
                        // Instagram rejected the session: forget it so the app asks to log in again.
                        if (e.error == ExtractError.LoginRequired) session.clearSession()
                        fail(code, e.error.toErrorType())
                    }
                    is IOException -> retryOrFail(code, e)
                    else -> throw e
                }
            }
            reports.delete(code)
            repository.updateVideoInfo(code, info.owner, info.thumbnailUrl)
            repository.updateStatus(code, DownloadStatus.DOWNLOADING)
            showProgress(info.owner, null, preparing = false)

            val fileName = FileNames.forVideo(info.owner, code)
            val file = store.createPending(fileName).also { pending = it }
            download(info, file)
            val uri = store.publish(file)
            pending = null

            repository.markDone(code, uri.toString(), fileName)
            notifier.showDone(code, info.owner, uri)
            return Result.success()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                pending?.let { store.delete(it.uri) }
                notifier.cancelProgress(code)
                // A user cancel marks the row CANCELLED before stopping the work. Any other stop
                // (network lost, system limits) is rescheduled by WorkManager, so the row goes back to QUEUED.
                if (repository.findByShortcode(code)?.status != DownloadStatus.CANCELLED) {
                    repository.updateStatus(code, DownloadStatus.QUEUED)
                }
            }
            throw e
        } catch (e: NoSpaceException) {
            pending?.let { store.delete(it.uri) }
            return fail(code, ErrorType.NO_SPACE)
        } catch (e: IOException) {
            pending?.let { store.delete(it.uri) }
            return retryOrFail(code, e)
        }
    }

    private suspend fun download(info: VideoInfo, file: PendingVideo) {
        downloader.download(
            url = info.videoUrl,
            beforeWrite = { size -> if (size != null && size > store.freeBytes()) throw NoSpaceException() },
            open = { store.openOutput(file) },
        ) { percent ->
            repository.updateProgress(info.shortcode, percent)
            setProgress(workDataOf(KEY_PROGRESS to (percent ?: -1)))
            showProgress(info.owner, percent, preparing = false)
        }
    }

    private suspend fun showProgress(owner: String?, percent: Int?, preparing: Boolean) {
        val notification = notifier.progressNotification(shortcode, owner, percent, preparing)
        try {
            setForeground(notifier.foregroundInfo(shortcode, notification))
        } catch (e: IllegalStateException) {
            // Android 12+ may refuse a foreground service from the background; keep going as normal work.
            Log.w(TAG, "Foreground not allowed", e)
            notifier.showProgress(shortcode, notification)
        }
    }

    private suspend fun retryOrFail(code: String, e: IOException): Result {
        Log.w(TAG, "Attempt ${runAttemptCount + 1} for $code failed", e)
        return if (runAttemptCount + 1 >= MAX_ATTEMPTS) {
            fail(code, ErrorType.NETWORK)
        } else {
            repository.updateStatus(code, DownloadStatus.QUEUED)
            Result.retry()
        }
    }

    private suspend fun fail(code: String, error: ErrorType): Result {
        repository.markFailed(code, error)
        notifier.showFailed(code, error)
        return Result.failure()
    }

    companion object {
        const val KEY_SHORTCODE = "shortcode"
        const val KEY_URL = "url"
        const val KEY_PROGRESS = "progress"
        const val MAX_ATTEMPTS = 3
        private const val TAG = "DownloadWorker"
    }
}
