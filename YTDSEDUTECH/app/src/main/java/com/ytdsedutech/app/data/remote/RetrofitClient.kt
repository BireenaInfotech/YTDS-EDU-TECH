package com.ytdsedutech.app.data.remote

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {

    private val BASE_URL: String = com.ytdsedutech.app.BuildConfig.BASE_URL

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private var _apiService: ApiService? = null
    val apiService: ApiService
        get() = _apiService ?: throw IllegalStateException("ApiService not initialized. Call init(context) first.")

    fun init(context: Context) {
        if (_apiService == null) {
            val okHttpClient = OkHttpClient.Builder()
                .addInterceptor(loggingInterceptor)
                .addInterceptor { chain ->
                    val originalRequest = chain.request()

                    // Note: AuthRepository manages the token in DataStore,
                    // this client does not hold the token in memory to avoid stale data.
                    // The Repository fetches the latest token when needed, or we use an Authenticator/Interceptor
                    // that queries the DataStore synchronously/asynchronously.

                    chain.proceed(originalRequest)
                }
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()

            _apiService = Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(ApiService::class.java)
        }
    }

    private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("user_prefs")

    fun getPrefsDataStore(context: Context): DataStore<Preferences> {
        return context.dataStore
    }
}
