package com.ytdsedutech.app.domain.model

data class RegisterRequest(
    val full_name: String,
    val mobile_number: String,
    val email: String,
    val district: String,
    val state: String,
    val password: String,
    val confirm_password: String
)

data class VerifyOTPRequest(
    val email: String,
    val otp: String
)

data class SendLoginOTPRequest(
    val email: String
)

data class VerifyLoginOTPRequest(
    val email: String,
    val otp: String
)

data class RefreshTokenRequest(
    val refresh_token: String
)

/** Only non-null fields are sent (Gson skips nulls). Email cannot be changed. */
data class UpdateProfileRequest(
    val full_name: String? = null,
    val mobile_number: String? = null,
    val district: String? = null,
    val state: String? = null
)

/**
 * One response shape for every auth endpoint. After a successful OTP
 * verification the backend always fills [session], [profile] and [user].
 */
data class AuthResponse(
    val success: Boolean,
    val message: String? = null,
    val profile_complete: Boolean? = null,
    val session: Session? = null,
    val profile: Profile? = null,
    val user: User? = null
)

data class Session(
    val access_token: String,
    val refresh_token: String,
    val expires_in: Int
)

data class Profile(
    val id: String,
    val full_name: String,
    val email: String,
    val mobile_number: String? = null,
    val district: String? = null,
    val state: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)

data class User(
    val id: String,
    val email: String
)

/** Result of an API call: either the body, or a message that can be shown to the user. */
sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()

    /** [code] is the HTTP status, or null when the server could not be reached. */
    data class Error(val message: String, val code: Int? = null) : ApiResult<Nothing>()
}
