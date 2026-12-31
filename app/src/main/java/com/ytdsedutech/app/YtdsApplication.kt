package com.ytdsedutech.app

import android.app.Application
import com.ytdsedutech.app.data.remote.RetrofitClient

/**
 * Process-wide startup hook.
 *
 * Application.onCreate() runs before any Activity (and therefore before any Compose
 * composition / ViewModel factory) is created, so this guarantees RetrofitClient is
 * initialized exactly once per process before RetrofitClient.apiService is ever read.
 */
class YtdsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RetrofitClient.init(applicationContext)
        NotificationWorker.update(this)
    }
}