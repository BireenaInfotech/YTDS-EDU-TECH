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
import androidx.compose.ui.unit.sp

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

@Composable
internal fun LoginScreen(onLogin: () -> Unit, onRegister: () -> Unit, onForgot: () -> Unit, onBack: () -> Unit) {
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AuthLayout(onBack) {
        AuthHeading(R.string.login_welcome, R.string.login_subtitle, 8)
        PremiumAuthCard {
            PremiumField(identifier, { identifier = it }, stringResource(R.string.login_identifier))
            Spacer(Modifier.height(8.dp))
            PremiumField(password, { password = it }, stringResource(R.string.auth_password), password = true)
            TextButton(onClick = onForgot, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.auth_forgot_password))
            }
            PremiumButton(stringResource(R.string.auth_login), onLogin,
                enabled = identifier.isNotBlank() && password.isNotBlank())
            TextButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.login_register_prompt))
            }
        }
    }
}

@Composable
fun RegisterScreen(
    onRegister: () -> Unit,
    onLogin: () -> Unit,
    onBack: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var district by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }

    var otpSent by remember { mutableStateOf(false) }
    var otpVerified by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }

    AuthLayout(onBack = onBack) {
        AuthHeading(R.string.welcome_create_account, R.string.register_subtitle, 14)
        PremiumAuthCard {
            Text(stringResource(R.string.profile_personal_details),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            PremiumField(name, { name = it }, stringResource(R.string.field_full_name))

            Spacer(Modifier.height(11.dp))

            PremiumField(mobile, {
                val updated = it.filter(Char::isDigit).take(10)
                if (mobile != updated) {
                    otpSent = false
                    otpVerified = false
                    otp = ""
                    message = null
                }
                mobile = updated
            }, stringResource(R.string.field_mobile), keyboardType = KeyboardType.Phone)

            Spacer(Modifier.height(11.dp))

            PremiumField(email, { email = it }, stringResource(R.string.field_email), keyboardType = KeyboardType.Email)

            Spacer(Modifier.height(11.dp))

            PremiumField(district, { district = it }, stringResource(R.string.field_district))

            Spacer(Modifier.height(11.dp))

            PremiumField(state, { state = it }, stringResource(R.string.field_state))

            Spacer(Modifier.height(11.dp))

            PremiumField(password, { password = it }, stringResource(R.string.auth_password), true)

            Spacer(Modifier.height(11.dp))

            val passwordMismatch = confirm.isNotEmpty() && password != confirm
            PremiumField(confirm, { confirm = it }, stringResource(R.string.register_confirm_password),
                password = true, isError = passwordMismatch)
            if (passwordMismatch) {
                Text(stringResource(R.string.register_password_mismatch),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(18.dp))

            Text(
                stringResource(R.string.register_mobile_verification),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Spacer(Modifier.height(8.dp))

            if (!otpSent) {

                PremiumButton(
                    stringResource(R.string.register_send_otp),
                    {
                        otpSent = true
                        message = R.string.register_demo_otp
                    },
                    mobile.length == 10
                )

            } else {

                PremiumField(
                    otp,
                    { otp = it.filter { c -> c.isDigit() }.take(6) },
                    stringResource(R.string.register_otp_hint), keyboardType = KeyboardType.Number
                )

                Spacer(Modifier.height(10.dp))

                PremiumButton(
                    stringResource(
                        if (otpVerified) R.string.register_otp_verified else R.string.register_verify_otp
                    ),
                    {
                        if (otp.length == 6) {
                            otpVerified = true
                            message = R.string.register_mobile_verified
                        } else {
                            message = R.string.register_invalid_otp
                        }
                    },
                    !otpVerified
                )
            }

            message?.let { messageId ->
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(messageId),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(18.dp))

            PremiumButton(
                stringResource(R.string.auth_create_account),
                {
                    message = null

                    if (!android.util.Patterns.EMAIL_ADDRESS
                            .matcher(email).matches()
                    ) {
                        message = R.string.register_invalid_email
                    } else if (password.length < 6) {
                        message = R.string.register_short_password
                    } else if (!otpVerified) {
                        message = R.string.register_verify_mobile
                    } else {
                        onRegister()
                    }
                },
                name.isNotBlank() &&
                        mobile.length == 10 &&
                        email.isNotBlank() &&
                        district.isNotBlank() &&
                        state.isNotBlank() &&
                        password.isNotBlank() &&
                        password == confirm &&
                        otpVerified
            )

            TextButton(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.register_login_prompt), color = MaterialTheme.colorScheme.primary)
            }
        }

    }
}
