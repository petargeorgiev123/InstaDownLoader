package com.instadownloader.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.instadownloader.domain.StartDownloadUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Cancel, Retry and Download again buttons in the notifications. */
@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {

    @Inject lateinit var startDownload: StartDownloadUseCase
    @Inject lateinit var notifier: DownloadNotifier

    override fun onReceive(context: Context, intent: Intent) {
        val shortcode = intent.getStringExtra(EXTRA_SHORTCODE) ?: return
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_CANCEL -> startDownload.cancel(shortcode)
                    ACTION_RETRY, ACTION_DOWNLOAD_AGAIN -> {
                        notifier.cancelResult(shortcode)
                        startDownload.restart(shortcode)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_CANCEL = "com.instadownloader.action.CANCEL"
        const val ACTION_RETRY = "com.instadownloader.action.RETRY"
        const val ACTION_DOWNLOAD_AGAIN = "com.instadownloader.action.DOWNLOAD_AGAIN"
        const val EXTRA_SHORTCODE = "shortcode"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
