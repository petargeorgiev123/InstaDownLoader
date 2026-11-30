package com.instadownloader.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

enum class DownloadStatus { QUEUED, EXTRACTING, DOWNLOADING, DONE, FAILED, CANCELLED }

enum class ErrorType { PRIVATE, NOT_FOUND, NO_VIDEO, BLOCKED, UNRECOGNIZED, NETWORK, NO_SPACE, LOGIN_REQUIRED }

/** One row per post: downloading a post again reuses its row. */
@Entity(tableName = "downloads", indices = [Index(value = ["shortcode"], unique = true)])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shortcode: String,
    /** Cleaned post link. */
    val sourceUrl: String,
    val owner: String? = null,
    val thumbnailUrl: String? = null,
    val status: DownloadStatus,
    /** 0..100, null when unknown. */
    val progress: Int? = null,
    val errorType: ErrorType? = null,
    val fileUri: String? = null,
    val fileName: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Stores enums by name, so reordering the enum constants never corrupts existing rows. */
class Converters {
    @TypeConverter fun statusToString(value: DownloadStatus): String = value.name
    @TypeConverter fun stringToStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)
    @TypeConverter fun errorToString(value: ErrorType?): String? = value?.name
    @TypeConverter fun stringToError(value: String?): ErrorType? = value?.let(ErrorType::valueOf)
}
