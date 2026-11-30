package com.instadownloader.share

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.instadownloader.MainActivity
import com.instadownloader.R
import com.instadownloader.data.InstagramSession
import com.instadownloader.data.SettingsRepository
import com.instadownloader.domain.StartDownloadUseCase
import com.instadownloader.domain.StartResult
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Target of "Share" from Instagram. Has no screen: starts the download, shows a Toast and closes,
 * so the user stays in Instagram.
 */
@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    @Inject lateinit var startDownload: StartDownloadUseCase
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var session: InstagramSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            it.getStringExtra(Intent.EXTRA_TEXT) ?: it.getStringExtra(Intent.EXTRA_SUBJECT)
        }.orEmpty()

        lifecycleScope.launch {
            if (!settings.noticeAccepted.first() || !session.refresh()) {
                // First use, or not logged in: MainActivity shows the notice / login page, then starts the download.
                startActivity(
                    Intent(this@ShareReceiverActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SHARED_TEXT, text)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            } else {
                val message = when (startDownload(text)) {
                    is StartResult.Started -> R.string.download_started
                    StartResult.NotInstagram -> R.string.not_instagram_link
                    is StartResult.AlreadyDownloaded -> R.string.already_downloaded
                }
                Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }
}
