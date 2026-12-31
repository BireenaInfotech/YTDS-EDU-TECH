
package com.ytdsedutech.app.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.JsonParser
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Talks to the FastAPI backend and manages the user session.
 *
 * Tokens are AES-GCM encrypted using Android Keystore before
 * being stored in DataStore.
 */
class AuthRepository(
    private val apiService: ApiService,
    context: Context
) {

    private val dataStore: DataStore<Preferences> =
        RetrofitClient.getPrefsDataStore(context)

    private val refreshMutex = Mutex()

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_FULL_NAME = stringPreferencesKey("user_full_name")
    }

    // ---------------------------------------------------------
    // Registration
    // ---------------------------------------------------------

    suspend fun register(
        request: RegisterRequest
    ): ApiResult<AuthResponse> =
        call { apiService.register(request) }

    suspend fun verifyOTP(
        request: VerifyOTPRequest
    ): ApiResult<AuthResponse> =
        call { apiService.verifyOTP(request) }.alsoSaveSession()

    suspend fun resendOTP(
        request: SendLoginOTPRequest
    ): ApiResult<AuthResponse> =
        call { apiService.resendOTP(request) }

    // ---------------------------------------------------------
    // Login
    // ---------------------------------------------------------

    suspend fun sendLoginOTP(
        request: SendLoginOTPRequest
    ): ApiResult<AuthResponse> =
        call { apiService.sendLoginOTP(request) }

    suspend fun verifyLoginOTP(
        request: VerifyLoginOTPRequest
    ): ApiResult<AuthResponse> =
        call { apiService.verifyLoginOTP(request) }.alsoSaveSession()

    // ---------------------------------------------------------
    // Profile
    // ---------------------------------------------------------

    suspend fun getProfile(): ApiResult<AuthResponse> =
        authorized { bearer ->
            apiService.getProfile(bearer)
        }.alsoSaveProfile()

    suspend fun updateProfile(
        request: UpdateProfileRequest
    ): ApiResult<AuthResponse> =
        authorized { bearer ->
            apiService.updateProfile(bearer, request)
        }.alsoSaveProfile()

    /**
     * Clear the local session first, then ask the server
     * to revoke the session (best effort).
     */
    suspend fun logout() {
        val token = getAccessToken().first()

        clearSession()

        if (token != null) {
            call { apiService.logout("Bearer $token") }
        }
    }

    // ---------------------------------------------------------
    // Authorized API requests
    // ---------------------------------------------------------

    /**
     * Handles AuthResponse endpoints requiring authentication.
     * Refreshes the token once if the server returns HTTP 401.
     */
    private suspend fun authorized(
        block: suspend (bearer: String) -> Response<AuthResponse>
    ): ApiResult<AuthResponse> {

        val token = getAccessToken().first()
            ?: return ApiResult.Error("Please login again.", 401)

        val first = call {
            block("Bearer $token")
        }

        if (first is ApiResult.Error &&
            first.code == 401 &&
            refreshSession()
        ) {
            val newToken = getAccessToken().first()
                ?: return first

            return call {
                block("Bearer $newToken")
            }
        }

        return first
    }

    /**
     * Generic authenticated API request.
     *
     * Automatically refreshes an expired access token
     * and retries the original request once.
     */
    suspend fun <T> withAuth(
        block: suspend (bearer: String) -> Response<T>
    ): ApiResult<T> {

        val token = getAccessToken().first()
            ?: return ApiResult.Error("Please login again.", 401)

        val first = callPlain {
            block("Bearer $token")
        }

        if (first is ApiResult.Error &&
            first.code == 401 &&
            refreshSession()
        ) {
            val newToken = getAccessToken().first()
                ?: return first

            return callPlain {
                block("Bearer $newToken")
            }
        }

        if (first is ApiResult.Error && first.code == 401) {
            return ApiResult.Error(
                "Your session has expired. Please login again.",
                401
            )
        }

        return first
    }

    // ---------------------------------------------------------
    // PDF APIs
    // ---------------------------------------------------------

    /**
     * Fetch free PDFs using authenticated requests.
     * Automatically refreshes the access token on HTTP 401.
     */
    suspend fun getFreePdfs(): ApiResult<FreePdfListResponse> {
        return withAuth { bearer ->
            apiService.getFreePdfs(bearer)
        }
    }

    /**
     * Fetch paid PDFs using authenticated requests.
     * Automatically refreshes the access token on HTTP 401.
     */
    suspend fun getPaidPdfs(): ApiResult<PaidPdfListResponse> {
        return withAuth { bearer ->
            apiService.getPaidPdfs(bearer)
        }
    }

    // ---------------------------------------------------------
    // Session management
    // ---------------------------------------------------------

    suspend fun hasStoredSession(): Boolean =
        !getAccessToken().first().isNullOrEmpty()

    /**
     * Exchanges the refresh token for a new session.
     * Clears the session if the refresh token is rejected.
     */
    suspend fun refreshSession(): Boolean {

        return refreshMutex.withLock {

            val refreshToken =
                readDecrypted(Keys.REFRESH_TOKEN) ?: return false

            when (
                val result = call {
                    apiService.refreshToken(
                        RefreshTokenRequest(refreshToken)
                    )
                }
            ) {

                is ApiResult.Success -> {

                    val session = result.data.session
                        ?: return false

                    saveTokens(session)
                    true
                }

                is ApiResult.Error -> {

                    if (result.code == 401) {
                        clearSession()
                    }

                    false
                }
            }
        }
    }

    // ---------------------------------------------------------
    // Session storage
    // ---------------------------------------------------------

    fun getAccessToken(): Flow<String?> =
        dataStore.data.map { prefs ->
            prefs[Keys.ACCESS_TOKEN]?.let { decrypt(it) }
        }

    fun getUserId(): Flow<String?> =
        dataStore.data.map { it[Keys.USER_ID] }

    fun getUserEmail(): Flow<String?> =
        dataStore.data.map { it[Keys.USER_EMAIL] }

    fun getUserFullName(): Flow<String?> =
        dataStore.data.map { it[Keys.USER_FULL_NAME] }

    suspend fun clearSession() {
        dataStore.edit {
            it.clear()
        }

        Log.d(TAG, "Session cleared.")
    }

    private suspend fun readDecrypted(
        key: Preferences.Key<String>
    ): String? =
        dataStore.data.first()[key]?.let { decrypt(it) }

    private suspend fun saveTokens(session: Session) {

        val access = encrypt(session.access_token)
        val refresh = encrypt(session.refresh_token)

        if (access == null || refresh == null) {
            Log.e(TAG, "Could not encrypt session; not persisting it.")
            return
        }

        dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = access
            prefs[Keys.REFRESH_TOKEN] = refresh
        }
    }

    private suspend fun ApiResult<AuthResponse>.alsoSaveSession():
            ApiResult<AuthResponse> {

        if (this !is ApiResult.Success) return this

        val session = data.session
            ?: return ApiResult.Error(
                "Login failed: the server did not return a session."
            )

        val userId = data.profile?.id ?: data.user?.id
        val email = data.profile?.email ?: data.user?.email

        saveTokens(session)

        dataStore.edit { prefs ->

            userId?.let {
                prefs[Keys.USER_ID] = it
            }

            email?.let {
                prefs[Keys.USER_EMAIL] = it
            }

            data.profile?.full_name?.let {
                prefs[Keys.USER_FULL_NAME] = it
            }
        }

        return this
    }

    private suspend fun ApiResult<AuthResponse>.alsoSaveProfile():
            ApiResult<AuthResponse> {

        val profile =
            (this as? ApiResult.Success)?.data?.profile ?: return this

        dataStore.edit { prefs ->
            prefs[Keys.USER_ID] = profile.id
            prefs[Keys.USER_EMAIL] = profile.email
            prefs[Keys.USER_FULL_NAME] = profile.full_name
        }

        return this
    }

    // ---------------------------------------------------------
    // Networking helpers
    // ---------------------------------------------------------

    private suspend fun call(
        block: suspend () -> Response<AuthResponse>
    ): ApiResult<AuthResponse> {

        return try {

            val response = block()
            val body = response.body()

            when {

                response.isSuccessful &&
                        body != null &&
                        body.success ->
                    ApiResult.Success(body)

                response.isSuccessful ->
                    ApiResult.Error(
                        body?.message ?: "Request failed.",
                        response.code()
                    )

                else ->
                    ApiResult.Error(
                        errorMessage(response),
                        response.code()
                    )
            }

        } catch (e: CancellationException) {
            throw e

        } catch (e: IOException) {

            Log.w(TAG, "Network error: ${e.message}")

            ApiResult.Error(
                "Cannot reach the server. Check your internet connection and try again."
            )

        } catch (e: Exception) {

            Log.e(TAG, "Unexpected error", e)

            ApiResult.Error(
                "Something went wrong. Please try again."
            )
        }
    }

    /**
     * Networking helper for endpoints returning other response types.
     */
    private suspend fun <T> callPlain(
        block: suspend () -> Response<T>
    ): ApiResult<T> {

        return try {

            val response = block()
            val body = response.body()

            if (response.isSuccessful && body != null) {
                ApiResult.Success(body)
            } else {
                ApiResult.Error(
                    errorMessage(response),
                    response.code()
                )
            }

        } catch (e: CancellationException) {
            throw e

        } catch (e: IOException) {

            Log.w(TAG, "Network error: ${e.message}")

            ApiResult.Error(
                "Cannot reach the server. Check your internet connection and try again."
            )

        } catch (e: Exception) {

            Log.e(TAG, "Unexpected error", e)

            ApiResult.Error(
                "Something went wrong. Please try again."
            )
        }
    }

    /**
     * Converts FastAPI's {"detail": ...} error body into a readable message.
     */
    private fun errorMessage(response: Response<*>): String {

        val raw = try {
            response.errorBody()?.string()
        } catch (_: Exception) {
            null
        }

        val detail = raw?.let {
            parseDetail(it)
        }

        if (!detail.isNullOrBlank()) {
            return detail
        }

        return when (response.code()) {

            429 ->
                "Too many attempts. Please wait a minute and try again."

            in 500..599 ->
                "Server error. Please try again later."

            else ->
                "Request failed (${response.code()})."
        }
    }

    private fun parseDetail(raw: String): String? = try {

        val detail =
            JsonParser.parseString(raw)
                .asJsonObject
                .get("detail")

        when {

            detail == null || detail.isJsonNull ->
                null

            detail.isJsonPrimitive ->
                detail.asString

            detail.isJsonArray &&
                    detail.asJsonArray.size() > 0 -> {

                val first =
                    detail.asJsonArray[0].asJsonObject

                val field =
                    first.getAsJsonArray("loc")
                        ?.lastOrNull()
                        ?.asString

                val msg =
                    first.get("msg")
                        ?.asString
                        ?.removePrefix("Value error, ")
                        ?: "Invalid input"

                if (field != null && field != "body") {
                    "${field.replace('_', ' ')}: $msg"
                } else {
                    msg
                }
            }

            else -> null
        }

    } catch (_: Exception) {
        null
    }

    // ---------------------------------------------------------
    // Android Keystore encryption
    // ---------------------------------------------------------

    private fun getOrCreateKey(): SecretKey? = try {

        val keyStore =
            KeyStore.getInstance(ANDROID_KEYSTORE).apply {
                load(null)
            }

        (keyStore.getEntry(KEY_ALIAS, null)
                as? KeyStore.SecretKeyEntry)?.secretKey

            ?: KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
            ).run {

                init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or
                                KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(
                            KeyProperties.ENCRYPTION_PADDING_NONE
                        )
                        .build()
                )

                generateKey()
            }

    } catch (e: Exception) {

        Log.e(TAG, "Keystore unavailable: ${e.message}")
        null
    }

    /**
     * Returns null instead of storing plaintext if encryption fails.
     */
    private fun encrypt(plain: String): String? = try {

        val key = getOrCreateKey()
            ?: throw IllegalStateException("no key")

        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }

        val iv = cipher.iv
        val encrypted = cipher.doFinal(
            plain.toByteArray(Charsets.UTF_8)
        )

        Base64.encodeToString(
            iv + encrypted,
            Base64.NO_WRAP
        )

    } catch (e: Exception) {

        Log.e(TAG, "Encryption failed: ${e.message}")
        null
    }

    /**
     * Returns null if decryption fails.
     */
    private fun decrypt(stored: String): String? = try {

        val key = getOrCreateKey()
            ?: throw IllegalStateException("no key")

        val combined = Base64.decode(
            stored,
            Base64.DEFAULT
        )

        val iv = combined.copyOfRange(
            0,
            GCM_IV_LENGTH
        )

        val encrypted = combined.copyOfRange(
            GCM_IV_LENGTH,
            combined.size
        )

        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
        }

        String(
            cipher.doFinal(encrypted),
            Charsets.UTF_8
        )

    } catch (e: Exception) {

        Log.e(TAG, "Decryption failed: ${e.message}")
        null
    }

    private companion object {
        const val TAG = "AuthRepository"
        const val KEY_ALIAS = "ytds_auth_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
    }
}
