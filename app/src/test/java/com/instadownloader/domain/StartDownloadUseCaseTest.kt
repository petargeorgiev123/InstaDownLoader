package com.instadownloader.domain

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.instadownloader.data.AppDatabase
import com.instadownloader.data.DownloadRepository
import com.instadownloader.data.DownloadStatus
import com.instadownloader.download.PendingVideo
import com.instadownloader.download.VideoStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.OutputStream
import java.time.Clock

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class StartDownloadUseCaseTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: DownloadRepository
    private val enqueued = mutableListOf<String>()
    private val notices = mutableListOf<String>()
    private val existingFiles = mutableSetOf<String>()

    private val queue = object : DownloadQueue {
        override fun enqueue(shortcode: String, url: String) { enqueued += shortcode }
        override fun cancel(shortcode: String) = Unit
    }

    private val store = object : VideoStore {
        override fun createPending(fileName: String) = error("unused")
        override fun openOutput(video: PendingVideo): OutputStream = error("unused")
        override suspend fun publish(video: PendingVideo): Uri = error("unused")
        override fun delete(uri: Uri) = Unit
        override fun exists(uri: Uri) = uri.toString() in existingFiles
        override fun freeBytes() = Long.MAX_VALUE
    }

    private lateinit var useCase: StartDownloadUseCase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = DownloadRepository(db.downloadDao(), Clock.systemUTC())
        useCase = StartDownloadUseCase(repo, store, queue) { code, _ -> notices += code }
    }

    @After fun tearDown() = db.close()

    private val reel = "Look! https://www.instagram.com/reel/ABC/?igsh=xyz"

    @Test fun newLinkIsQueued() = runTest {
        assertEquals(StartResult.Started("ABC"), useCase(reel))
        assertEquals(listOf("ABC"), enqueued)
        val row = repo.findByShortcode("ABC")!!
        assertEquals(DownloadStatus.QUEUED, row.status)
        assertEquals("https://www.instagram.com/p/ABC/", row.sourceUrl)
    }

    @Test fun invalidLink() = runTest {
        assertEquals(StartResult.NotInstagram, useCase("https://example.com/video"))
        assertTrue(enqueued.isEmpty())
    }

    @Test fun duplicateWithExistingFile() = runTest {
        useCase(reel)
        repo.markDone("ABC", "content://media/1", "ABC.mp4")
        existingFiles += "content://media/1"

        val result = useCase(reel)

        assertTrue(result is StartResult.AlreadyDownloaded)
        assertEquals(listOf("ABC"), notices)
        assertEquals(1, enqueued.size)
    }

    @Test fun duplicateWithMissingFileDownloadsAgain() = runTest {
        useCase(reel)
        repo.markDone("ABC", "content://media/1", "ABC.mp4")

        assertEquals(StartResult.Started("ABC"), useCase(reel))
        assertEquals(2, enqueued.size)
        assertEquals(DownloadStatus.QUEUED, repo.findByShortcode("ABC")!!.status)
    }

    @Test fun forceSkipsDuplicateCheck() = runTest {
        useCase(reel)
        repo.markDone("ABC", "content://media/1", "ABC.mp4")
        existingFiles += "content://media/1"

        assertEquals(StartResult.Started("ABC"), useCase.restart("ABC"))
        assertTrue(notices.isEmpty())
    }

    @Test fun sharingTwiceWhileRunningKeepsTheRow() = runTest {
        useCase(reel)
        repo.updateStatus("ABC", DownloadStatus.DOWNLOADING)

        useCase(reel)

        // The row isn't reset; KEEP on the unique work makes the second enqueue a no-op.
        assertEquals(DownloadStatus.DOWNLOADING, repo.findByShortcode("ABC")!!.status)
    }

    @Test fun cancelMarksRowCancelled() = runTest {
        useCase(reel)
        useCase.cancel("ABC")
        assertEquals(DownloadStatus.CANCELLED, repo.findByShortcode("ABC")!!.status)
    }
}
