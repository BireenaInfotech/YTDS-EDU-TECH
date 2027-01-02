package com.ytdsedutech.app.data.remote

import com.ytdsedutech.app.domain.model.*
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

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

    // --- Exam Test -> Practice Test (needs the student's token) ---

    @GET("api/exam-test/tests")
    suspend fun getExamTests(
        @Header("Authorization") token: String,
        @Query("section") section: String
    ): Response<List<ExamTestSummary>>

    @POST("api/exam-test/tests/{testId}/attempts")
    suspend fun startExamAttempt(
        @Header("Authorization") token: String,
        @Path("testId") testId: String,
        @Query("lang") lang: String
    ): Response<ExamAttempt>

    @POST("api/exam-test/attempts/{attemptId}/submit")
    suspend fun submitExamAttempt(
        @Header("Authorization") token: String,
        @Path("attemptId") attemptId: String,
        @Query("lang") lang: String,
        @Body request: SubmitAnswersRequest
    ): Response<ExamResult>

    // --- Downloads: study files saved on the phone ---

    /** Every file the student may download. */
    @GET("api/downloads/materials")
    suspend fun getDownloadableFiles(@Header("Authorization") token: String): Response<List<DownloadItem>>

    /** Streamed: the caller must read the body off the main thread and close it. */
    @Streaming
    @GET("api/downloads/materials/{materialId}/file")
    suspend fun downloadFile(
        @Header("Authorization") token: String,
        @Path("materialId") materialId: String
    ): Response<okhttp3.ResponseBody>

    @GET("api/downloads/history")
    suspend fun getDownloadHistory(@Header("Authorization") token: String): Response<List<DownloadRecord>>

    // --- Help & Support, Notifications ---

    @POST("api/support/messages")
    suspend fun sendSupportMessage(
        @Header("Authorization") token: String,
        @Body request: SupportMessageRequest
    ): Response<SupportMessage>

    @GET("api/support/messages")
    suspend fun getSupportMessages(@Header("Authorization") token: String): Response<List<SupportMessage>>

    @GET("api/notifications")
    suspend fun getNotifications(@Header("Authorization") token: String): Response<List<AppNotification>>

    // --- Book Test -> Practice Test (AI questions generated from a book) ---

    @GET("api/exam-test/progress")
    suspend fun getExamProgress(
        @Header("Authorization") token: String,
        @Query("section") section: String
    ): Response<StudentProgress>

    @GET("api/book-test/progress")
    suspend fun getBookProgress(
        @Header("Authorization") token: String,
        @Query("section") section: String
    ): Response<StudentProgress>

    @GET("api/book-test/books")
    suspend fun getBooks(
        @Header("Authorization") token: String,
        @Query("section") section: String
    ): Response<List<ExamTestSummary>>

    /** Book cover as a JPEG; 404 if the book has none. */
    @GET("api/book-test/books/{bookId}/cover")
    suspend fun getBookCover(
        @Header("Authorization") token: String,
        @Path("bookId") bookId: String
    ): Response<okhttp3.ResponseBody>

    /** The original PDF or text of a Current Affairs item. */
    @GET("api/book-test/books/{bookId}/file")
    suspend fun getBookFile(
        @Header("Authorization") token: String,
        @Path("bookId") bookId: String
    ): Response<okhttp3.ResponseBody>

    /** Can take up to a minute when the AI has to write new questions. */
    @POST("api/book-test/books/{bookId}/attempts")
    suspend fun startBookAttempt(
        @Header("Authorization") token: String,
        @Path("bookId") bookId: String,
        @Query("lang") lang: String
    ): Response<ExamAttempt>

    @POST("api/book-test/attempts/{attemptId}/submit")
    suspend fun submitBookAttempt(
        @Header("Authorization") token: String,
        @Path("attemptId") attemptId: String,
        @Query("lang") lang: String,
        @Body request: SubmitAnswersRequest
    ): Response<ExamResult>
}
