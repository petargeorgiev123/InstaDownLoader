package com.instadownloader.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** A Gallery file being written. [file] is set on Android 8–9, where the file is written directly. */
data class PendingVideo(val uri: Uri, val file: File? = null)

/** Saves videos to the Gallery (`Movies/InstaDownLoader`). */
interface VideoStore {
    fun createPending(fileName: String): PendingVideo
    fun openOutput(video: PendingVideo): OutputStream
    /** Makes the file visible in the Gallery and returns its `content://` URI. */
    suspend fun publish(video: PendingVideo): Uri
    fun delete(uri: Uri)
    fun exists(uri: Uri): Boolean
    /** Free bytes on the volume the Gallery files go to. */
    fun freeBytes(): Long
}

@Singleton
class MediaStoreSaver @Inject constructor(
    @ApplicationContext private val context: Context,
) : VideoStore {

    private val resolver get() = context.contentResolver

    override fun createPending(fileName: String): PendingVideo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) createPendingQ(fileName) else createPendingLegacy(fileName)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createPendingQ(fileName: String): PendingVideo {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
        return PendingVideo(uri)
    }

    @Suppress("DEPRECATION")
    private fun createPendingLegacy(fileName: String): PendingVideo {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
        var file = File(dir, fileName)
        var n = 1
        while (file.exists()) file = File(dir, "${fileName.substringBeforeLast('.')} (${n++}).mp4")
        if (!file.createNewFile()) throw IOException("Cannot create $file")
        return PendingVideo(Uri.fromFile(file), file)
    }

    override fun openOutput(video: PendingVideo): OutputStream =
        video.file?.let { FileOutputStream(it) }
            ?: resolver.openOutputStream(video.uri, "w")
            ?: throw IOException("Cannot open ${video.uri}")

    override suspend fun publish(video: PendingVideo): Uri {
        val file = video.file
        if (file == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(video.uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }
            return video.uri
        }
        // Android 8–9: let the media scanner index the file and give us its content:// URI.
        return suspendCancellableCoroutine { cont ->
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(MIME_TYPE)) { _, uri ->
                if (cont.isActive) cont.resume(uri ?: Uri.fromFile(file))
            }
        }
    }

    override fun delete(uri: Uri) {
        runCatching {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                resolver.delete(uri, null, null)
            }
        }
    }

    override fun exists(uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") return@runCatching uri.path?.let { File(it).exists() } == true
        resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    override fun freeBytes(): Long = runCatching {
        StatFs(Environment.getExternalStorageDirectory().path).availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    companion object {
        const val FOLDER = "InstaDownLoader"
        const val MIME_TYPE = "video/mp4"
    }
}
