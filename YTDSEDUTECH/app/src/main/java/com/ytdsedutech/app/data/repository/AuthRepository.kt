package com.ytdsedutech.app.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import retrofit2.Response
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.util.Base64

class AuthRepository(private val apiService: ApiService, private val context: Context) {

    private val TAG = "AuthRepository"
    private val KEY_ALIAS = "ytds_auth_key"
    private val AndroidKeyStore = "AndroidKeyStore"
    private val TRANSFORMATION = "AES/GCM/NoPadding"

    init {
        try {
            val keyStore = KeyStore.getInstance(AndroidKeyStore)
            keyStore.load(null)
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                val keyGenerator = KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, AndroidKeyStore)
                keyGenerator.init(
                    android.security.keystore.KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                    )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
                )
                keyGenerator.generateKey()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Keystore: ${e.message}")
        }
    }

    private fun getSecretKey(): javax.crypto.SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(AndroidKeyStore)
            keyStore.load(null)
            (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get secret key: ${e.message}")
            null
        }
    }

    private fun encrypt(data: String): String {
        return try {
            val secretKey = getSecretKey() ?: return data
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val encryptedData = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encryptedData.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encryptedData, 0, combined, iv.size, encryptedData.size)
            Base64.encodeToString(combined, Base64.DEFAULT)
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failed: ${e.message}")
            data
        }
    }

    private fun decrypt(encryptedDataWithIv: String): String {
        return try {
            val secretKey = getSecretKey() ?: return encryptedDataWithIv
            val combined = Base64.decode(encryptedDataWithIv, Base64.DEFAULT)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = ByteArray(12)
            System.arraycopy(combined, 0, iv, 0, iv.size)
            val encryptedData = ByteArray(combined.size - iv.size)
            System.arraycopy(combined, iv.size, encryptedData, 0, encryptedData.size)
            val spec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            String(cipher.doFinal(encryptedData), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed: ${e.message}")
            encryptedDataWithIv
        }
    }

    // DataStore keys for tokens and profile
    private object PreferencesKeys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_FULL_NAME = stringPreferencesKey("user_full_name")
    }

    // Get DataStore instance
    private val dataStore: DataStore<Preferences> = RetrofitClient.getPrefsDataStore(context)

    // --- Registration ---
    suspend fun register(request: RegisterRequest): Response<AuthResponse> {
        return apiService.register(request)
    }

    suspend fun verifyOTP(request: VerifyOTPRequest): Response<AuthResponse> {
        val response = apiService.verifyOTP(request)
        if (response.isSuccessful && response.body()?.success == true) {
            saveSession(response.body()!!)
        }
        return response
    }

    // --- Login ---
    suspend fun sendLoginOTP(request: SendLoginOTPRequest): Response<AuthResponse> {
        return apiService.sendLoginOTP(request)
    }

    suspend fun resendOTP(request: SendLoginOTPRequest): Response<AuthResponse> {
        return apiService.resendOTP(request)
    }

    suspend fun verifyLoginOTP(request: VerifyLoginOTPRequest): Response<AuthResponse> {
        val response = apiService.verifyLoginOTP(request)
        if (response.isSuccessful && response.body()?.success == true) {
            saveSession(response.body()!!)
        }
        return response
    }

    // --- Session Management ---
    private suspend fun saveSession(authResponse: AuthResponse) {
        if (authResponse.session != null && authResponse.profile != null) {
            dataStore.edit { preferences ->
                preferences[PreferencesKeys.ACCESS_TOKEN] = encrypt(authResponse.session.access_token)
                preferences[PreferencesKeys.REFRESH_TOKEN] = encrypt(authResponse.session.refresh_token)
                preferences[PreferencesKeys.USER_ID] = authResponse.profile.id
                preferences[PreferencesKeys.USER_EMAIL] = authResponse.profile.email
                preferences[PreferencesKeys.USER_FULL_NAME] = authResponse.profile.full_name
            }
            Log.d(TAG, "Session saved successfully.")
        } else {
            Log.e(TAG, "Failed to save session: Missing session or profile data.")
        }
    }

    fun getAccessToken(): Flow<String?> {
        return dataStore.data.map { preferences ->
            preferences[PreferencesKeys.ACCESS_TOKEN]
        }
    }

    fun getUserId(): Flow<String?> {
        return dataStore.data.map { preferences ->
            preferences[PreferencesKeys.USER_ID]
        }
    }

    fun getUserEmail(): Flow<String?> {
        return dataStore.data.map { preferences ->
            preferences[PreferencesKeys.USER_EMAIL]
        }
    }

    fun getUserFullName(): Flow<String?> {
        return dataStore.data.map { preferences ->
            preferences[PreferencesKeys.USER_FULL_NAME]
        }
    }

    suspend fun clearSession() {
        dataStore.edit { preferences ->
            preferences.clear()
        }
        Log.d(TAG, "Session cleared.")
    }

    // --- Profile Fetching ---
    suspend fun getProfile(): Response<AuthResponse> {
        val tokenFlow = getAccessToken()
        val token = tokenFlow.first() ?: ""
        val bearerToken = if (token.startsWith("Bearer ")) token else "Bearer $token"
        return apiService.getProfile(bearerToken)
    }
}
