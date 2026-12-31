package com.muzrc.downloadmy.data

import androidx.room.TypeConverter

class DownloadConverters {
    @TypeConverter
    fun fromStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus {
        return try {
            DownloadStatus.valueOf(value)
        } catch (_: IllegalArgumentException) {
            DownloadStatus.FAILED
        }
    }
}
