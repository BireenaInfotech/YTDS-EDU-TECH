package com.ytdsedutech.app.domain.model

/** Mirrors the backend's /api/downloads models (downloads/store.py). */

/** A file the student may download. */
data class DownloadItem(
    val id: String,
    val title: String,
    val category: String,
    val file_name: String
)

/** One row of the student's download history on the server. */
data class DownloadRecord(
    val material_id: String,
    val title: String,
    val category: String,
    val file_name: String
)
