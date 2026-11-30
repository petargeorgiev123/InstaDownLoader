package com.instadownloader.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DownloadRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: DownloadRepository
    private var nowMillis = 1_000L

    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = DownloadRepository(db.downloadDao(), clock)
    }

    @After fun tearDown() = db.close()

    private fun url(code: String) = "https://www.instagram.com/p/$code/"

    @Test fun insertCreatesQueuedRow() = runTest {
        repo.upsertQueued("A", url("A"))
        val row = repo.findByShortcode("A")!!
        assertEquals(DownloadStatus.QUEUED, row.status)
        assertEquals(url("A"), row.sourceUrl)
        assertEquals(1_000L, row.createdAt)
        assertNull(repo.findByShortcode("missing"))
    }

    @Test fun shortcodeIsUniqueAndRowIsReusedOnRedownload() = runTest {
        val id = repo.upsertQueued("A", url("A"))
        repo.updateVideoInfo("A", "owner", "https://cdn/thumb.jpg")
        repo.markDone("A", "content://media/1", "owner_A.mp4")

        nowMillis = 5_000L
        val again = repo.upsertQueued("A", url("A"))

        assertEquals(id, again)
        val rows = repo.observeAll().first()
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals(DownloadStatus.QUEUED, row.status)
        assertNull(row.fileUri)
        assertNull(row.progress)
        assertEquals("owner", row.owner)
        assertEquals(5_000L, row.createdAt)
    }

    @Test(expected = android.database.sqlite.SQLiteConstraintException::class)
    fun directDuplicateInsertIsRejected() = runTest {
        val dao = db.downloadDao()
        val row = DownloadEntity(shortcode = "A", sourceUrl = url("A"), status = DownloadStatus.QUEUED, createdAt = 1, updatedAt = 1)
        dao.insert(row)
        dao.insert(row)
    }

    @Test fun observeAllIsNewestFirst() = runTest {
        repo.upsertQueued("old", url("old"))
        nowMillis = 2_000L
        repo.upsertQueued("new", url("new"))
        assertEquals(listOf("new", "old"), repo.observeAll().first().map { it.shortcode })
    }

    @Test fun statusUpdates() = runTest {
        repo.upsertQueued("A", url("A"))

        repo.updateStatus("A", DownloadStatus.DOWNLOADING)
        repo.updateProgress("A", 150)
        repo.findByShortcode("A")!!.let {
            assertEquals(DownloadStatus.DOWNLOADING, it.status)
            assertEquals(100, it.progress)
        }

        repo.markFailed("A", ErrorType.NETWORK)
        repo.findByShortcode("A")!!.let {
            assertEquals(DownloadStatus.FAILED, it.status)
            assertEquals(ErrorType.NETWORK, it.errorType)
            assertNull(it.progress)
        }

        repo.markDone("A", "content://media/1", "A.mp4")
        repo.findByShortcode("A")!!.let {
            assertEquals(DownloadStatus.DONE, it.status)
            assertNull(it.errorType)
            assertEquals("content://media/1", it.fileUri)
            assertEquals("A.mp4", it.fileName)
        }

        repo.delete("A")
        assertNull(repo.findByShortcode("A"))
    }
}
