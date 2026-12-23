package com.ytdsedutech.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AuthViewModel(
    private val authRepository: AuthRepository,
    private val context: Context
) : ViewModel() {

    private val TAG = "AuthViewModel"

    // --- Registration States ---
    private val _registrationLoading = MutableStateFlow(false)
    val registrationLoading: StateFlow<Boolean> = _registrationLoading.asStateFlow()

    private val _registrationError = MutableStateFlow<String?>(null)
    val registrationError: StateFlow<String?> = _registrationError.asStateFlow()

    private val _registrationSuccess = MutableStateFlow(false)
    val registrationSuccess: StateFlow<Boolean> = _registrationSuccess.asStateFlow()

    private val _otpSent = MutableStateFlow(false)
    val otpSent: StateFlow<Boolean> = _otpSent.asStateFlow()

    private val _resendLoading = MutableStateFlow(false)
    val resendLoading: StateFlow<Boolean> = _resendLoading.asStateFlow()

    private val _resendSuccess = MutableStateFlow(false)
    val resendSuccess: StateFlow<Boolean> = _resendSuccess.asStateFlow()

    // --- Login States ---
    private val _loginLoading = MutableStateFlow(false)
    val loginLoading: StateFlow<Boolean> = _loginLoading.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _loginSuccess = MutableStateFlow(false)
    val loginSuccess: StateFlow<Boolean> = _loginSuccess.asStateFlow()

    private val _loginOtpSent = MutableStateFlow(false)
    val loginOtpSent: StateFlow<Boolean> = _loginOtpSent.asStateFlow()

    // --- Session ---
    private val _accessToken = MutableStateFlow<String?>(null)
    val accessToken: StateFlow<String?> = _accessToken.asStateFlow()

    private val _userId = MutableStateFlow<String?>(null)
    val userId: StateFlow<String?> = _userId.asStateFlow()

    private val _userEmail = MutableStateFlow<String?>(null)
    val userEmail: StateFlow<String?> = _userEmail.asStateFlow()

    private val _userFullName = MutableStateFlow<String?>(null)
    val userFullName: StateFlow<String?> = _userFullName.asStateFlow()

    init {
        viewModelScope.launch {
            authRepository.getAccessToken().collect { _accessToken.value = it }
        }
        viewModelScope.launch {
            authRepository.getUserId().collect { _userId.value = it }
        }
        viewModelScope.launch {
            authRepository.getUserEmail().collect { _userEmail.value = it }
        }
        viewModelScope.launch {
            authRepository.getUserFullName().collect { _userFullName.value = it }
        }
    }

    // --- Registration ---

    fun register(
        fullName: String,
        mobileNumber: String,
        email: String,
        district: String,
        state: String,
        password: String,
        confirmPassword: String
    ) {
        viewModelScope.launch {
            _registrationLoading.value = true
            _registrationError.value = null

            val response = authRepository.register(
                RegisterRequest(
                    full_name = fullName,
                    mobile_number = mobileNumber,
                    email = email,
                    district = district,
                    state = state,
                    password = password,
                    confirm_password = confirmPassword
                )
            )

            _registrationLoading.value = false

            if (response.isSuccessful) {
                val body = response.body()
                if (body?.success == true) {
                    _otpSent.value = true
                } else {
                    _registrationError.value = body?.message ?: "Registration failed."
                }
            } else {
                val errorBody = response.errorBody()?.string()
                _registrationError.value = errorBody ?: "Registration failed: ${response.code()}"
            }
        }
    }

    fun verifyOTP(email: String, otp: String) {
        viewModelScope.launch {
            _registrationLoading.value = true
            _registrationError.value = null

            val response = authRepository.verifyOTP(VerifyOTPRequest(email, otp))

            _registrationLoading.value = false

            if (response.isSuccessful) {
                val body = response.body()
                if (body?.success == true) {
                    _registrationSuccess.value = true
                    _otpSent.value = false
                    if (body.session != null) {
                        _accessToken.value = body.session.access_token
                    }
                } else {
                    _registrationError.value = body?.message ?: "Verification failed."
                }
            } else {
                val errorBody = response.errorBody()?.string()
                _registrationError.value = errorBody ?: "Verification failed: ${response.code()}"
            }
        }
    }

    fun resendOTP(email: String) {
        viewModelScope.launch {
            _resendLoading.value = true
            _resendSuccess.value = false
            _registrationError.value = null
            _loginError.value = null

            val response = authRepository.resendOTP(SendLoginOTPRequest(email))

            _resendLoading.value = false

            if (response.isSuccessful) {
                val body = response.body()
                if (body?.success == true) {
                    _resendSuccess.value = true
                } else {
                    _registrationError.value = body?.message ?: "Failed to resend OTP."
                }
            } else {
                val errorBody = response.errorBody()?.string()
                _registrationError.value = errorBody ?: "Resend OTP failed: ${response.code()}"
            }
        }
    }

    // --- Login ---

    fun sendLoginOTP(email: String) {
        viewModelScope.launch {
            _loginLoading.value = true
            _loginError.value = null

            val response = authRepository.sendLoginOTP(SendLoginOTPRequest(email))

            _loginLoading.value = false

            if (response.isSuccessful) {
                val body = response.body()
                if (body?.success == true) {
                    _loginOtpSent.value = true
                } else {
                    _loginError.value = body?.message ?: "Failed to send login OTP."
                }
            } else {
                val errorBody = response.errorBody()?.string()
                _loginError.value = errorBody ?: "Login OTP failed: ${response.code()}"
            }
        }
    }

    fun verifyLoginOTP(email: String, otp: String) {
        viewModelScope.launch {
            _loginLoading.value = true
            _loginError.value = null

            val response = authRepository.verifyLoginOTP(VerifyLoginOTPRequest(email, otp))

            _loginLoading.value = false

            if (response.isSuccessful) {
                val body = response.body()
                if (body?.success == true) {
                    _loginSuccess.value = true
                    _accessToken.value = body.session?.access_token
                } else {
                    _loginError.value = body?.message ?: "Login verification failed."
                }
            } else {
                val errorBody = response.errorBody()?.string()
                _loginError.value = errorBody ?: "Login verification failed: ${response.code()}"
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            authRepository.clearSession()
            _loginSuccess.value = false
            _accessToken.value = null
            _loginOtpSent.value = false
            _registrationSuccess.value = false
            _otpSent.value = false
        }
    }
}
