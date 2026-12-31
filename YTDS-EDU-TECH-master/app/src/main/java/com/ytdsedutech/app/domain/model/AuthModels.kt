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

data class UpdateProfileRequest(
    val full_name: String? = null,
    val mobile_number: String? = null,
    val district: String? = null,
    val state: String? = null
)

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

/**
 * Represents a standard FastAPI error response.
 * Can be a simple string detail or a list of validation errors.
 */
data class ErrorResponse(
    val detail: Any? = null
)

/** Helper to extract message from detail field */
fun ErrorResponse.getErrorMessage(): String {
    return when (val d = detail) {
        is String -> d
        is List<*> -> d.firstOrNull()?.toString() ?: "Validation error"
        else -> "An unknown error occurred"
    }
}
