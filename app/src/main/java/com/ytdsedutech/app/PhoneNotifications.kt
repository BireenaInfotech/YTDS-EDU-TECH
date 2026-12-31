package com.ytdsedutech.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.repository.NotificationSettings
import com.ytdsedutech.app.domain.model.ApiResult
import com.ytdsedutech.app.domain.model.AppNotification
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/** Heading and text of a notification, in the app's language. */
internal fun notificationText(context: Context, item: AppNotification): Pair<String, String> = when (item.kind) {
    "material" -> {
        val category = learningCategories.find { it.id == item.category }?.let { context.getString(it.title) }
        context.getString(R.string.notifications_new_in, category ?: item.category.orEmpty()) to item.title
    }
    "reply" -> context.getString(R.string.notifications_reply, item.title) to item.body
    else -> item.title to item.body
}

/**
 * Items for a phone notification: newer than everything seen in the app or
 * announced before. The first check only sets the starting point, so a new
 * student is not flooded with old news.
 */
internal fun itemsToAnnounce(items: List<AppNotification>, seen: Long?, announced: Long?): List<AppNotification> {
    val last = listOfNotNull(seen, announced).maxOrNull() ?: return emptyList()
    return items.filter { it.created_ms > last }.sortedByDescending { it.created_ms }
}

/** Asks the backend for news about once an hour, also while the app is closed. */
class NotificationWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val settings = NotificationSettings(applicationContext)
        if (!settings.active) return Result.success()
        val auth = AuthRepository(RetrofitClient.apiService, applicationContext)
        val student = auth.getUserId().first() ?: return Result.success()
        val answer = auth.withAuth { RetrofitClient.apiService.getNotifications(it) }
        // On an error the next hourly check tries again.
        val items = (answer as? ApiResult.Success)?.data ?: return Result.success()
        // The student may have logged out while we were waiting.
        if (auth.getUserId().first() != student) return Result.success()

        val fresh = itemsToAnnounce(items, settings.seenUpTo(student), settings.announcedUpTo(student))
        if (fresh.isNotEmpty()) show(fresh)
        settings.setAnnouncedUpTo(student, items.maxOfOrNull { it.created_ms } ?: 0)
        return Result.success()
    }

    @SuppressLint("MissingPermission") // settings.active has checked it
    private fun show(items: List<AppNotification>) {
        val context = ContextCompat.getContextForLanguage(applicationContext)
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.profile_notifications)).build()
        )
        val (title, text) = notificationText(context, items.first())
        val style = if (items.size == 1) NotificationCompat.BigTextStyle().bigText(text)
        else NotificationCompat.InboxStyle().also { inbox ->
            items.take(5).forEach { item -> notificationText(context, item).let { inbox.addLine("${it.first}: ${it.second}") } }
        }
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.OPEN_NOTIFICATIONS, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_profile_bell)
                .setContentTitle(if (items.size == 1) title else context.getString(R.string.notifications_many, items.size))
                .setContentText(text)
                .setStyle(style)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                )
                .build()
        )
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 1
        private const val WORK = "notifications"

        /** Start or stop the hourly check, to match the switch in Settings. */
        fun update(context: Context) {
            val work = WorkManager.getInstance(context)
            if (!NotificationSettings(context).active) {
                work.cancelUniqueWork(WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<NotificationWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** After reading the list, and at logout: it may show a private support reply. */
        fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
