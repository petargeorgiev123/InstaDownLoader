package com.instadownloader.download

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.instadownloader.domain.DownloadQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadScheduler @Inject constructor(
    private val workManager: WorkManager,
) : DownloadQueue {

    override fun enqueue(shortcode: String, url: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_SHORTCODE to shortcode, DownloadWorker.KEY_URL to url))
            // Without a connection the work waits and the row stays QUEUED ("Waiting for connection").
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(workName(shortcode), ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel(shortcode: String) {
        workManager.cancelUniqueWork(workName(shortcode))
    }

    companion object {
        const val TAG = "download"
        fun workName(shortcode: String) = "download-$shortcode"
    }
}
