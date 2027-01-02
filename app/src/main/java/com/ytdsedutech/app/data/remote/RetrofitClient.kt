package com.ytdsedutech.app.data.remote

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.ytdsedutech.app.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {

    private var _apiService: ApiService? = null
    val apiService: ApiService
        get() = _apiService ?: throw IllegalStateException("ApiService not initialized. Call init(context) first.")

    fun init(context: Context) {
        if (_apiService != null) return

        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // Starting a Book Test may wait for the AI to write questions.
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                if (path.contains("/api/book-test/books/") && path.endsWith("/attempts")) {
                    chain.withReadTimeout(120, TimeUnit.SECONDS).proceed(chain.request())
                } else {
                    chain.proceed(chain.request())
                }
            }

        // Request bodies contain passwords and OTPs, responses contain tokens:
        // log them only in debug builds, and never log the Authorization header.
        if (BuildConfig.DEBUG) {
            fun logger(logLevel: HttpLoggingInterceptor.Level) = HttpLoggingInterceptor().apply {
                level = logLevel
                redactHeader("Authorization")
            }
            val withBody = logger(HttpLoggingInterceptor.Level.BODY)
            val headersOnly = logger(HttpLoggingInterceptor.Level.HEADERS)
            builder.addInterceptor { chain ->
                // Logging a body loads all of it into memory first: too much for whole files.
                val isFile = chain.request().url.encodedPath.endsWith("/file")
                (if (isFile) headersOnly else withBody).intercept(chain)
            }
        }

        _apiService = Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL)
            .client(builder.build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }

    private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("user_prefs")

    fun getPrefsDataStore(context: Context): DataStore<Preferences> {
        return context.applicationContext.dataStore
    }
}
