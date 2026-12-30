package com.ytdsedutech.app

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytdsedutech.app.ui.viewmodel.AuthViewModel
import kotlinx.coroutines.delay

@Composable
internal fun SplashScreen() {
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(700)) }
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF091332), Color(0xFF223DB3)))
        ).safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.graphicsLayer {
                alpha = entrance.value
                scaleX = .85f + .15f * entrance.value
                scaleY = scaleX
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AppLogo(90.dp)
            Text(stringResource(R.string.app_name), color = Color.White,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun AuthLayout(onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_profile_back), stringResource(R.string.settings_back),
                        tint = colors.onBackground)
                }
            }
            content()
        }
    }
}

@Composable
private fun AuthHeading(@StringRes title: Int, @StringRes subtitle: Int, illustration: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.headlineMedium,
                color = colors.onBackground, fontWeight = FontWeight.ExtraBold)
            Text(stringResource(subtitle), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
        }
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFFDFE7FF)) {
            StudyArt(illustration, Modifier.size(90.dp).padding(6.dp))
        }
    }
}

@Composable
internal fun WelcomeScreen(onLogin: () -> Unit, onRegister: () -> Unit) {
    AuthLayout {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppLogo(42.dp)
            Text(stringResource(R.string.app_name), color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        StudyBanner("English", stringResource(R.string.welcome_headline))
        Text(stringResource(R.string.learning_tagline), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge)
        PremiumButton(stringResource(R.string.auth_login), onLogin)
        OutlinedButton(onClick = onRegister, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = RoundedCornerShape(15.dp)) {
            Text(stringResource(R.string.auth_create_account))
        }
    }
}

private fun isEmail(value: String) = android.util.Patterns.EMAIL_ADDRESS.matcher(value.trim()).matches()

@Composable
private fun AuthError(message: String?) {
    if (!message.isNullOrBlank()) Text(message, Modifier.padding(top = 8.dp),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

/** The code step shared by login and registration: the OTP always goes to the email address. */
@Composable
private fun ColumnScope.OtpStep(email: String, loading: Boolean, onVerify: (String) -> Unit,
    onResend: () -> Unit, onChangeEmail: () -> Unit) {
    var otp by rememberSaveable { mutableStateOf("") }
    var wait by rememberSaveable { mutableIntStateOf(60) }
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            wait--
        }
    }
    Text(stringResource(R.string.auth_otp_sent, email.trim()), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    PremiumField(otp, { otp = it.filter(Char::isDigit).take(10) }, stringResource(R.string.auth_otp_hint),
        keyboardType = KeyboardType.Number)
    Spacer(Modifier.height(12.dp))
    PremiumButton(stringResource(R.string.register_verify_otp), { onVerify(otp) }, otp.length >= 6 && !loading)
    TextButton(onClick = { wait = 60; onResend() }, enabled = wait == 0 && !loading, modifier = Modifier.fillMaxWidth()) {
        Text(if (wait > 0) stringResource(R.string.auth_resend_wait, wait) else stringResource(R.string.auth_resend))
    }
    TextButton(onClick = onChangeEmail, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.auth_change_email))
    }
}

/** Email OTP login. [onLogin] runs only after the backend accepted the code. */
@Composable
internal fun LoginScreen(auth: AuthViewModel, onLogin: () -> Unit, onRegister: () -> Unit, onBack: () -> Unit) {
    val loading by auth.loginLoading.collectAsStateWithLifecycle()
    val error by auth.loginError.collectAsStateWithLifecycle()
    val otpSent by auth.loginOtpSent.collectAsStateWithLifecycle()
    val success by auth.loginSuccess.collectAsStateWithLifecycle()
    var email by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(success) { if (success) onLogin() }

    AuthLayout(onBack) {
        AuthHeading(R.string.login_welcome, R.string.login_subtitle, 8)
        PremiumAuthCard {
            if (otpSent) {
                OtpStep(email, loading, { auth.verifyLoginOTP(email, it) }, { auth.sendLoginOTP(email) }, auth::resetForms)
            } else {
                PremiumField(email, { email = it }, stringResource(R.string.field_email), keyboardType = KeyboardType.Email)
                Spacer(Modifier.height(12.dp))
                PremiumButton(stringResource(R.string.register_send_otp), { auth.sendLoginOTP(email) }, isEmail(email) && !loading)
            }
            AuthError(error)
            TextButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.login_register_prompt))
            }
        }
    }
}

/** Registration: details first, then the email OTP that creates the account. */
@Composable
internal fun RegisterScreen(auth: AuthViewModel, onRegister: () -> Unit, onLogin: () -> Unit, onBack: () -> Unit) {
    val sending by auth.registrationLoading.collectAsStateWithLifecycle()
    val resending by auth.resendLoading.collectAsStateWithLifecycle()
    val error by auth.registrationError.collectAsStateWithLifecycle()
    val otpSent by auth.otpSent.collectAsStateWithLifecycle()
    val success by auth.registrationSuccess.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var district by rememberSaveable { mutableStateOf("") }
    var state by rememberSaveable { mutableStateOf("") }
    // Passwords are not written to saved state.
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    LaunchedEffect(success) { if (success) onRegister() }

    AuthLayout(onBack) {
        AuthHeading(R.string.welcome_create_account, R.string.register_subtitle, 14)
        PremiumAuthCard {
            Text(stringResource(if (otpSent) R.string.register_email_verification else R.string.profile_personal_details),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (otpSent) {
                OtpStep(email, sending || resending, { auth.verifyOTP(email, it) }, { auth.resendOTP(email) }, auth::resetForms)
            } else Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                PremiumField(name, { name = it }, stringResource(R.string.field_full_name))
                PremiumField(mobile, { mobile = it.filter(Char::isDigit).take(10) },
                    stringResource(R.string.field_mobile), keyboardType = KeyboardType.Phone)
                PremiumField(email, { email = it }, stringResource(R.string.field_email), keyboardType = KeyboardType.Email)
                PremiumField(district, { district = it }, stringResource(R.string.field_district))
                PremiumField(state, { state = it }, stringResource(R.string.field_state))
                val passwordOk = password.length >= 8 && password.toByteArray().size <= 72 // server limits
                PremiumField(password, { password = it }, stringResource(R.string.auth_password),
                    password = true, isError = password.isNotEmpty() && !passwordOk)
                Text(stringResource(R.string.auth_password_rule), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val mismatch = confirm.isNotEmpty() && password != confirm
                PremiumField(confirm, { confirm = it }, stringResource(R.string.register_confirm_password),
                    password = true, isError = mismatch)
                if (mismatch) Text(stringResource(R.string.register_password_mismatch),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                PremiumButton(
                    stringResource(R.string.register_send_otp),
                    { auth.register(name, mobile, email, district, state, password, confirm) },
                    name.isNotBlank() && mobile.length == 10 && isEmail(email) && district.isNotBlank() &&
                        state.isNotBlank() && passwordOk && password == confirm && !sending
                )
            }
            AuthError(error)
            TextButton(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.register_login_prompt))
            }
        }
    }
}
