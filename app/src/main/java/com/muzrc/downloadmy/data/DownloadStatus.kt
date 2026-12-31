package com.muzrc.downloadmy.data

enum class DownloadStatus(val labelMs: String) {
    QUEUED("Dalam Giliran"),
    PROBING("Menyemak Pelayan"),
    DOWNLOADING("Memuat Turun"),
    PAUSED("Dijeda"),
    VERIFYING("Mengesahkan SHA-256"),
    COMPLETED("Selesai"),
    FAILED("Ralat"),
    CORRUPT("Fail Rosak / Corrupt"),
    CANCELLED("Dibatalkan");

    val isActiveTab: Boolean
        get() = this == QUEUED || this == PROBING || this == DOWNLOADING || this == VERIFYING

    val isPausedOrErrorTab: Boolean
        get() = this == PAUSED || this == FAILED || this == CORRUPT || this == CANCELLED

    val isCompletedTab: Boolean
        get() = this == COMPLETED

    val canResume: Boolean
        get() = this == PAUSED || this == FAILED || this == QUEUED
}
