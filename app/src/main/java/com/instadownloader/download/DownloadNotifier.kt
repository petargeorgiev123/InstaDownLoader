package com.instadownloader.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.instadownloader.MainActivity
import com.instadownloader.R
import com.instadownloader.data.ErrorType
import com.instadownloader.domain.isRetryable
import com.instadownloader.domain.message
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** All download notifications. Posting silently does nothing when notifications are not allowed. */
@Singleton
class DownloadNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun progressId(shortcode: String) = shortcode.hashCode() and 0x3fffffff
    fun resultId(shortcode: String) = progressId(shortcode) or 0x40000000

    /** Progress notification; [percent] null shows an indeterminate bar. */
    fun progressNotification(shortcode: String, owner: String?, percent: Int?, preparing: Boolean): Notification =
        NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(if (preparing) R.string.notif_preparing else R.string.notif_downloading))
            .setContentText(owner?.let { "@$it" })
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .addAction(0, context.getString(R.string.action_cancel), broadcast(shortcode, NotificationActionReceiver.ACTION_CANCEL))
            .build()

    fun foregroundInfo(shortcode: String, notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(progressId(shortcode), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(progressId(shortcode), notification)
        }

    fun showProgress(shortcode: String, notification: Notification) = post(progressId(shortcode), notification)

    fun cancelProgress(shortcode: String) = manager.cancel(progressId(shortcode))

    fun showDone(shortcode: String, owner: String?, videoUri: Uri) {
        cancelProgress(shortcode)
        val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.notif_done))
            .setContentText(owner?.let { "@$it · " }.orEmpty() + context.getString(R.string.notif_done_text))
            .setAutoCancel(true)
            .setContentIntent(activity(shortcode, 1, VideoIntents.view(videoUri)))
            .addAction(0, context.getString(R.string.action_share), activity(shortcode, 2, VideoIntents.shareChooser(videoUri)))
            .build()
        post(resultId(shortcode), n)
    }

    fun showAlreadyDownloaded(shortcode: String, videoUri: Uri) {
        val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.already_downloaded))
            .setContentText(context.getString(R.string.notif_already_text))
            .setAutoCancel(true)
            .setContentIntent(activity(shortcode, 3, VideoIntents.view(videoUri)))
            .addAction(0, context.getString(R.string.action_open), activity(shortcode, 4, VideoIntents.view(videoUri)))
            .addAction(0, context.getString(R.string.action_download_again), broadcast(shortcode, NotificationActionReceiver.ACTION_DOWNLOAD_AGAIN))
            .build()
        post(resultId(shortcode), n)
    }

    fun showFailed(shortcode: String, error: ErrorType) {
        cancelProgress(shortcode)
        val b = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(context.getString(R.string.notif_failed))
            .setContentText(context.getString(error.message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
        if (error == ErrorType.LOGIN_REQUIRED) {
            // Opens the app, which shows the login page and then retries this post.
            val login = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SHARED_TEXT, "https://www.instagram.com/p/$shortcode/")
            b.setContentIntent(activity(shortcode, 5, login))
            b.addAction(0, context.getString(R.string.action_log_in), activity(shortcode, 6, login))
        } else if (error.isRetryable) {
            b.addAction(0, context.getString(R.string.action_retry), broadcast(shortcode, NotificationActionReceiver.ACTION_RETRY))
        }
        post(resultId(shortcode), b.build())
    }

    fun cancelResult(shortcode: String) = manager.cancel(resultId(shortcode))

    @SuppressLint("MissingPermission")
    private fun post(id: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) runCatching { manager.notify(id, notification) }
    }

    private fun openAppIntent(): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setPackage(context.packageName)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun activity(shortcode: String, slot: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode(shortcode, slot),
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun broadcast(shortcode: String, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode(shortcode, action.hashCode()),
            Intent(context, NotificationActionReceiver::class.java)
                .setAction(action)
                .putExtra(NotificationActionReceiver.EXTRA_SHORTCODE, shortcode),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun requestCode(shortcode: String, slot: Int) = 31 * shortcode.hashCode() + slot

    companion object {
        const val CHANNEL_PROGRESS = "downloads_progress"
        const val CHANNEL_RESULT = "downloads_result"
    }
}

/** Intents to open or share a saved video. */
object VideoIntents {
    fun view(uri: Uri): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, MediaStoreSaver.MIME_TYPE)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun shareChooser(uri: Uri): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType(MediaStoreSaver.MIME_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        null,
    )
}
