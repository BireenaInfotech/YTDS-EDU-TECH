package com.ytdsedutech.app
import androidx.compose.animation.Crossfade
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.ui.viewmodel.AuthViewModel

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

class MainActivity : ComponentActivity() {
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

    val context = LocalContext.current
    val authViewModel: AuthViewModel = viewModel {
        AuthViewModel(AuthRepository(RetrofitClient.apiService, context.applicationContext))
    }

    // Determine initial page based on session restore
    val userId by authViewModel.userId.collectAsState()
    val userEmail by authViewModel.userEmail.collectAsState()
    val userFullName by authViewModel.userFullName.collectAsState()

    var page by remember { mutableStateOf("Splash") }
    var selectedTab by remember { mutableStateOf("Home") }
    var selectedCategory by remember { mutableStateOf("") }
    var selectedFeature by remember { mutableStateOf("") }

    var studentName by remember { mutableStateOf("Student Name") }
    var studentEmail by remember { mutableStateOf("student@example.com") }
    var studentMobile by remember { mutableStateOf("") }
    var studentDistrict by remember { mutableStateOf("") }
    var studentState by remember { mutableStateOf("") }

    // Update local state when ViewModel session data changes
    LaunchedEffect(userFullName, userEmail) {
        val fullName = userFullName
        if (fullName != null) studentName = fullName
        val email = userEmail
        if (email != null) studentEmail = email
    }
    val completedLessons = remember { mutableStateListOf<String>() }
    val quizScores = remember { mutableStateMapOf<String, Int>() }
    val savedMaterials = remember { mutableStateListOf<String>() }

    val profile by authViewModel.profile.collectAsState()
    LaunchedEffect(profile) {
        profile?.let {
            studentName = it.full_name
            studentEmail = it.email
            studentMobile = it.mobile_number ?: studentMobile
            studentDistrict = it.district ?: studentDistrict
            studentState = it.state ?: studentState
        }
    }

    LaunchedEffect(Unit) {
        val started = System.currentTimeMillis()
        // Checks the stored token with the backend (refreshing it if expired).
        val loggedIn = authViewModel.restoreSession()
        val remaining = 2500 - (System.currentTimeMillis() - started)
        if (remaining > 0) delay(remaining)
        page = if (loggedIn) "Home" else "Welcome"
    }

    // Phone Back button: go to the same page as the on-screen "← Back".
    // On Home / Welcome / Splash it is not handled, so Android closes the app
    // as usual. Screens with their own BackHandler (Exam/Book practice) are
    // composed later, so theirs takes priority.
    val backTarget: String? = when (page) {
        "Login", "Register" -> "Welcome"
        "Categories", "Downloads", "Profile", "Notifications" -> "Home"
        "Settings", "PersonalDetails", "EditProfile", "HelpSupport",
        "PrivacyPolicy", "TermsConditions", "DisableAccount" -> "Profile"
        "AboutApp" -> "Settings"
        "Detail" -> "Categories"
        "CategoryFeature" -> "Detail"
        else -> null
    }
    BackHandler(enabled = backTarget != null) {
        val target = backTarget ?: return@BackHandler
        if (page == "EditProfile") authViewModel.clearProfileError()
        if (target in listOf("Home", "Categories", "Downloads", "Profile")) selectedTab = target
        page = target
    }

    when (page) {

        "Splash" -> SplashScreen()

        "Welcome" -> WelcomeScreen(
            onLogin = { page = "Login" },
            onRegister = { page = "Register" }
        )

        "Login" -> LoginScreen(
            onLoginSuccess = {
                page = "Home"
                selectedTab = "Home"
            },
            onRegister = { page = "Register" },
            onBack = { page = "Welcome" }
        )

        "Register" -> RegisterScreen(
            onRegisterSuccess = {
                page = "Home"
                selectedTab = "Home"
            },
            onLogin = { page = "Login" },
            onBack = { page = "Welcome" }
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
                    page = target
                    // Only real bottom-nav tabs may become the selected tab;
                    // sub-pages like "PersonalDetails" keep the "Profile" tab.
                    if (target in listOf("Home", "Categories", "Downloads", "Profile")) {
                        selectedTab = target
                    }
                },
                onProfileName = studentName,
                onProfileEmail = studentEmail,
                savedMaterials = savedMaterials,
                onOpenCategory = {
                    selectedCategory = it
                    page = "Detail"
                },
                onLogout = {
                    authViewModel.logout()
                    page = "Welcome"
                    selectedTab = "Home"
                }
            )
        }

        "Settings" -> SettingsScreen(
            onOpenPage = { page = it },
            onBack = { page = "Profile" },
            onLogout = {
                authViewModel.logout()
                page = "Welcome"
                selectedTab = "Home"
            }
        )

        "Notifications" -> NotificationsScreen {
            page = "Home"
            selectedTab = "Home"
        }

        "Detail" -> CategoryDetailScreen(
            title = selectedCategory,
            onOpenFeature = { feature ->
                selectedFeature = feature
                page = "CategoryFeature"
            },
            onBack = {
                page = "Categories"
                selectedTab = "Categories"
            }
        )

        "CategoryFeature" -> if (selectedCategory == "Exam Test" && selectedFeature == "Practice Test") {
            // Only Exam Test -> Practice Test uses the real backend tests.
            ExamPracticeScreen(onBack = { page = "Detail" })
        } else if (selectedCategory == "Book Test" && selectedFeature == "Practice Test") {
            // Book Test -> Practice Test: AI questions from the chosen book.
            BookPracticeScreen(onBack = { page = "Detail" })
        } else if (selectedCategory == "Current Affairs" &&
            selectedFeature in listOf("Start Learning", "Practice Test", "Study Materials")
        ) {
            // Current Affairs: the published files, to read and to take a test on.
            CurrentAffairsScreen(onBack = { page = "Detail" })
        } else {
            CategoryFeatureScreen(
                category = selectedCategory,
                feature = selectedFeature,
                completedLessons = completedLessons,
                quizScores = quizScores,
                savedMaterials = savedMaterials,
                onBack = { page = "Detail" }
            )
        }

        "PersonalDetails" -> PersonalDetailsScreen(
            name = studentName, email = studentEmail, mobile = studentMobile,
            district = studentDistrict, state = studentState,
            onBack = { page = "Profile" },
            onEdit = { page = "EditProfile" }
        )

        "EditProfile" -> {
            val profileSaving by authViewModel.profileSaving.collectAsState()
            val profileError by authViewModel.profileError.collectAsState()
            EditProfileScreen(
                initialName = studentName, initialEmail = studentEmail,
                initialMobile = studentMobile, initialDistrict = studentDistrict,
                initialState = studentState,
                saving = profileSaving,
                serverError = profileError,
                onBack = {
                    authViewModel.clearProfileError()
                    page = "Profile"
                },
                onSave = { name, mobile, district, stateValue ->
                    // Saved on the server; local fields update from the returned profile.
                    authViewModel.updateProfile(name, mobile, district, stateValue) {
                        page = "PersonalDetails"
                    }
                }
            )
        }

        "HelpSupport" -> HelpSupportScreen(onBack = { page = "Profile" })
        "PrivacyPolicy" -> LegalInfoScreen(title = "Privacy Policy", onBack = { page = "Profile" })
        "TermsConditions" -> LegalInfoScreen(title = "Terms & Conditions", onBack = { page = "Profile" })
        "AboutApp" -> LegalInfoScreen(title = "About YTDS EDU TECH", onBack = { page = "Settings" })

        "DisableAccount" -> DisableAccountScreen(
            onBack = { page = "Profile" },
            onConfirm = {
                authViewModel.logout()
                page = "Welcome"
                selectedTab = "Home"
            }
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
                "YTDS EDU TECH",
                color = White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                "YOUR FUTURE, OUR MISSION",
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
                "Loading your learning experience...",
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
                "YTDS EDU TECH",
                color = White,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                "YOUR FUTURE, OUR MISSION",
                color = Cyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(35.dp))

            Text(
                "Learn Without Limits.",
                color = White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Learn • Practice • Achieve",
                color = Color(0xFFB8CEFF),
                fontSize = 15.sp
            )

            Spacer(Modifier.height(55.dp))

            PremiumButton("LOGIN", onLogin)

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
                    "CREATE ACCOUNT",
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(45.dp))

            Text(
                "POWERED BY YTDS EDU TECH",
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
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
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
    onLoginSuccess: () -> Unit,
    onRegister: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val authViewModel: AuthViewModel = viewModel {
        AuthViewModel(AuthRepository(RetrofitClient.apiService, context.applicationContext))
    }

    var email by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }

    val loginLoading by authViewModel.loginLoading.collectAsState()
    val loginError by authViewModel.loginError.collectAsState()
    val loginOtpSent by authViewModel.loginOtpSent.collectAsState()
    val loginSuccess by authViewModel.loginSuccess.collectAsState()

    LaunchedEffect(loginSuccess) {
        if (loginSuccess) {
            onLoginSuccess()
        }
    }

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
                Text("← Back", color = Cyan)
            }

            AppLogo()

            Spacer(Modifier.height(14.dp))

            Text(
                "YTDS EDU TECH",
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text("Your Learning Partner", color = SoftBlue)

            Spacer(Modifier.height(28.dp))

            PremiumAuthCard {

                Text(
                    "Welcome Back!",
                    color = Navy,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "Login to continue learning",
                    color = Muted,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(22.dp))

                PremiumField(
                    email,
                    { email = it },
                    "Email Address"
                )

                Spacer(Modifier.height(13.dp))

                if (!loginOtpSent) {

                    PremiumButton(
                        "SEND LOGIN OTP",
                        {
                            authViewModel.sendLoginOTP(email)
                        },
                        android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() && !loginLoading
                    )

                } else {

                    PremiumField(
                        otp,
                        { otp = it.filter { c -> c.isDigit() }.take(10) },
                        "Enter OTP from email"
                    )

                    Spacer(Modifier.height(10.dp))

                    PremiumButton(
                        "VERIFY OTP",
                        {
                            authViewModel.verifyLoginOTP(email, otp)
                        },
                        otp.length >= 6 && !loginLoading
                    )

                    TextButton(
                        onClick = { authViewModel.sendLoginOTP(email) },
                        enabled = !loginLoading
                    ) {
                        Text("Resend code", color = RoyalBlue)
                    }
                }

                if (loginError != null && loginError!!.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        loginError!!,
                        color = Color.Red,
                        fontSize = 12.sp
                    )
                }

                TextButton(
                    onClick = onRegister,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Don't have an account? Register",
                        color = RoyalBlue
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Text(
                "Learn • Practice • Achieve",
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
    onRegisterSuccess: () -> Unit,
    onLogin: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val authViewModel: AuthViewModel = viewModel {
        AuthViewModel(AuthRepository(RetrofitClient.apiService, context.applicationContext))
    }

    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var district by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var resendCooldown by remember { mutableIntStateOf(0) }

    val regLoading by authViewModel.registrationLoading.collectAsState()
    val regError by authViewModel.registrationError.collectAsState()
    val regSuccess by authViewModel.registrationSuccess.collectAsState()
    val otpSent by authViewModel.otpSent.collectAsState()
    val resendLoading by authViewModel.resendLoading.collectAsState()
    val resendSuccess by authViewModel.resendSuccess.collectAsState()

    // Cooldown timer effect
    LaunchedEffect(resendCooldown) {
        if (resendCooldown > 0) {
            delay(1000)
            resendCooldown -= 1
        }
    }

    LaunchedEffect(regSuccess) {
        if (regSuccess) {
            onRegisterSuccess()
        }
    }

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
                Text("← Back", color = Cyan)
            }

            AppLogo(70.dp)

            Spacer(Modifier.height(12.dp))

            Text(
                "Create Account",
                fontSize = 27.sp,
                color = White,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Join our learning community",
                color = SoftBlue
            )

            Spacer(Modifier.height(20.dp))

            PremiumAuthCard {

                if (!otpSent) {
                    Text(
                        "Personal Details",
                        color = Navy,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "Fill in your information",
                        color = Muted,
                        fontSize = 13.sp
                    )

                    Spacer(Modifier.height(17.dp))

                    PremiumField(name, { name = it }, "Full Name")

                    Spacer(Modifier.height(11.dp))

                    PremiumField(mobile, {
                        mobile = it.filter { c -> c.isDigit() }.take(10)
                    }, "Mobile Number")

                    Spacer(Modifier.height(11.dp))

                    PremiumField(email, { email = it }, "Email Address")

                    Spacer(Modifier.height(11.dp))

                    PremiumField(state, { state = it }, "State")

                    Spacer(Modifier.height(11.dp))

                    PremiumField(district, { district = it }, "District")

                    Spacer(Modifier.height(11.dp))

                    PremiumField(password, { password = it }, "Password", true)

                    Spacer(Modifier.height(11.dp))

                    PremiumField(confirm, { confirm = it }, "Confirm Password", true)

                    Spacer(Modifier.height(18.dp))

                    PremiumButton(
                        "SEND EMAIL OTP",
                        {
                            authViewModel.register(
                                fullName = name,
                                mobileNumber = mobile,
                                email = email,
                                district = district,
                                state = state,
                                password = password,
                                confirmPassword = confirm
                            )
                        },
                        name.isNotBlank() &&
                            mobile.length == 10 &&
                            android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() &&
                            district.isNotBlank() &&
                            state.isNotBlank() &&
                            password.isNotBlank() &&
                            password == confirm &&
                            !regLoading
                    )

                } else {

                    Text(
                        "Email Verification",
                        color = Navy,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )

                    Spacer(Modifier.height(8.dp))

                    Text(
                        "Please enter the OTP sent to\n$email",
                        color = Muted,
                        fontSize = 13.sp
                    )

                    Spacer(Modifier.height(18.dp))

                    PremiumField(
                        otp,
                        { otp = it.filter { c -> c.isDigit() }.take(10) },
                        "Enter OTP from email"
                    )

                    Spacer(Modifier.height(14.dp))

                    PremiumButton(
                        "VERIFY OTP",
                        {
                            authViewModel.verifyOTP(email, otp)
                        },
                        otp.length >= 6 && !regLoading
                    )

                    Spacer(Modifier.height(14.dp))

                    OutlinedButton(
                        onClick = {
                            if (resendCooldown == 0 && !resendLoading) {
                                authViewModel.resendOTP(email)
                            }
                        },
                        enabled = resendCooldown == 0 && !resendLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Text(
                            if (resendLoading) "Resending..." else if (resendCooldown > 0) "Resend Code in ${resendCooldown}s" else "Resend Code",
                            fontWeight = FontWeight.Bold,
                            color = if (resendCooldown == 0 && !resendLoading) RoyalBlue else Muted
                        )
                    }

                    // Trigger cooldown upon successful resend
                    LaunchedEffect(resendSuccess) {
                        if (resendSuccess) {
                            resendCooldown = 60
                        }
                    }
                }

                if (regError != null && regError!!.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        regError!!,
                        color = Color.Red,
                        fontSize = 12.sp
                    )
                }

                if (!otpSent && password.isNotEmpty() &&
                    confirm.isNotEmpty() &&
                    password != confirm
                ) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Passwords do not match",
                        color = Color.Red,
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(18.dp))

                TextButton(
                    onClick = onLogin,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Already registered? Login", color = RoyalBlue)
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

// --------------------------------------------------
// FORGOT PASSWORD
// --------------------------------------------------

// --------------------------------------------------
// CATEGORY DATA
// --------------------------------------------------

data class LearningCategory(
    val name: String,
    val icon: String,
    val color: Color,
    val description: String
)

val learningCategories = listOf(

    LearningCategory(
        "Test Pass", "🎫", RoyalBlue,
        "Practice tests and test pass packages"
    ),

    LearningCategory(
        "Exam Test", "📝", Purple,
        "Prepare for competitive examinations"
    ),

    LearningCategory(
        "Book Test", "📚", Teal,
        "Learn through book-based tests"
    ),

    LearningCategory(
        "Current Affairs", "🌍", Orange,
        "Daily national and international updates"
    ),

    LearningCategory(
        "NCERT Test", "📖", Cyan,
        "NCERT subject-wise practice"
    ),

    LearningCategory(
        "Previous Year Papers", "📄", Pink,
        "Previous year question papers"
    ),

    LearningCategory(
        "Paid PDFs", "💎", Purple,
        "Premium study materials"
    ),

    LearningCategory(
        "Free PDFs", "📥", Teal,
        "Free learning resources"
    ),

    LearningCategory(
        "General Knowledge", "🧠", Orange,
        "Improve general knowledge"
    ),

    LearningCategory(
        "Mathematics", "➗", RoyalBlue,
        "Mathematics practice and learning"
    ),

    LearningCategory(
        "Science", "🔬", Cyan,
        "Science topics and practice"
    ),

    LearningCategory(
        "Reasoning", "🧩", Purple,
        "Logical reasoning practice"
    ),

    LearningCategory(
        "English", "🔤", Pink,
        "English grammar and vocabulary"
    ),

    LearningCategory(
        "Hindi", "अ", Orange,
        "Hindi language practice"
    ),

    LearningCategory(
        "Computer Knowledge", "💻", Teal,
        "Computer fundamentals and IT"
    ),

    LearningCategory(
        "Mock Test", "🏆", RoyalBlue,
        "Full-length mock examinations"
    ),

    LearningCategory(
        "Daily Quiz", "⚡", Orange,
        "Daily quick quizzes"
    ),

    LearningCategory(
        "Scholarship Test", "🎓", Purple,
        "Scholarship examination practice"
    ),

    LearningCategory(
        "Job Preparation", "💼", Teal,
        "Preparation for job examinations"
    ),

    LearningCategory(
        "Study Notes", "📒", Pink,
        "Important study notes"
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
    onOpenCategory: (String) -> Unit,
    onLogout: () -> Unit
) {

    Scaffold(
        containerColor = Navy,

        bottomBar = {

            NavigationBar(
                containerColor = Color(0xFF17264E)
            ) {

                val tabs = listOf(
                    "Home",
                    "Categories",
                    "Downloads",
                    "Profile"
                )

                tabs.forEach { tab ->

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

                        label = { Text(tab, fontSize = 10.sp) },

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
                    studentName = onProfileName,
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
                    onLogout = onLogout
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
    studentName: String,
    onOpenCategory: (String) -> Unit,
    onNotifications: () -> Unit,
    onSeeAll: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var banner by remember { mutableIntStateOf(0) }

    val bannerTitles = listOf(
        "Start Your Learning Journey",
        "Prepare for Your Exams",
        "Learn • Practice • Achieve"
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
                        "YTDS EDU TECH",
                        color = Cyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    // First name from the profile, e.g. "Aniket Underiya" -> "Aniket".
                    val firstName = studentName.trim().substringBefore(" ")
                        .takeIf { it.isNotBlank() && studentName != "Student Name" } ?: "Student"
                    Text(
                        "Hello, $firstName! 👋",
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
                "Search tests, books and subjects"
            )

            Spacer(Modifier.height(18.dp))

            // TEXT BANNER SLIDER
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Crossfade(
                    targetState = banner,
                    animationSpec = tween(700),
                    label = "BannerTransition"
                ) { currentBanner ->

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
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
                                "SPECIAL LEARNING ZONE",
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
                                "Learn • Practice • Achieve",
                                color = White,
                                fontSize = 12.sp
                            )

                            TextButton(
                                onClick = {
                                    banner = (banner + 1) % bannerTitles.size
                                }
                            ) {
                                Text(
                                    "EXPLORE NOW →",
                                    color = White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(11.dp))

                // SLIDE INDICATORS (single row)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Popular Categories",
                    color = White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )

                TextButton(onClick = onSeeAll) {
                    Text(
                        text = "See All",
                        color = Cyan
                    )
                }
            }

            val filteredCategories = learningCategories.filter { category ->
                category.name.contains(search, ignoreCase = true)
            }

            val displayItems = if (search.isBlank()) {
                filteredCategories.take(8)
            } else {
                filteredCategories
            }

            displayItems.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    pair.forEach { category ->
                        CategoryCard(
                            category,
                            Modifier.weight(1f)
                        ) {
                            onOpenCategory(category.name)
                        }
                    }

                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(15.dp))

            Text(
                text = "More Learning. More Success.",
                color = Cyan,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Explore tests, books and study materials in one place.",
                color = SoftBlue,
                fontSize = 13.sp
            )
        }
    }
}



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
                category.name,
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
                "Explore Categories",
                color = White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Choose your learning area",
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
                        onOpenCategory(category.name)
                    }
                }
            }
        }
    }
}
// --------------------------------------------------
// CATEGORY DETAIL
// --------------------------------------------------

@Composable
fun CategoryDetailScreen(
    title: String,
    onOpenFeature: (String) -> Unit,
    onBack: () -> Unit
) {

    val category = learningCategories.find {
        it.name == title
    }

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text("← Back to Categories", color = Cyan)
            }

            Spacer(Modifier.height(20.dp))

            Text(
                category?.icon ?: "📚",
                fontSize = 55.sp
            )

            Text(
                title,
                color = White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                category?.description ?: "Explore learning materials",
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            listOf("Start Learning", "Practice Test", "Study Materials", "Previous Questions", "My Progress").forEach { option ->
                DetailOption(option) { onOpenFeature(option) }
            }

            Spacer(Modifier.height(20.dp))
            Text("Sample learning content is available locally. Admin-managed content will be connected in a later phase.", color = Cyan, fontSize = 12.sp)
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
                "My Downloads",
                color = Color(0xFF07133D),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Your saved study materials",
                color = Color(0xFF173B24),
                fontSize = 14.sp
            )

            Spacer(Modifier.height(25.dp))

            if (savedMaterials.isEmpty()) {

                Text(
                    "No materials saved yet. Open any category → Study Materials to save a sample item.",
                    color = Color(0xFF063B20),
                    fontSize = 13.sp
                )

            } else {

                savedMaterials.forEach { item ->

                    val parts = item.split("|", limit = 2)

                    DetailOption(
                        "📘 ${parts.getOrNull(1) ?: item} • ${parts.first()}"
                    ) { }
                }

                Text(
                    "Saved items are demo entries, not downloaded PDF files. Real offline files will be connected later.",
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
                "My Profile",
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

            ProfileMenuItem("Personal Details", "👤") {
                onOpenProfilePage("PersonalDetails")
            }

            ProfileMenuItem("Edit Profile", "✏️") {
                onOpenProfilePage("EditProfile")
            }

            ProfileMenuItem("Settings", "⚙️", onSettings)

            ProfileMenuItem("Notifications", "🔔", onNotifications)

            ProfileMenuItem("My Downloads", "⬇️") {
                onOpenProfilePage("Downloads")
            }

            ProfileMenuItem("Help & Support", "💬") {
                onOpenProfilePage("HelpSupport")
            }

            ProfileMenuItem("Privacy Policy", "🔒") {
                onOpenProfilePage("PrivacyPolicy")
            }

            ProfileMenuItem("Terms & Conditions", "📄") {
                onOpenProfilePage("TermsConditions")
            }

            Spacer(Modifier.height(15.dp))

            // Logout button - same as before
            PremiumButton(
                "LOGOUT",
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
                    "DISABLE ACCOUNT",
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

    var darkMode by remember { mutableStateOf(true) }
    var notifications by remember { mutableStateOf(true) }
    var selectedLanguage by remember { mutableStateOf("English") }

    AppBackground {

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text("← Back", color = Cyan)
            }

            Text(
                "Settings ⚙️",
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Manage your app preferences",
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            SettingRow(
                "Dark Mode",
                "Change app appearance",
                darkMode
            ) {
                darkMode = it
            }

            SettingRow(
                "Notifications",
                "Receive app notifications",
                notifications
            ) {
                notifications = it
            }

            Spacer(Modifier.height(22.dp))

            Text(
                "Language",
                color = White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                RadioButton(
                    selected = selectedLanguage == "English",
                    onClick = {
                        selectedLanguage = "English"
                    },
                    colors = RadioButtonDefaults.colors(
                        selectedColor = Cyan,
                        unselectedColor = White
                    )
                )

                Text("English", color = White)

                Spacer(Modifier.width(20.dp))

                RadioButton(
                    selected = selectedLanguage == "Hindi",
                    onClick = {
                        selectedLanguage = "Hindi"
                    },
                    colors = RadioButtonDefaults.colors(
                        selectedColor = Cyan,
                        unselectedColor = White
                    )
                )

                Text("Hindi", color = White)
            }

            Spacer(Modifier.height(20.dp))

            ProfileMenuItem("Privacy Policy", "🔒") { onOpenPage("PrivacyPolicy") }

            ProfileMenuItem("Terms & Conditions", "📄") { onOpenPage("TermsConditions") }

            ProfileMenuItem("About YTDS EDU TECH", "ℹ️") { onOpenPage("AboutApp") }

            Spacer(Modifier.height(25.dp))

            PremiumButton("LOGOUT", onLogout)
        }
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
                Text("← Back", color = Cyan)
            }

            Text(
                "Notifications 🔔",
                color = White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(20.dp))

            DetailOption("Welcome to YTDS EDU TECH") {}

            DetailOption("New tests will appear here") {}

            DetailOption("Study material updates will appear here") {}

            Spacer(Modifier.height(20.dp))

            Text(
                "You are all caught up!",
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
                "Disable Account",
                color = White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(15.dp))

            Text(
                "Are you sure you want to disable your account?",
                color = SoftBlue
            )

            Spacer(Modifier.height(25.dp))

            PremiumButton(
                "CONTINUE",
                { showDialog = true }
            )

            TextButton(onClick = onBack) {
                Text("Cancel", color = Cyan)
            }
        }
    }

    if (showDialog) {

        AlertDialog(
            onDismissRequest = {
                showDialog = false
            },

            title = {
                Text("Confirm Account Disable")
            },

            text = {
                Text(
                    "Account disabling is not available yet. You will be logged out of this device."
                )
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                        onConfirm()
                    }
                ) {
                    Text("Continue")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                    }
                ) {
                    Text("Cancel")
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
        Text(value.ifBlank { "Not provided" }, color = White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PersonalDetailsScreen(name: String, email: String, mobile: String, district: String, state: String, onBack: () -> Unit, onEdit: () -> Unit) {
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text("← Back", color = Cyan) }
            Text("Personal Details", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F)), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp)) {
                    InfoLine("Full Name", name); InfoLine("Email Address", email)
                    InfoLine("Mobile Number", mobile); InfoLine("District", district); InfoLine("State", state)
                }
            }
            Spacer(Modifier.height(18.dp))
            PremiumButton("EDIT DETAILS", onEdit)
            Text("Your details are saved to your YTDS EDU TECH account.", color = Cyan, fontSize = 12.sp)
        }
    }
}

@Composable
fun EditProfileScreen(initialName: String, initialEmail: String, initialMobile: String, initialDistrict: String, initialState: String, saving: Boolean, serverError: String?, onBack: () -> Unit, onSave: (String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var mobile by remember { mutableStateOf(initialMobile) }
    var district by remember { mutableStateOf(initialDistrict) }
    var stateValue by remember { mutableStateOf(initialState) }
    var message by remember { mutableStateOf("") }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text("← Back", color = Cyan) }
            Text("Edit Profile", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            PremiumAuthCard {
                PremiumField(name, { name = it }, "Full Name"); Spacer(Modifier.height(10.dp))
                // Email is the login identity: shown, but not editable.
                PremiumField(initialEmail, { }, "Email Address (cannot be changed)"); Spacer(Modifier.height(10.dp))
                PremiumField(mobile, { mobile = it.filter(Char::isDigit).take(10) }, "Mobile Number"); Spacer(Modifier.height(10.dp))
                PremiumField(district, { district = it }, "District"); Spacer(Modifier.height(10.dp))
                PremiumField(stateValue, { stateValue = it }, "State"); Spacer(Modifier.height(15.dp))
                val shownError = message.ifBlank { serverError.orEmpty() }
                if (shownError.isNotBlank()) Text(shownError, color = Color.Red, fontSize = 12.sp)
                PremiumButton(if (saving) "SAVING..." else "SAVE CHANGES", {
                    message = when {
                        name.isBlank() || district.isBlank() || stateValue.isBlank() -> "Name, district and state are required"
                        mobile.length != 10 -> "Enter a 10-digit mobile number"
                        else -> ""
                    }
                    if (message.isEmpty()) onSave(name.trim(), mobile.trim(), district.trim(), stateValue.trim())
                }, !saving)
            }
        }
    }
}

@Composable
fun HelpSupportScreen(onBack: () -> Unit) {
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text("← Back", color = Cyan) }
            Text("Help & Support", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(15.dp))
            Text("Frequently Asked Questions", color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            listOf("How do I start learning?" to "Open any category and select Start Learning.", "How do I attempt a test?" to "Open a category and select Practice Test.", "Where are saved materials?" to "Open My Downloads from your profile.", "Will my progress sync?" to "Progress is stored only in the current app session until backend sync is added.").forEach { (q, a) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))) {
                    Column(Modifier.padding(14.dp)) { Text(q, color = White, fontWeight = FontWeight.Bold); Text(a, color = SoftBlue, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(18.dp)); Text("Send a message", color = White, fontWeight = FontWeight.Bold)
            PremiumField(subject, { subject = it }, "Subject"); Spacer(Modifier.height(10.dp))
            PremiumField(message, { message = it }, "Your message")
            Spacer(Modifier.height(12.dp)); PremiumButton("SUBMIT MESSAGE", { sent = subject.isNotBlank() && message.isNotBlank() })
            if (sent) Text("Your message is recorded for this demo session. Online support submission will be enabled with backend integration.", color = Cyan, fontSize = 12.sp)
        }
    }
}

@Composable
fun LegalInfoScreen(title: String, onBack: () -> Unit) {
    val paragraphs = when (title) {
        "Privacy Policy" -> listOf("This is a draft privacy notice for the demo app and must be reviewed and replaced with the organisation's approved policy before public release.", "The current demo stores profile edits and learning activity locally in app memory. No online account database or cloud synchronisation is connected in this phase.", "When backend services are added, the app should clearly explain what information is collected, why it is used, how long it is retained, and how users can request access or deletion.")
        "Terms & Conditions" -> listOf("This is a sample terms document for development review, not final legal advice.", "Use the app for personal learning and exam preparation. Do not misuse the service, attempt unauthorised access, or redistribute materials without permission.", "Learning materials, tests, account services, payments and refunds, if introduced, will be governed by the final terms published by YTDS EDU TECH.", "The final terms should identify the organisation, support contact, applicable law and dispute process before public launch.")
        else -> listOf("YTDS EDU TECH is a learning app concept designed to bring learning, practice tests, study materials, previous questions and progress tracking together.", "This build uses sample/local content. Admin Panel and backend integration are planned for a later phase.")
    }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text("← Back", color = Cyan) }
            Text(title, color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            paragraphs.forEach { paragraph ->
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))) {
                    Text(paragraph, Modifier.padding(16.dp), color = White, fontSize = 14.sp)
                }
            }
            if (title != "About YTDS EDU TECH") Text("DRAFT — obtain legal review and publish the approved policy before release.", color = Orange, fontSize = 12.sp)
        }
    }
}

// --------------------------------------------------
// CATEGORY FEATURES: LOCAL DEMO LEARNING CONTENT
// --------------------------------------------------
@Composable
fun CategoryFeatureScreen(category: String, feature: String, completedLessons: MutableList<String>, quizScores: MutableMap<String, Int>, savedMaterials: MutableList<String>, onBack: () -> Unit) {
    val lessons = listOf(
        "Introduction and basics",
        "Important concepts",
        "Key facts and definitions",
        "Revision and practice"
    )
    val questions = listOf(
        "Which is the best way to improve in this subject?" to listOf(
            "Regular study and practice",
            "Avoid revision",
            "Skip tests",
            "Study only once"
        ),
        "What should you do after attempting a test?" to listOf(
            "Review mistakes",
            "Ignore the result",
            "Close the app",
            "Skip weak topics"
        ),
        "Which habit supports better learning?" to listOf(
            "Daily revision",
            "No planning",
            "Avoid questions",
            "Last-minute only"
        )
    )
    var selectedAnswers by remember(
        category,
        feature
    ) { mutableStateOf(List(questions.size) { -1 }) }
    var submitted by remember(category, feature) { mutableStateOf(false) }
    var openedLesson by remember(category, feature) { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text("← Back to $category", color = Cyan) }
            Text(category, color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(feature, color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            when (feature) {
                "Start Learning" -> {
                    Text("Choose a lesson to study", color = SoftBlue)
                    lessons.forEach { lesson ->
                        DetailOption(if (completedLessons.contains("$category|$lesson")) "✓ $lesson" else lesson) {
                            openedLesson = lesson
                        }
                    }
                    if (openedLesson.isNotBlank()) {
                        Card(
                            Modifier.fillMaxWidth().padding(top = 10.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    openedLesson,
                                    color = White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Study the key ideas, make short notes, and revise this topic regularly. This is sample lesson text for $category; the Admin Panel will later provide the official chapter content.",
                                    color = SoftBlue
                                )
                                Spacer(Modifier.height(12.dp))
                                PremiumButton(
                                    "MARK AS COMPLETED",
                                    {
                                        if (!completedLessons.contains("$category|$openedLesson")) completedLessons.add(
                                            "$category|$openedLesson"
                                        ); info = "Lesson marked completed"
                                    })
                            }
                        }
                    }
                    if (info.isNotBlank()) Text(info, color = Cyan)
                }

                "Practice Test" -> {
                    Text("Sample practice quiz • ${questions.size} questions", color = SoftBlue)
                    questions.forEachIndexed { index, q ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    "Q${index + 1}. ${q.first}",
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
                    PremiumButton(if (submitted) "RETRY TEST" else "SUBMIT TEST", {
                        if (submitted) {
                            submitted = false; selectedAnswers = List(questions.size) { -1 }
                        } else {
                            val score = selectedAnswers.count { it == 0 }; quizScores[category] =
                                score; submitted = true
                        }
                    }, submitted || selectedAnswers.all { it >= 0 })
                    if (submitted) Text(
                        "Your score: ${quizScores[category] ?: 0} / ${questions.size}",
                        color = Cyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                "Study Materials" -> {
                    listOf(
                        "Quick Revision Notes",
                        "Important Concepts Sheet",
                        "Practice Worksheet"
                    ).forEach { material ->
                        DetailOption("📘 $material") {
                            if (!savedMaterials.contains("$category|$material")) savedMaterials.add(
                                "$category|$material"
                            ); info = "$material saved to My Downloads (demo)"
                        }
                    }
                    Text(
                        "Tap a material to save it to My Downloads. These are sample entries; actual PDF files will be added through Admin Panel.",
                        color = SoftBlue,
                        fontSize = 12.sp
                    )
                    if (info.isNotBlank()) Text(info, color = Cyan)
                }

                "Previous Questions" -> {
                    listOf(
                        "Which topic should be revised first?" to "Start with fundamentals and frequently tested concepts.",
                        "How can previous papers help?" to "They help identify question patterns and important topics.",
                        "What should be done after solving a paper?" to "Check answers and revise every incorrect response."
                    ).forEachIndexed { i, qa ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF25477F))
                        ) {
                            Column(Modifier.padding(15.dp)) {
                                Text(
                                    "Q${i + 1}. ${qa.first}",
                                    color = White,
                                    fontWeight = FontWeight.Bold
                                ); Text("Answer: ${qa.second}", color = SoftBlue, fontSize = 13.sp)
                            }
                        }
                    }
                    Text(
                        "Sample practice questions, not official previous-year papers.",
                        color = Orange,
                        fontSize = 12.sp
                    )
                }

                "My Progress" -> {
                    val done = lessons.count { completedLessons.contains("$category|$it") }
                    val score = quizScores[category]
                    Text(
                        "Lessons completed: $done / ${lessons.size}",
                        color = White,
                        fontSize = 18.sp
                    )
                    LinearProgressIndicator(
                        progress = { done.toFloat() / lessons.size },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        color = Cyan
                    )
                    Text("Latest practice test score: ${score?.let { "$it / ${questions.size}" } ?: "Not attempted yet"}",
                        color = SoftBlue)
                    Text(
                        "Progress is currently held in app memory for this demo session.",
                        color = Orange,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Demo content for $category. Real content will be managed from the Admin Panel in a later phase.",
                color = SoftBlue,
                fontSize = 11.sp
            )
        }
    }
}