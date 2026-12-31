package com.ytdsedutech.app.data.repository

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit

/** The notification switch, and what each student has already seen on this phone. */
class NotificationSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    /** The student's choice in Settings. */
    var wanted: Boolean
        get() = prefs.getBoolean("wanted", true)
        set(value) = prefs.edit { putBoolean("wanted", value) }

    /** Wanted, and also allowed by Android. */
    val active: Boolean
        get() = wanted && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Time of the newest item seen in the app; null if the list was never opened. */
    fun seenUpTo(student: String): Long? = read("seen:$student")
    fun setSeenUpTo(student: String, time: Long) = prefs.edit { putLong("seen:$student", time) }

    /** Time of the newest item shown as a phone notification. */
    fun announcedUpTo(student: String): Long? = read("announced:$student")
    fun setAnnouncedUpTo(student: String, time: Long) = prefs.edit { putLong("announced:$student", time) }

    private fun read(key: String): Long? = if (prefs.contains(key)) prefs.getLong(key, 0) else null
}
