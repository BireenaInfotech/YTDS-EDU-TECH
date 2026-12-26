package com.ytdsedutech.app
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// --------------------------------------------------
// GLOSSY BLUE + PURPLE COLOR PALETTE
// --------------------------------------------------

private val Navy = Color(0xFF07133D)
private val Navy2 = Color(0xFF101B55)

private val RoyalBlue = Color(0xFF287BFF)
private val Purple = Color(0xFF8A3FFC)

private val Cyan = Color(0xFF27D9FF)
private val Teal = Color(0xFF287BFF)
private val Orange = Color(0xFF8A3FFC)
private val Pink = Color(0xFF8A3FFC)

private val LightBlue = Color(0xFFEAF1FF)
private val White = Color.White
private val DarkText = Color(0xFF17264A)
private val Muted = Color(0xFF657493)
private val SoftBlue = Color(0xFFB8CEFF)

private val GlossyGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF00C6FF),
        Color(0xFF287BFF),
        Color(0xFF8A3FFC),
        Color(0xFFB34DFF)
    )
)

private val AppGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF07133D),
        Color(0xFF102B78),
        Color(0xFF32106F),
        Color(0xFF07133D)
    )
)

private val CategoryGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFFF008C),
        Color(0xFFFF009D),
        Color(0xFFFF0066)
    )
)

private val DownloadGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFFB6FF00), // Yellow-Green
        Color(0xFF00C853)  // Green
    ),
    start = Offset(0f, 0f),
    end = Offset(900f, 1600f)
)

private val ProfileBackground = Color(0xFFFF4D0A)

// --------------------------------------------------
// MAIN ACTIVITY
// --------------------------------------------------

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = RoyalBlue,
                    background = Navy,
                    surface = Navy2,
                    onPrimary = White,
                    onBackground = White,
                    onSurface = White
                )
            ) {
                YTDSApp()
            }
        }
    }
}

@Composable
fun AppBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(AppGradient),
        content = content
    )
}

@Composable
fun LoginRegisterBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0A3FA8),
                        Color(0xFF08BDEB),
                        Color(0xFF25D9C3),
                        Color(0xFF57E8B5)
                    ),
                    start = Offset(0f, Float.POSITIVE_INFINITY),
                    end = Offset(Float.POSITIVE_INFINITY, 0f)
                )
            ),
        content = content
    )
}

// --------------------------------------------------
// LOGO
// --------------------------------------------------

@Composable
fun AppLogo(size: androidx.compose.ui.unit.Dp = 78.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(
                GlossyGradient,
                RoundedCornerShape(22.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "Y",
            color = White,
            fontSize = (size.value * 0.55f).sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

// --------------------------------------------------
// APP NAVIGATION
// --------------------------------------------------

@Composable
fun YTDSApp() {

    var page by rememberSaveable { mutableStateOf("Splash") }
    var selectedTab by rememberSaveable { mutableStateOf("Home") }
    var selectedCategory by rememberSaveable { mutableStateOf("") }
    var selectedFeature by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current.applicationContext
    val profilePreferences = remember(context) {
        context.getSharedPreferences("student_profile", android.content.Context.MODE_PRIVATE)
    }
    var studentName by remember(profilePreferences) {
        mutableStateOf(profilePreferences.getString("name", null))
    }
    var studentEmail by remember(profilePreferences) {
        mutableStateOf(profilePreferences.getString("email", "student@example.com").orEmpty())
    }
    var studentMobile by remember(profilePreferences) {
        mutableStateOf(profilePreferences.getString("mobile", "").orEmpty())
    }
    var studentDistrict by remember(profilePreferences) {
        mutableStateOf(profilePreferences.getString("district", "").orEmpty())
    }
    var studentState by remember(profilePreferences) {
        mutableStateOf(profilePreferences.getString("state", "").orEmpty())
    }
    val defaultStudentName = stringResource(R.string.profile_default_name)
    val stringListSaver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() },
        restore = { it.toMutableStateList() }
    )
    val completedLessons = rememberSaveable(saver = stringListSaver) { mutableStateListOf<String>() }
    val quizScores = rememberSaveable(
        saver = mapSaver<SnapshotStateMap<String, Int>>(
            save = { it.toMap() },
            restore = { scores -> scores.map { (key, value) -> key to (value as Int) }.toMutableStateMap() }
        )
    ) { mutableStateMapOf<String, Int>() }
    val savedMaterials = rememberSaveable(saver = stringListSaver) { mutableStateListOf<String>() }

    LaunchedEffect(Unit) {
        if (page == "Splash") {
            delay(2500)
            page = "Welcome"
        }
    }

    when (page) {

        "Splash" -> SplashScreen()

        "Welcome" -> WelcomeScreen(
            onLogin = { page = "Login" },
            onRegister = { page = "Register" }
        )

        "Login" -> LoginScreen(
            onLogin = { page = "Home" },
            onRegister = { page = "Register" },
            onForgot = { page = "Forgot" },
            onBack = { page = "Welcome" }
        )

        "Register" -> RegisterScreen(
            onRegister = {
                page = "Home"
                selectedTab = "Home"
            },
            onLogin = { page = "Login" },
            onBack = { page = "Welcome" }
        )

        "Forgot" -> ForgotPasswordScreen(
            onBack = { page = "Login" }
        )

        "Home", "Categories", "Downloads", "Profile" -> {

            MainAppScreen(
                selectedTab = selectedTab,
                onTabChange = {
                    selectedTab = it
                    page = it
                },
                onOpenPage = { page = it },
                onOpenProfilePage = { target ->
                    if (target == "Downloads") selectedTab = "Downloads"
                    page = target
                },
                onProfileName = studentName ?: defaultStudentName,
                onProfileEmail = studentEmail,
                savedMaterials = savedMaterials,
                onOpenCategory = {
                    selectedCategory = it
                    page = "Detail"
                }
            )
        }

        "Settings" -> SettingsScreen(
            onOpenPage = { page = it },
            onBack = { page = "Profile" },
            onLogout = {
                page = "Welcome"
                selectedTab = "Home"
            }
        )

        "Notifications" -> NotificationsScreen {
            page = "Home"
            selectedTab = "Home"
        }

        "Detail" -> CategoryDetailScreen(
            categoryId = selectedCategory,
            onOpenFeature = { feature ->
                selectedFeature = feature
                page = "CategoryFeature"
            },
            onBack = {
                page = "Categories"
                selectedTab = "Categories"
            }
        )

        "CategoryFeature" -> CategoryFeatureScreen(
            category = selectedCategory,
            feature = selectedFeature,
            completedLessons = completedLessons,
            quizScores = quizScores,
            savedMaterials = savedMaterials,
            onBack = { page = "Detail" }
        )

        "PersonalDetails" -> PersonalDetailsScreen(
            name = studentName ?: defaultStudentName, email = studentEmail, mobile = studentMobile,
            district = studentDistrict, state = studentState,
            onBack = { page = "Profile" },
            onEdit = { page = "EditProfile" }
        )

        "EditProfile" -> EditProfileScreen(
            initialName = studentName ?: defaultStudentName, initialEmail = studentEmail,
            initialMobile = studentMobile, initialDistrict = studentDistrict,
            initialState = studentState,
            onBack = { page = "Profile" },
            onSave = { name, email, mobile, district, stateValue ->
                studentName = if (studentName == null && name == defaultStudentName) null else name
                studentEmail = email
                studentMobile = mobile
                studentDistrict = district
                studentState = stateValue
                profilePreferences.edit()
                    .putString("name", studentName)
                    .putString("email", email)
                    .putString("mobile", mobile)
                    .putString("district", district)
                    .putString("state", stateValue)
                    .apply()
                page = "PersonalDetails"
            }
        )

        "HelpSupport" -> HelpSupportScreen(onBack = { page = "Profile" })
        "PrivacyPolicy" -> LegalInfoScreen(title = R.string.profile_privacy_policy, onBack = { page = "Profile" })
        "TermsConditions" -> LegalInfoScreen(title = R.string.profile_terms_conditions, onBack = { page = "Profile" })
        "AboutApp" -> LegalInfoScreen(title = R.string.settings_about, onBack = { page = "Settings" })

        "DisableAccount" -> DisableAccountScreen(
            onBack = { page = "Profile" },
            onConfirm = { page = "Welcome" }
        )
    }
}

// --------------------------------------------------
// SPLASH SCREEN
// --------------------------------------------------

@Composable
fun SplashScreen() {

    val infinite = rememberInfiniteTransition(label = "splash")

    val alpha by infinite.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoAlpha"
    )

    AppBackground {

        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            Box(
                Modifier.graphicsLayer { this.alpha = alpha },
                contentAlignment = Alignment.Center
            ) {
                AppLogo(105.dp)
            }

            Spacer(Modifier.height(25.dp))

            Text(
                stringResource(R.string.app_name),
                color = White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                stringResource(R.string.app_mission),
                color = Color(0xFFB8CEFF),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(38.dp))

            CircularProgressIndicator(
                color = Cyan,
                strokeWidth = 3.dp,
                modifier = Modifier.size(30.dp)
            )

            Spacer(Modifier.height(15.dp))

            Text(
                stringResource(R.string.splash_loading),
                color = White.copy(alpha = 0.8f),
                fontSize = 12.sp
            )
        }
    }
}

// --------------------------------------------------
// WELCOME SCREEN
// --------------------------------------------------

@Composable
fun WelcomeScreen(
    onLogin: () -> Unit,
    onRegister: () -> Unit
) {
    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            AppLogo(100.dp)

            Spacer(Modifier.height(24.dp))

            Text(
                stringResource(R.string.app_name),
                color = White,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                stringResource(R.string.app_mission),
                color = Cyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(35.dp))

            Text(
                stringResource(R.string.welcome_headline),
                color = White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.learning_tagline),
                color = Color(0xFFB8CEFF),
                fontSize = 15.sp
            )

            Spacer(Modifier.height(55.dp))

            PremiumButton(stringResource(R.string.auth_login), onLogin)

            Spacer(Modifier.height(15.dp))

            OutlinedButton(
                onClick = onRegister,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(55.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = White
                ),
                border = androidx.compose.foundation.BorderStroke(
                    1.5.dp,
                    Cyan
                )
            ) {
                Text(
                    stringResource(R.string.auth_create_account),
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(45.dp))

            Text(
                stringResource(R.string.welcome_powered_by),
                color = Color(0xFFB8CEFF),
                fontSize = 11.sp
            )
        }
    }
}

// --------------------------------------------------
// PREMIUM INPUT FIELD
// --------------------------------------------------

@Composable
fun PremiumField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    password: Boolean = false,
    isError: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = isError,
        visualTransformation = if (password)
            PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(15.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color(0xFFEAF3FF),
            unfocusedContainerColor = Color(0xFFF4F8FF),
            focusedBorderColor = RoyalBlue,
            unfocusedBorderColor = Color(0xFFB8CDED),
            focusedLabelColor = RoyalBlue,
            unfocusedLabelColor = Color(0xFF60708F),
            focusedTextColor = Navy,
            unfocusedTextColor = Navy,
            cursorColor = RoyalBlue
        )
    )
}

// --------------------------------------------------
// PREMIUM CARD
// --------------------------------------------------

@Composable
fun PremiumAuthCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFFFFFFFF),
                        Color(0xFFEAF1FF)
                    )
                ),
                RoundedCornerShape(25.dp)
            )
            .padding(20.dp),
        content = content
    )
}

// --------------------------------------------------
// BUTTON
// --------------------------------------------------

@Composable
fun PremiumButton(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = RoyalBlue,
            contentColor = White,
            disabledContainerColor = Color(0xFF6F8FD0),
            disabledContentColor = White
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 8.dp,
            pressedElevation = 2.dp
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(GlossyGradient, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                title,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = White
            )
        }
    }
}

// --------------------------------------------------
// LOGIN SCREEN
// --------------------------------------------------

@Composable
fun LoginScreen(
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    onBack: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LoginRegisterBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.settings_back), color = Cyan)
            }

            AppLogo()

            Spacer(Modifier.height(14.dp))

            Text(
                stringResource(R.string.app_name),
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(stringResource(R.string.auth_partner), color = SoftBlue)

            Spacer(Modifier.height(28.dp))

            PremiumAuthCard {

                Text(
                    stringResource(R.string.login_welcome),
                    color = Navy,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    stringResource(R.string.login_subtitle),
                    color = Muted,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(22.dp))

                PremiumField(
                    email,
                    { email = it },
                    stringResource(R.string.login_identifier)
                )

                Spacer(Modifier.height(13.dp))

                PremiumField(
                    password,
                    { password = it },
                    stringResource(R.string.auth_password),
                    true
                )

                TextButton(
                    onClick = onForgot,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(R.string.auth_forgot_password), color = RoyalBlue)
                }

                PremiumButton(
                    stringResource(R.string.auth_login),
                    onLogin,
                    email.isNotBlank() && password.isNotBlank()
                )

                TextButton(
                    onClick = onRegister,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(R.string.login_register_prompt),
                        color = RoyalBlue
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Text(
                stringResource(R.string.learning_tagline),
                color = SoftBlue
            )
        }
    }
}

// --------------------------------------------------
// REGISTRATION SCREEN
// --------------------------------------------------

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

    LoginRegisterBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            TextButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.Start)
            ) {
                Text(stringResource(R.string.settings_back), color = Cyan)
            }

            AppLogo(70.dp)

            Spacer(Modifier.height(12.dp))

            Text(
                stringResource(R.string.welcome_create_account),
                fontSize = 27.sp,
                color = White,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.register_subtitle),
                color = SoftBlue
            )

            Spacer(Modifier.height(20.dp))

            PremiumAuthCard {

                Text(
                    stringResource(R.string.profile_personal_details),
                    color = Navy,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    stringResource(R.string.register_details_hint),
                    color = Muted,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(17.dp))

                PremiumField(name, { name = it }, stringResource(R.string.field_full_name))

                Spacer(Modifier.height(11.dp))

                PremiumField(mobile, {
                    mobile = it.filter { c -> c.isDigit() }.take(10)
                }, stringResource(R.string.field_mobile))

                Spacer(Modifier.height(11.dp))

                PremiumField(email, { email = it }, stringResource(R.string.field_email))

                Spacer(Modifier.height(11.dp))

                PremiumField(district, { district = it }, stringResource(R.string.field_district))

                Spacer(Modifier.height(11.dp))

                PremiumField(state, { state = it }, stringResource(R.string.field_state))

                Spacer(Modifier.height(11.dp))

                PremiumField(password, { password = it }, stringResource(R.string.auth_password), true)

                Spacer(Modifier.height(11.dp))

                PremiumField(confirm, { confirm = it }, stringResource(R.string.register_confirm_password), true)

                Spacer(Modifier.height(18.dp))

                Text(
                    stringResource(R.string.register_mobile_verification),
                    color = Navy,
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
                        stringResource(R.string.register_otp_hint)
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
                        color = if (otpVerified) Teal else RoyalBlue,
                        fontSize = 12.sp
                    )
                }

                if (password.isNotEmpty() &&
                    confirm.isNotEmpty() &&
                    password != confirm
                ) {
                    Text(
                        stringResource(R.string.register_password_mismatch),
                        color = Color.Red,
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
                    Text(stringResource(R.string.register_login_prompt), color = RoyalBlue)
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

// --------------------------------------------------
// FORGOT PASSWORD
// --------------------------------------------------

@Composable
fun ForgotPasswordScreen(onBack: () -> Unit) {

    var mobile by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            AppLogo()

            Spacer(Modifier.height(25.dp))

            PremiumAuthCard {

                Text(
                    stringResource(R.string.auth_forgot_password),
                    color = Navy,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    stringResource(R.string.reset_mobile_hint),
                    color = Muted
                )

                Spacer(Modifier.height(20.dp))

                PremiumField(
                    mobile,
                    { mobile = it.filter(Char::isDigit).take(10) },
                    stringResource(R.string.field_mobile)
                )

                Spacer(Modifier.height(18.dp))

                PremiumButton(
                    stringResource(R.string.reset_send_otp),
                    { sent = true },
                    mobile.length == 10
                )

                if (sent) {
                    Text(
                        stringResource(R.string.reset_otp_requested),
                        color = Teal,
                        fontSize = 12.sp
                    )
                }

                TextButton(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.reset_back_to_login), color = RoyalBlue)
                }
            }
        }
    }
}

// --------------------------------------------------
// CATEGORY DATA
// --------------------------------------------------

data class LearningCategory(
    val id: String,
    @param:StringRes val title: Int,
    val icon: String,
    val color: Color,
    @param:StringRes val description: Int
)

val learningCategories = listOf(

    LearningCategory(
        "Test Pass", R.string.category_test_pass, "🎫", RoyalBlue,
        R.string.category_test_pass_description
    ),

    LearningCategory(
        "Exam Test", R.string.category_exam_test, "📝", Purple,
        R.string.category_exam_test_description
    ),

    LearningCategory(
        "Book Test", R.string.category_book_test, "📚", Teal,
        R.string.category_book_test_description
    ),

    LearningCategory(
        "Current Affairs", R.string.category_current_affairs, "🌍", Orange,
        R.string.category_current_affairs_description
    ),

    LearningCategory(
        "NCERT Test", R.string.category_ncert_test, "📖", Cyan,
        R.string.category_ncert_test_description
    ),

    LearningCategory(
        "Previous Year Papers", R.string.category_previous_papers, "📄", Pink,
        R.string.category_previous_papers_description
    ),

    LearningCategory(
        "Paid PDFs", R.string.category_paid_pdfs, "💎", Purple,
        R.string.category_paid_pdfs_description
    ),

    LearningCategory(
        "Free PDFs", R.string.category_free_pdfs, "📥", Teal,
        R.string.category_free_pdfs_description
    ),

    LearningCategory(
        "General Knowledge", R.string.category_general_knowledge, "🧠", Orange,
        R.string.category_general_knowledge_description
    ),

    LearningCategory(
        "Mathematics", R.string.category_mathematics, "➗", RoyalBlue,
        R.string.category_mathematics_description
    ),

    LearningCategory(
        "Science", R.string.category_science, "🔬", Cyan,
        R.string.category_science_description
    ),

    LearningCategory(
        "Reasoning", R.string.category_reasoning, "🧩", Purple,
        R.string.category_reasoning_description
    ),

    LearningCategory(
        "English", R.string.category_english, "🔤", Pink,
        R.string.category_english_description
    ),

    LearningCategory(
        "Hindi", R.string.category_hindi, "अ", Orange,
        R.string.category_hindi_description
    ),

    LearningCategory(
        "Computer Knowledge", R.string.category_computer_knowledge, "💻", Teal,
        R.string.category_computer_knowledge_description
    ),

    LearningCategory(
        "Mock Test", R.string.category_mock_test, "🏆", RoyalBlue,
        R.string.category_mock_test_description
    ),

    LearningCategory(
        "Daily Quiz", R.string.category_daily_quiz, "⚡", Orange,
        R.string.category_daily_quiz_description
    ),

    LearningCategory(
        "Scholarship Test", R.string.category_scholarship_test, "🎓", Purple,
        R.string.category_scholarship_test_description
    ),

    LearningCategory(
        "Job Preparation", R.string.category_job_preparation, "💼", Teal,
        R.string.category_job_preparation_description
    ),

    LearningCategory(
        "Study Notes", R.string.category_study_notes, "📒", Pink,
        R.string.category_study_notes_description
    )
)

// --------------------------------------------------
// MAIN APP WITH BOTTOM NAVIGATION
// --------------------------------------------------

@Composable
fun MainAppScreen(
    selectedTab: String,
    onTabChange: (String) -> Unit,
    onOpenPage: (String) -> Unit,
    onOpenProfilePage: (String) -> Unit,
    onProfileName: String,
    onProfileEmail: String,
    savedMaterials: List<String>,
    onOpenCategory: (String) -> Unit
) {

    Scaffold(
        containerColor = Navy,

        bottomBar = {

            NavigationBar(
                containerColor = Color(0xFF17264E)
            ) {

                val tabs = mapOf(
                    "Home" to R.string.tab_home,
                    "Categories" to R.string.tab_categories,
                    "Downloads" to R.string.tab_downloads,
                    "Profile" to R.string.profile_tab
                )

                tabs.forEach { (tab, label) ->

                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { onTabChange(tab) },

                        icon = {
                            Text(
                                when (tab) {
                                    "Home" -> "⌂"
                                    "Categories" -> "▦"
                                    "Downloads" -> "⬇"
                                    else -> "👤"
                                },
                                fontSize = 20.sp
                            )
                        },

                        label = {
                            Text(stringResource(label), fontSize = 10.sp)
                        },

                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = White,
                            selectedTextColor = Cyan,
                            indicatorColor = RoyalBlue,
                            unselectedIconColor = SoftBlue,
                            unselectedTextColor = SoftBlue
                        )
                    )
                }
            }
        }

    ) { padding ->

        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {

            when (selectedTab) {

                "Home" -> HomeScreen(
                    onOpenCategory = onOpenCategory,
                    onNotifications = {
                        onOpenPage("Notifications")
                    },
                    onSeeAll = {
                        onTabChange("Categories")
                    }
                )

                "Categories" -> CategoriesScreen(onOpenCategory)

                "Downloads" -> DownloadsScreen(savedMaterials)

                "Profile" -> ProfileScreen(
                    studentName = onProfileName,
                    studentEmail = onProfileEmail,
                    onOpenProfilePage = onOpenProfilePage,
                    onSettings = {
                        onOpenPage("Settings")
                    },
                    onNotifications = {
                        onOpenPage("Notifications")
                    },
                    onDisable = {
                        onOpenPage("DisableAccount")
                    },
                    onLogout = {
                        onOpenPage("Welcome")
                    }
                )
            }
        }
    }
}

// --------------------------------------------------
// HOME SCREEN
// --------------------------------------------------



@Composable
fun HomeScreen(
    onOpenCategory: (String) -> Unit,
    onNotifications: () -> Unit,
    onSeeAll: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var banner by remember { mutableIntStateOf(0) }

    val bannerTitles = listOf(
        stringResource(R.string.home_banner_start),
        stringResource(R.string.home_banner_exams),
        stringResource(R.string.learning_tagline)
    )

    // Automatic sliding every 3.5 seconds
    LaunchedEffect(Unit) {
        while (true) {
            delay(3500)
            banner = (banner + 1) % bannerTitles.size
        }
    }

    AppBackground {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(17.dp)
        ) {

            // HEADER
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.app_name),
                        color = Cyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.home_greeting),
                        color = White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                IconButton(onClick = onNotifications) {
                    Text("🔔", fontSize = 25.sp)
                }

                AppLogo(45.dp)
            }

            Spacer(Modifier.height(18.dp))

            // SEARCH
            PremiumField(
                search,
                { search = it },
                stringResource(R.string.home_search)
            )

            Spacer(Modifier.height(18.dp))



            // TEXT BANNER SLIDER
            Column(horizontalAlignment = Alignment.CenterHorizontally) {

                Crossfade(
                    targetState = banner,
                    animationSpec = tween(700),
                    label = "BannerTransition"
                ) { currentBanner ->

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 170.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Navy,
                                        Color(0xFF233E78),
                                        Color(0xFF246BFD)
                                    )
                                )
                            )
                            .padding(20.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column {
                            Text(
                                stringResource(R.string.home_learning_zone),
                                color = White.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Spacer(Modifier.height(10.dp))

                            Text(
                                bannerTitles[currentBanner],
                                color = White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 27.sp
                            )

                            Spacer(Modifier.height(8.dp))

                            Text(
                                stringResource(R.string.learning_tagline),
                                color = White,
                                fontSize = 12.sp
                            )

                            TextButton(
                                onClick = {
                                    banner =
                                        (banner + 1) % bannerTitles.size
                                }
                            ) {
                                Text(
                                    stringResource(R.string.home_explore_now),
                                    color = White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(11.dp))

                // SLIDE INDICATORS - ONLY ONE ROW
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bannerTitles.indices.forEach { index ->
                        Box(
                            Modifier
                                .width(if (banner == index) 19.dp else 6.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (banner == index) Cyan
                                    else White.copy(alpha = 0.4f)
                                )
                        )
                    }
                }
            }



            Spacer(Modifier.height(22.dp))

            // POPULAR CATEGORIES

    // POPULAR CATEGORIES

    // POPULAR CATEGORIES
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.home_popular_categories),
            color = White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )

        TextButton(onClick = onSeeAll) {
            Text(
                text = stringResource(R.string.home_see_all),
                color = Cyan
            )
        }
    }

    val filteredCategories = learningCategories.filter { category ->
        stringResource(category.title).contains(search, ignoreCase = true) ||
            category.id.contains(search, ignoreCase = true)
    }

    val displayItems = if (search.isBlank()) {
        filteredCategories.take(8)
    } else {
        filteredCategories
    }

    displayItems.chunked(2).forEach { pair ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            pair.forEach { category ->
                CategoryCard(
                    category,
                    Modifier.weight(1f)
                ) {
                    onOpenCategory(category.id)
                }
            }

            if (pair.size == 1) {
                Spacer(Modifier.weight(1f))
            }
        }
    }

    Spacer(Modifier.height(15.dp))

    Text(
        text = stringResource(R.string.home_more_learning),
        color = Cyan,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold
    )

    Text(
        text = stringResource(R.string.home_discover),
        color = SoftBlue,
        fontSize = 13.sp
    )


    } // Column close

  } // AppBackground close

} // HomeScreen close



// --------------------------------------------------
// CATEGORY CARD
// --------------------------------------------------

@Composable
fun CategoryCard(
    category: LearningCategory,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {

    Card(
        onClick = onClick,
        modifier = modifier.padding(vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White
        ),
        elevation = CardDefaults.cardElevation(5.dp)
    ) {

        Column(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .padding(12.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center
        ) {

            Text(
                category.icon,
                fontSize = 27.sp
            )

            Spacer(Modifier.height(5.dp))

            Text(
                stringResource(category.title),
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
    }
}

// --------------------------------------------------
// ALL CATEGORIES
// --------------------------------------------------

@Composable
fun CategoriesScreen(
    onOpenCategory: (String) -> Unit
) {

    Box(
        Modifier
            .fillMaxSize()
            .background(CategoryGradient)
    ) {

        Column(
            Modifier
                .fillMaxSize()
                .padding(17.dp)
        ) {

            Text(
                stringResource(R.string.categories_title),
                color = White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.categories_subtitle),
                color = SoftBlue
            )

            Spacer(Modifier.height(18.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {

                items(learningCategories) { category ->

                    CategoryCard(category) {
                        onOpenCategory(category.id)
                    }
                }
            }
        }
    }
}
// --------------------------------------------------
// CATEGORY DETAIL
// --------------------------------------------------

// These keys are also used by the existing navigation and saved learning state.
private val categoryFeatures = mapOf(
    "Start Learning" to R.string.feature_start_learning,
    "Practice Test" to R.string.feature_practice_test,
    "Study Materials" to R.string.feature_study_materials,
    "Previous Questions" to R.string.feature_previous_questions,
    "My Progress" to R.string.feature_progress
)

private val sampleLessons = mapOf(
    "Introduction and basics" to R.string.lesson_intro,
    "Important concepts" to R.string.lesson_concepts,
    "Key facts and definitions" to R.string.lesson_facts,
    "Revision and practice" to R.string.lesson_revision
)

private val sampleMaterials = mapOf(
    "Quick Revision Notes" to R.string.material_revision,
    "Important Concepts Sheet" to R.string.material_concepts,
    "Practice Worksheet" to R.string.material_worksheet
)

@Composable
private fun localizedCategoryTitle(categoryId: String): String {
    val category = learningCategories.find { it.id == categoryId }
    return category?.let { stringResource(it.title) } ?: categoryId
}

@Composable
fun CategoryDetailScreen(
    categoryId: String,
    onOpenFeature: (String) -> Unit,
    onBack: () -> Unit
) {

    val category = learningCategories.find {
        it.id == categoryId
    }

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.categories_back), color = Cyan)
            }

            Spacer(Modifier.height(20.dp))

            Text(
                category?.icon ?: "📚",
                fontSize = 55.sp
            )

            Text(
                localizedCategoryTitle(categoryId),
                color = White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(category?.description ?: R.string.category_default_description),
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            categoryFeatures.forEach { (featureId, title) ->
                DetailOption(stringResource(title)) { onOpenFeature(featureId) }
            }

            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.category_demo_notice), color = Cyan, fontSize = 12.sp)
        }
    }
}

@Composable
fun DetailOption(
    title: String,
    onClick: () -> Unit
) {

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White
        )
    ) {

        Row(
            Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                title,
                color = Color.Black,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )

            Text(
                "→",
                color = Color(0xFF00A8FF),
                fontSize = 22.sp
            )
        }
    }
}
// --------------------------------------------------
// DOWNLOADS
// --------------------------------------------------


@Composable
fun DownloadsScreen(savedMaterials: List<String>) {

    Box(
        Modifier
            .fillMaxSize()
            .background(DownloadGradient)
    ) {

        Column(
            Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {

            Text(
                stringResource(R.string.profile_downloads),
                color = Color(0xFF07133D),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.downloads_subtitle),
                color = Color(0xFF173B24),
                fontSize = 14.sp
            )

            Spacer(Modifier.height(25.dp))

            if (savedMaterials.isEmpty()) {

                Text(
                    stringResource(R.string.downloads_empty),
                    color = Color(0xFF063B20),
                    fontSize = 13.sp
                )

            } else {

                savedMaterials.forEach { item ->

                    val parts = item.split("|", limit = 2)
                    val categoryId = parts.first()
                    val materialId = parts.getOrNull(1) ?: item
                    val materialTitle = sampleMaterials[materialId]
                        ?.let { stringResource(it) } ?: materialId

                    DetailOption(
                        stringResource(R.string.downloads_item, materialTitle, localizedCategoryTitle(categoryId))
                    ) { }
                }

                Text(
                    stringResource(R.string.downloads_demo_notice),
                    color = Color(0xFF173B24),
                    fontSize = 12.sp
                )
            }
        }
    }
}

// --------------------------------------------------
// PROFILE
// --------------------------------------------------



@Composable
fun ProfileScreen(
    studentName: String,
    studentEmail: String,
    onOpenProfilePage: (String) -> Unit,
    onSettings: () -> Unit,
    onNotifications: () -> Unit,
    onDisable: () -> Unit,
    onLogout: () -> Unit
) {

    Box(
        Modifier
            .fillMaxSize()
            .background(ProfileBackground)
    ) {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            Text(
                stringResource(R.string.profile_title),
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(20.dp))

            // Student Profile Banner
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Color(0xFFFFEA00),
                        RoundedCornerShape(22.dp)
                    )
                    .padding(16.dp)
            ) {

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    AppLogo(75.dp)

                    Spacer(Modifier.width(18.dp))

                    Box(
                        Modifier
                            .width(2.dp)
                            .height(70.dp)
                            .background(Color.Black)
                    )

                    Spacer(Modifier.width(18.dp))

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {

                        Text(
                            studentName,
                            color = Color.Black,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            studentEmail,
                            color = Color.Black,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            ProfileMenuItem(stringResource(R.string.profile_personal_details), "👤") {
                onOpenProfilePage("PersonalDetails")
            }

            ProfileMenuItem(stringResource(R.string.profile_edit), "✏️") {
                onOpenProfilePage("EditProfile")
            }

            ProfileMenuItem(stringResource(R.string.profile_settings), "⚙️", onSettings)

            ProfileMenuItem(stringResource(R.string.profile_notifications), "🔔", onNotifications)

            ProfileMenuItem(stringResource(R.string.profile_downloads), "⬇️") {
                onOpenProfilePage("Downloads")
            }

            ProfileMenuItem(stringResource(R.string.profile_help_support), "💬") {
                onOpenProfilePage("HelpSupport")
            }

            ProfileMenuItem(stringResource(R.string.profile_privacy_policy), "🔒") {
                onOpenProfilePage("PrivacyPolicy")
            }

            ProfileMenuItem(stringResource(R.string.profile_terms_conditions), "📄") {
                onOpenProfilePage("TermsConditions")
            }

            Spacer(Modifier.height(15.dp))

            // Logout button - same as before
            PremiumButton(
                stringResource(R.string.profile_logout),
                onLogout
            )

            Spacer(Modifier.height(10.dp))

            // Disable Account - Yellow
            Button(
                onClick = onDisable,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFFEA00),
                    contentColor = Color.Black
                )
            ) {
                Text(
                    stringResource(R.string.profile_disable_account),
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}



@Composable
fun ProfileMenuItem(
    title: String,
    icon: String,
    onClick: () -> Unit
) {

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.White
        )
    ) {

        Row(
            Modifier.padding(17.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                icon,
                fontSize = 21.sp
            )

            Spacer(Modifier.width(13.dp))

            Text(
                title,
                color = Color.Black,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )

            Text(
                "›",
                color = Color(0xFF168BFF),
                fontSize = 24.sp
            )
        }
    }
}

// --------------------------------------------------
// SETTINGS
// --------------------------------------------------

@Composable
fun SettingsScreen(
    onOpenPage: (String) -> Unit,
    onBack: () -> Unit,
    onLogout: () -> Unit
) {

    var darkMode by rememberSaveable { mutableStateOf(true) }
    var notifications by rememberSaveable { mutableStateOf(true) }
    val locales = AppCompatDelegate.getApplicationLocales()
    val language = locales[0]?.language ?: ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.language
    val selectedLanguage = if (language == "hi") "hi" else "en"

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.settings_back), color = Cyan)
            }

            Text(
                stringResource(R.string.settings_title),
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.settings_description),
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            SettingRow(
                stringResource(R.string.settings_dark_mode),
                stringResource(R.string.settings_dark_mode_description),
                darkMode
            ) {
                darkMode = it
            }

            SettingRow(
                stringResource(R.string.profile_notifications),
                stringResource(R.string.settings_notifications_description),
                notifications
            ) {
                notifications = it
            }

            Spacer(Modifier.height(22.dp))

            Text(
                stringResource(R.string.settings_language),
                color = White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Row(Modifier.selectableGroup()) {
                LanguageOption("en", R.string.settings_language_english, selectedLanguage)
                Spacer(Modifier.width(12.dp))
                LanguageOption("hi", R.string.settings_language_hindi, selectedLanguage)
            }

            Spacer(Modifier.height(20.dp))

            ProfileMenuItem(stringResource(R.string.profile_privacy_policy), "🔒") { onOpenPage("PrivacyPolicy") }

            ProfileMenuItem(stringResource(R.string.profile_terms_conditions), "📄") { onOpenPage("TermsConditions") }

            ProfileMenuItem(stringResource(R.string.settings_about), "ℹ️") { onOpenPage("AboutApp") }

            Spacer(Modifier.height(25.dp))

            PremiumButton(stringResource(R.string.profile_logout), onLogout)
        }
    }
}

@Composable
private fun LanguageOption(language: String, label: Int, selectedLanguage: String) {
    val selected = language == selectedLanguage
    Row(
        modifier = Modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = {
                if (AppCompatDelegate.getApplicationLocales()[0]?.language != language) {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
                }
            })
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = Cyan, unselectedColor = White)
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), color = White)
    }
}

@Composable
fun SettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {

    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp)
            .background(
                Color(0xFF25477F),
                RoundedCornerShape(15.dp)
            )
            .padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Column(Modifier.weight(1f)) {

            Text(
                title,
                color = White,
                fontWeight = FontWeight.Bold
            )

            Text(
                subtitle,
                color = SoftBlue,
                fontSize = 11.sp
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = White,
                checkedTrackColor = RoyalBlue
            )
        )
    }
}

// --------------------------------------------------
// NOTIFICATIONS
// --------------------------------------------------

@Composable
fun NotificationsScreen(onBack: () -> Unit) {

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.settings_back), color = Cyan)
            }

            Text(
                stringResource(R.string.notifications_title),
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(20.dp))

            DetailOption(stringResource(R.string.notifications_welcome)) {}

            DetailOption(stringResource(R.string.notifications_tests)) {}

            DetailOption(stringResource(R.string.notifications_materials)) {}

            Spacer(Modifier.height(20.dp))

            Text(
                stringResource(R.string.notifications_caught_up),
                color = Cyan
            )
        }
    }
}

// --------------------------------------------------
// DISABLE ACCOUNT
// --------------------------------------------------

@Composable
fun DisableAccountScreen(
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {

    var showDialog by remember { mutableStateOf(false) }

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            Text(
                stringResource(R.string.disable_account_title),
                color = White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(15.dp))

            Text(
                stringResource(R.string.disable_account_question),
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            PremiumButton(
                stringResource(R.string.disable_account_continue),
                { showDialog = true }
            )

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.action_cancel), color = Cyan)
            }
        }
    }

    if (showDialog) {

        AlertDialog(
            onDismissRequest = {
                showDialog = false
            },

            title = {
                Text(stringResource(R.string.disable_account_confirm))
            },

            text = {
                Text(
                    stringResource(R.string.disable_account_demo_notice)
                )
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                        onConfirm()
                    }
                ) {
                    Text(stringResource(R.string.action_continue))
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}


// --------------------------------------------------
// PROFILE DETAILS / EDIT / SUPPORT / LEGAL SCREENS
// --------------------------------------------------
@Composable
fun InfoLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, color = SoftBlue, fontSize = 12.sp)
        Text(value.ifBlank { stringResource(R.string.profile_value_missing) }, color = White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PersonalDetailsScreen(name: String, email: String, mobile: String, district: String, state: String, onBack: () -> Unit, onEdit: () -> Unit) {
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = Cyan) }
            Text(stringResource(R.string.profile_personal_details), color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F)), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp)) {
                    InfoLine(stringResource(R.string.field_full_name), name)
                    InfoLine(stringResource(R.string.field_email), email)
                    InfoLine(stringResource(R.string.field_mobile), mobile)
                    InfoLine(stringResource(R.string.field_district), district)
                    InfoLine(stringResource(R.string.field_state), state)
                }
            }
            Spacer(Modifier.height(18.dp))
            PremiumButton(stringResource(R.string.profile_edit_details), onEdit)
            Text(stringResource(R.string.profile_local_notice), color = Cyan, fontSize = 12.sp)
        }
    }
}

@Composable
fun EditProfileScreen(
    initialName: String,
    initialEmail: String,
    initialMobile: String,
    initialDistrict: String,
    initialState: String,
    onBack: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var mobile by rememberSaveable { mutableStateOf(initialMobile) }
    var district by rememberSaveable { mutableStateOf(initialDistrict) }
    var stateValue by rememberSaveable { mutableStateOf(initialState) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    val hasChanges = name != initialName || email != initialEmail || mobile != initialMobile ||
        district != initialDistrict || stateValue != initialState
    val nameError = submitted && name.isBlank()
    val emailError = submitted && !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val mobileError = submitted && mobile.isNotBlank() && !mobile.matches(Regex("[0-9]{10}"))

    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(onBack = requestBack)

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.profile_discard_title)) },
            text = { Text(stringResource(R.string.profile_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onBack()
                }) { Text(stringResource(R.string.profile_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.profile_keep_editing))
                }
            }
        )
    }

    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = requestBack) { Text(stringResource(R.string.settings_back), color = Cyan) }
            Text(stringResource(R.string.profile_edit), color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            PremiumAuthCard {
                PremiumField(name, { name = it }, stringResource(R.string.field_full_name), isError = nameError)
                if (nameError) ProfileFieldError(R.string.profile_name_required)
                Spacer(Modifier.height(10.dp))

                PremiumField(email, { email = it }, stringResource(R.string.field_email), isError = emailError)
                if (emailError) ProfileFieldError(R.string.profile_email_invalid)
                Spacer(Modifier.height(10.dp))

                PremiumField(
                    mobile,
                    { mobile = it.filter(Char::isDigit).take(10) },
                    stringResource(R.string.field_mobile),
                    isError = mobileError
                )
                if (mobileError) ProfileFieldError(R.string.profile_mobile_invalid)
                Spacer(Modifier.height(10.dp))

                PremiumField(district, { district = it }, stringResource(R.string.field_district))
                Spacer(Modifier.height(10.dp))
                PremiumField(stateValue, { stateValue = it }, stringResource(R.string.field_state))
                Spacer(Modifier.height(15.dp))
                PremiumButton(stringResource(R.string.profile_save_changes), {
                    submitted = true
                    val validEmail = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
                    val validMobile = mobile.isBlank() || mobile.matches(Regex("[0-9]{10}"))
                    if (name.isNotBlank() && validEmail && validMobile) {
                        onSave(name.trim(), email.trim(), mobile.trim(), district.trim(), stateValue.trim())
                    }
                })
            }
        }
    }
}

@Composable
private fun ProfileFieldError(@StringRes message: Int) {
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.error,
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 12.dp, top = 4.dp)
    )
}

@Composable
fun HelpSupportScreen(onBack: () -> Unit) {
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = Cyan) }
            Text(stringResource(R.string.profile_help_support), color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(15.dp))
            Text(stringResource(R.string.support_faq), color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val questionsAndAnswers = listOf(
                R.string.support_learning_question to R.string.support_learning_answer,
                R.string.support_test_question to R.string.support_test_answer,
                R.string.support_download_question to R.string.support_download_answer,
                R.string.support_sync_question to R.string.support_sync_answer
            )
            questionsAndAnswers.forEach { (question, answer) ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(stringResource(question), color = White, fontWeight = FontWeight.Bold)
                        Text(stringResource(answer), color = SoftBlue, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp)); Text(stringResource(R.string.support_send_message), color = White, fontWeight = FontWeight.Bold)
            PremiumField(subject, { subject = it }, stringResource(R.string.support_subject)); Spacer(Modifier.height(10.dp))
            PremiumField(message, { message = it }, stringResource(R.string.support_message))
            Spacer(Modifier.height(12.dp)); PremiumButton(stringResource(R.string.support_submit), { sent = subject.isNotBlank() && message.isNotBlank() })
            if (sent) Text(stringResource(R.string.support_demo_notice), color = Cyan, fontSize = 12.sp)
        }
    }
}

@Composable
fun LegalInfoScreen(@StringRes title: Int, onBack: () -> Unit) {
    val paragraphs = when (title) {
        R.string.profile_privacy_policy -> listOf(
            R.string.privacy_draft,
            R.string.privacy_storage,
            R.string.privacy_future
        )
        R.string.profile_terms_conditions -> listOf(
            R.string.terms_draft,
            R.string.terms_acceptable_use,
            R.string.terms_future_services,
            R.string.terms_final_requirements
        )
        else -> listOf(R.string.about_description, R.string.about_demo)
    }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = Cyan) }
            Text(stringResource(title), color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            paragraphs.forEach { paragraph ->
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))) {
                    Text(stringResource(paragraph), Modifier.padding(16.dp), color = White, fontSize = 14.sp)
                }
            }
            if (title != R.string.settings_about) Text(stringResource(R.string.legal_draft_notice), color = Orange, fontSize = 12.sp)
        }
    }
}

// --------------------------------------------------
// CATEGORY FEATURES: LOCAL DEMO LEARNING CONTENT
// --------------------------------------------------
@Composable
fun CategoryFeatureScreen(category: String, feature: String, completedLessons: MutableList<String>, quizScores: MutableMap<String, Int>, savedMaterials: MutableList<String>, onBack: () -> Unit) {
    val categoryTitle = localizedCategoryTitle(category)
    val questions = listOf(
        stringResource(R.string.quiz_improve_question) to listOf(
            stringResource(R.string.quiz_regular_study),
            stringResource(R.string.quiz_avoid_revision),
            stringResource(R.string.quiz_skip_tests),
            stringResource(R.string.quiz_study_once)
        ),
        stringResource(R.string.quiz_after_test_question) to listOf(
            stringResource(R.string.quiz_review_mistakes),
            stringResource(R.string.quiz_ignore_result),
            stringResource(R.string.quiz_close_app),
            stringResource(R.string.quiz_skip_topics)
        ),
        stringResource(R.string.quiz_habit_question) to listOf(
            stringResource(R.string.quiz_daily_revision),
            stringResource(R.string.quiz_no_planning),
            stringResource(R.string.quiz_avoid_questions),
            stringResource(R.string.quiz_last_minute)
        )
    )
    var selectedAnswers by remember(
        category,
        feature
    ) { mutableStateOf(List(questions.size) { -1 }) }
    var submitted by remember(category, feature) { mutableStateOf(false) }
    var openedLesson by remember(category, feature) { mutableStateOf<String?>(null) }
    var lessonCompleted by remember(category, feature) { mutableStateOf(false) }
    var lastSavedMaterial by remember(category, feature) { mutableStateOf<Int?>(null) }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.category_back, categoryTitle), color = Cyan) }
            Text(categoryTitle, color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(categoryFeatures.getValue(feature)), color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            when (feature) {
                "Start Learning" -> {
                    Text(stringResource(R.string.lesson_choose), color = SoftBlue)
                    sampleLessons.forEach { (lessonId, label) ->
                        val lessonTitle = stringResource(label)
                        val title = if ("$category|$lessonId" in completedLessons) {
                            stringResource(R.string.lesson_checked, lessonTitle)
                        } else {
                            lessonTitle
                        }
                        DetailOption(title) { openedLesson = lessonId }
                    }
                    openedLesson?.let { lessonId ->
                        Card(
                            Modifier.fillMaxWidth().padding(top = 10.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    stringResource(sampleLessons.getValue(lessonId)),
                                    color = White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.lesson_demo_body, categoryTitle),
                                    color = SoftBlue
                                )
                                Spacer(Modifier.height(12.dp))
                                PremiumButton(
                                    stringResource(R.string.lesson_complete),
                                    {
                                        val completionKey = "$category|$lessonId"
                                        if (completionKey !in completedLessons) completedLessons.add(completionKey)
                                        lessonCompleted = true
                                    })
                            }
                        }
                    }
                    if (lessonCompleted) Text(stringResource(R.string.lesson_completed), color = Cyan)
                }

                "Practice Test" -> {
                    Text(stringResource(R.string.quiz_summary, questions.size), color = SoftBlue)
                    questions.forEachIndexed { index, q ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    stringResource(R.string.quiz_question_number, index + 1, q.first),
                                    color = White,
                                    fontWeight = FontWeight.Bold
                                )
                                q.second.forEachIndexed { optionIndex, option ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = selectedAnswers[index] == optionIndex,
                                            onClick = {
                                                if (!submitted) selectedAnswers =
                                                    selectedAnswers.toMutableList()
                                                        .also { it[index] = optionIndex }
                                            },
                                            colors = RadioButtonDefaults.colors(
                                                selectedColor = Cyan,
                                                unselectedColor = White
                                            )
                                        )
                                        Text(option, color = White, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    PremiumButton(
                        title = stringResource(if (submitted) R.string.quiz_retry else R.string.quiz_submit),
                        onClick = {
                            if (submitted) {
                                submitted = false
                                selectedAnswers = List(questions.size) { -1 }
                            } else {
                                quizScores[category] = selectedAnswers.count { it == 0 }
                                submitted = true
                            }
                        },
                        enabled = submitted || selectedAnswers.all { it >= 0 }
                    )
                    if (submitted) Text(
                        stringResource(R.string.quiz_score, quizScores[category] ?: 0, questions.size),
                        color = Cyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                "Study Materials" -> {
                    sampleMaterials.forEach { (materialId, label) ->
                        DetailOption(stringResource(R.string.material_item, stringResource(label))) {
                            val savedKey = "$category|$materialId"
                            if (savedKey !in savedMaterials) savedMaterials.add(savedKey)
                            lastSavedMaterial = label
                        }
                    }
                    Text(
                        stringResource(R.string.materials_demo_notice),
                        color = SoftBlue,
                        fontSize = 12.sp
                    )
                    lastSavedMaterial?.let { label ->
                        Text(stringResource(R.string.material_saved, stringResource(label)), color = Cyan)
                    }
                }

                "Previous Questions" -> {
                    listOf(
                        stringResource(R.string.previous_revision_question) to stringResource(R.string.previous_revision_answer),
                        stringResource(R.string.previous_papers_question) to stringResource(R.string.previous_papers_answer),
                        stringResource(R.string.previous_after_paper_question) to stringResource(R.string.previous_after_paper_answer)
                    ).forEachIndexed { i, qa ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(15.dp)) {
                                Text(
                                    stringResource(R.string.quiz_question_number, i + 1, qa.first),
                                    color = White,
                                    fontWeight = FontWeight.Bold
                                ); Text(stringResource(R.string.previous_answer, qa.second), color = SoftBlue, fontSize = 13.sp)
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.previous_questions_demo_notice),
                        color = Orange,
                        fontSize = 12.sp
                    )
                }

                "My Progress" -> {
                    val done = sampleLessons.keys.count { "$category|$it" in completedLessons }
                    val score = quizScores[category]
                    Text(
                        stringResource(R.string.progress_lessons, done, sampleLessons.size),
                        color = White,
                        fontSize = 18.sp
                    )
                    LinearProgressIndicator(
                        progress = { done.toFloat() / sampleLessons.size },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        color = Cyan
                    )
                    val scoreLabel = if (score == null) {
                        stringResource(R.string.progress_no_score)
                    } else {
                        stringResource(R.string.progress_score_fraction, score, questions.size)
                    }
                    Text(stringResource(R.string.progress_score, scoreLabel), color = SoftBlue)
                    Text(
                        stringResource(R.string.progress_demo_notice),
                        color = Orange,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.category_demo_content, categoryTitle),
                color = SoftBlue,
                fontSize = 11.sp
            )
        }
    }
}
