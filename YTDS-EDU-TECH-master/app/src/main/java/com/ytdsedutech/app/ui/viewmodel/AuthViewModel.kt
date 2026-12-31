package com.ytdsedutech.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Holds auth UI state. It takes no Context: the repository is built with the
 * application context, so the ViewModel never keeps a destroyed Activity alive.
 */
class AuthViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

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

    private val _profile = MutableStateFlow<Profile?>(null)
    val profile: StateFlow<Profile?> = _profile.asStateFlow()

    // --- Profile editing ---
    private val _profileSaving = MutableStateFlow(false)
    val profileSaving: StateFlow<Boolean> = _profileSaving.asStateFlow()

    private val _profileError = MutableStateFlow<String?>(null)
    val profileError: StateFlow<String?> = _profileError.asStateFlow()

    init {
        viewModelScope.launch { authRepository.getAccessToken().collect { _accessToken.value = it } }
        viewModelScope.launch { authRepository.getUserId().collect { _userId.value = it } }
        viewModelScope.launch { authRepository.getUserEmail().collect { _userEmail.value = it } }
        viewModelScope.launch { authRepository.getUserFullName().collect { _userFullName.value = it } }
    }

    /**
     * Called from the splash screen. Checks the stored session with the backend
     * (refreshing an expired token). Returns true if the student is logged in.
     * When the server cannot be reached, the cached session is kept.
     */
    suspend fun restoreSession(): Boolean {
        if (!authRepository.hasStoredSession()) return false
        return when (val result = authRepository.getProfile()) {
            is ApiResult.Success -> {
                _profile.value = result.data.profile
                true
            }
            is ApiResult.Error -> {
                // Only a rejected session logs the student out, not a server problem.
                val rejected = result.code == 401 || result.code == 403 || result.code == 404
                if (rejected) authRepository.clearSession()
                !rejected
            }
        }
    }

    /**
     * [restoreSession] without holding up the splash screen on a slow network.
     * The check itself is not cancelled: it may be saving a refreshed token.
     */
    suspend fun startSession(): Boolean {
        if (!authRepository.hasStoredSession()) return false
        val check = viewModelScope.async { restoreSession() }
        return withTimeoutOrNull(5_000) { check.await() } ?: true
    }

    fun loadProfile() {
        viewModelScope.launch {
            val result = authRepository.getProfile()
            if (result is ApiResult.Success) _profile.value = result.data.profile
        }
    }

    /** Save profile changes on the server; [onSaved] runs only if the server accepted them. */
    fun updateProfile(
        fullName: String,
        mobileNumber: String,
        district: String,
        state: String,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            _profileSaving.value = true
            _profileError.value = null
            val result = authRepository.updateProfile(
                UpdateProfileRequest(
                    full_name = fullName.trim(),
                    mobile_number = mobileNumber.trim(),
                    district = district.trim(),
                    state = state.trim()
                )
            )
            _profileSaving.value = false
            when (result) {
                is ApiResult.Success -> {
                    _profile.value = result.data.profile
                    onSaved()
                }
                is ApiResult.Error -> _profileError.value = result.message
            }
        }
    }

    fun clearProfileError() {
        _profileError.value = null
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

            val result = authRepository.register(
                RegisterRequest(
                    full_name = fullName.trim(),
                    mobile_number = mobileNumber.trim(),
                    email = normalizeEmail(email),
                    district = district.trim(),
                    state = state.trim(),
                    password = password,
                    confirm_password = confirmPassword
                )
            )
            _registrationLoading.value = false

            when (result) {
                is ApiResult.Success -> _otpSent.value = true
                is ApiResult.Error -> _registrationError.value = result.message
            }
        }
    }

    fun verifyOTP(email: String, otp: String) {
        viewModelScope.launch {
            _registrationLoading.value = true
            _registrationError.value = null

            val result = authRepository.verifyOTP(VerifyOTPRequest(normalizeEmail(email), otp.trim()))
            _registrationLoading.value = false

            when (result) {
                is ApiResult.Success -> {
                    _profile.value = result.data.profile
                    _otpSent.value = false
                    _registrationSuccess.value = true
                }
                is ApiResult.Error -> _registrationError.value = result.message
            }
        }
    }

    fun resendOTP(email: String) {
        viewModelScope.launch {
            _resendLoading.value = true
            _resendSuccess.value = false
            _registrationError.value = null
            _loginError.value = null

            val result = authRepository.resendOTP(SendLoginOTPRequest(normalizeEmail(email)))
            _resendLoading.value = false

            when (result) {
                is ApiResult.Success -> _resendSuccess.value = true
                is ApiResult.Error -> _registrationError.value = result.message
            }
        }
    }

    // --- Login ---

    fun sendLoginOTP(email: String) {
        viewModelScope.launch {
            _loginLoading.value = true
            _loginError.value = null

            val result = authRepository.sendLoginOTP(SendLoginOTPRequest(normalizeEmail(email)))
            _loginLoading.value = false

            when (result) {
                is ApiResult.Success -> _loginOtpSent.value = true
                is ApiResult.Error -> _loginError.value = result.message
            }
        }
    }

    fun verifyLoginOTP(email: String, otp: String) {
        viewModelScope.launch {
            _loginLoading.value = true
            _loginError.value = null

            val result = authRepository.verifyLoginOTP(VerifyLoginOTPRequest(normalizeEmail(email), otp.trim()))
            _loginLoading.value = false

            when (result) {
                is ApiResult.Success -> {
                    _profile.value = result.data.profile
                    _loginSuccess.value = true
                }
                is ApiResult.Error -> _loginError.value = result.message
            }
        }
    }

    fun logout() {
        // Reset first: the server call can be slow, and a stale loginSuccess
        // would send the student straight back in from the login screen.
        resetForms()
        _profile.value = null
        viewModelScope.launch { authRepository.logout() }
    }

    /** Start login or registration from its first step (also used by "Change email"). */
    fun resetForms() {
        _loginSuccess.value = false
        _loginOtpSent.value = false
        _loginError.value = null
        _registrationSuccess.value = false
        _otpSent.value = false
        _registrationError.value = null
        _resendSuccess.value = false
    }

    private fun normalizeEmail(email: String) = email.trim().lowercase()
}
