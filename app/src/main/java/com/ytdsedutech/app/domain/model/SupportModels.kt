package com.ytdsedutech.app.domain.model

/** Mirrors the backend's /api/support and /api/notifications models. Times are milliseconds (UTC). */

data class SupportMessageRequest(val subject: String, val message: String)

data class SupportMessage(
    val id: String,
    val subject: String,
    val message: String,
    /** The team's answer; null while there is none. */
    val reply: String? = null,
    val created_ms: Long
)

data class AppNotification(
    val id: String,
    /** "announcement", "material" or "reply". */
    val kind: String,
    val title: String,
    val body: String,
    /** Only for "material": the category to open. */
    val category: String? = null,
    val created_ms: Long
)
