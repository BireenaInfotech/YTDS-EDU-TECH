package com.ytdsedutech.app.data.remote

import com.ytdsedutech.app.domain.model.*
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST

/**
 * Paths are relative (no leading "/") so they resolve against BASE_URL even if
 * the backend is later served under a sub-path such as https://host/api/.
 */
interface ApiService {
    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequest): Response<AuthResponse>

    @POST("auth/verify-otp")
    suspend fun verifyOTP(@Body request: VerifyOTPRequest): Response<AuthResponse>

    @POST("auth/send-login-otp")
    suspend fun sendLoginOTP(@Body request: SendLoginOTPRequest): Response<AuthResponse>

    @POST("auth/verify-login-otp")
    suspend fun verifyLoginOTP(@Body request: VerifyLoginOTPRequest): Response<AuthResponse>

    @POST("auth/resend-otp")
    suspend fun resendOTP(@Body request: SendLoginOTPRequest): Response<AuthResponse>

    @POST("auth/refresh-token")
    suspend fun refreshToken(@Body request: RefreshTokenRequest): Response<AuthResponse>

    @GET("auth/profile")
    suspend fun getProfile(@Header("Authorization") token: String): Response<AuthResponse>

    @PATCH("auth/profile")
    suspend fun updateProfile(
        @Header("Authorization") token: String,
        @Body request: UpdateProfileRequest
    ): Response<AuthResponse>

    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") token: String): Response<AuthResponse>
}
