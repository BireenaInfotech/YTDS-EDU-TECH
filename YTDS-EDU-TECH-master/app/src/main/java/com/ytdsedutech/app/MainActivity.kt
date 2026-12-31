package com.ytdsedutech.app
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.ui.viewmodel.AuthViewModel
import com.ytdsedutech.app.domain.model.FreePdfItem
import com.ytdsedutech.app.domain.model.PaidPdfItem
import androidx.compose.ui.geometry.Offset
import android.os.Bundle
import android.content.Context
import androidx.core.view.WindowCompat
import com.ytdsedutech.app.ui.theme.YTDSEDUTECHTheme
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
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


private val RoyalBlue = Color(0xFF287BFF)
private val Purple = Color(0xFF8A3FFC)

private val Cyan = Color(0xFF27D9FF)
private val Teal = Color(0xFF287BFF)
private val Orange = Color(0xFF8A3FFC)
private val Pink = Color(0xFF8A3FFC)

private val White = Color.White

private val GlossyGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF00C6FF),
        Color(0xFF287BFF),
        Color(0xFF8A3FFC),
        Color(0xFFB34DFF)
    )
)

// --------------------------------------------------
// MAIN ACTIVITY
// --------------------------------------------------

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appearance = getSharedPreferences("appearance", Context.MODE_PRIVATE)
        setContent {
            var darkMode by remember { mutableStateOf(appearance.getBoolean("dark_mode", true)) }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkMode
                    isAppearanceLightNavigationBars = !darkMode
                }
            }
            YTDSEDUTECHTheme(darkTheme = darkMode) {
                val sheet = remember { lazy { ImageBitmap.imageResource(resources, R.drawable.study_icons) } }
                CompositionLocalProvider(LocalStudySheet provides sheet) {
                    YTDSApp(
                        darkMode = darkMode,
                        onDarkModeChange = { enabled ->
                            darkMode = enabled
                            appearance.edit().putBoolean("dark_mode", enabled).apply()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AppBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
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
fun YTDSApp(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {

    var backStack by rememberSaveable { mutableStateOf(arrayListOf("Splash")) }
    val page = backStack.last()
    val goBack: () -> Unit = {
        if (backStack.size > 1) backStack = ArrayList(backStack.dropLast(1))
    }
    fun resetTo(target: String) {
        backStack = arrayListOf(target)
    }
    fun navigateTo(target: String) {
        val existing = backStack.indexOf(target)
        backStack = if (existing >= 0) {
            ArrayList(backStack.take(existing + 1))
        } else {
            ArrayList(backStack + target)
        }
    }

    var selectedCategory by rememberSaveable { mutableStateOf("") }
    var selectedFeature by rememberSaveable { mutableStateOf("") }
    var selectedFreePdf by remember { mutableStateOf<FreePdfItem?>(null) }
    var selectedPaidPdf by remember { mutableStateOf<PaidPdfItem?>(null) }
    var selectedPdfUrl by rememberSaveable { mutableStateOf("") }
    var selectedPdfTitle by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current.applicationContext
    val auth: AuthViewModel = viewModel {
        AuthViewModel(AuthRepository(RetrofitClient.apiService, context))
    }
    val profile by auth.profile.collectAsStateWithLifecycle()
    // Kept on the device, for when the server cannot be reached.
    val savedName by auth.userFullName.collectAsStateWithLifecycle()
    val savedEmail by auth.userEmail.collectAsStateWithLifecycle()
    val studentName = profile?.full_name ?: savedName
    val studentEmail = profile?.email ?: savedEmail.orEmpty()
    // Edit Profile intercepts Back to handle unsaved changes before calling goBack.
    BackHandler(enabled = backStack.size > 1 && (page != "EditProfile" || profile == null), onBack = goBack)
    fun openAuth(target: String) {
        auth.resetForms()
        navigateTo(target)
    }
    fun logout(target: String = "Welcome") {
        auth.logout()
        resetTo(target)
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
            val loggedIn = async { auth.startSession() }
            delay(1200)
            resetTo(target = "Home")
        } else if (page !in listOf("Welcome", "Login", "Register") && profile == null) {
            // Android restarted the app on an inner page: check the session again.
            if (!auth.startSession()) resetTo("Welcome")
        }
    }

    when (page) {

        "Splash" -> SplashScreen()

        "Welcome" -> WelcomeScreen(
            onLogin = { openAuth("Login") },
            onRegister = { openAuth("Register") }
        )

        "Login" -> LoginScreen(
            auth = auth,
            onLogin = { resetTo("Home") },
            onRegister = { openAuth("Register") },
            onBack = goBack
        )

        "Register" -> RegisterScreen(
            auth = auth,
            onRegister = { resetTo("Home") },
            onLogin = { openAuth("Login") },
            onBack = goBack
        )

        "Home", "Categories", "Downloads", "Profile" -> {

            MaterialTheme(colorScheme = studyPreviewColors(MaterialTheme.colorScheme, darkMode)) {
                MainAppScreen(
                    selectedTab = page,
                    recentCategory = selectedCategory,
                    completed = completedLessons,
                    openFeature = { id, feature ->
                        if (id == "Free PDFs") { navigateTo("FreePdfList") }
                        else if (id == "Paid PDFs") { navigateTo("PaidPdfList") }
                        else {
                            selectedCategory = id
                            selectedFeature = feature
                            navigateTo("Detail")
                            navigateTo("CategoryFeature")
                        }
                    },
                    onTabChange = { tab ->
                        if (tab != page) {
                            backStack = if (tab == "Home") arrayListOf("Home") else arrayListOf("Home", tab)
                        }
                    },
                    onOpenPage = { target ->
                        if (target == "Welcome") logout() else navigateTo(target)
                    },
                    onOpenProfilePage = { navigateTo(it) },
                    onProfileName = studentName ?: defaultStudentName,
                    onProfileEmail = studentEmail,
                    savedMaterials = savedMaterials,
                    onOpenCategory = { categoryId ->
                        when (categoryId) {
                            "Free PDFs" -> {
                                selectedFreePdf = null
                                selectedPaidPdf = null
                                navigateTo("FreePdfList")
                            }
                            "Paid PDFs" -> {
                                selectedFreePdf = null
                                selectedPaidPdf = null
                                navigateTo("PaidPdfList")
                            }
                            else -> {
                                selectedCategory = categoryId
                                navigateTo("Detail")
                            }
                        }
                    }
                )
            }
        }

        "Settings" -> SettingsScreen(
            darkMode = darkMode,
            onDarkModeChange = onDarkModeChange,
            onOpenPage = { navigateTo(it) },
            onBack = goBack,
            onLogout = { logout() }
        )

        "Notifications" -> NotificationsScreen(onBack = goBack)

        "Detail" -> CategoryDetailScreen(
            categoryId = selectedCategory,
            onOpenFeature = { feature ->
                selectedFeature = feature
                navigateTo("CategoryFeature")
            },
            onBack = goBack
        )

        "CategoryFeature" -> {
            val kind = practiceKindFor(selectedCategory, selectedFeature)
            val progressKind = practiceKindFor(selectedCategory, "Practice Test")
                .takeIf { selectedFeature == "My Progress" }
            if (progressKind != null) {
                ProgressScreen(
                    kind = progressKind,
                    categoryId = selectedCategory,
                    onPractice = { selectedFeature = "Practice Test" },
                    category = localizedCategoryTitle(selectedCategory),
                    onBack = goBack,
                    onLogin = { logout("Login") }
                )
            } else if (kind != null) {
                PracticeTestScreen(
                    kind = kind,
                    category = localizedCategoryTitle(selectedCategory),
                    onBack = goBack,
                    onLogin = { logout("Login") }
                )
            } else {
                CategoryFeatureScreen(
                    category = selectedCategory,
                    feature = selectedFeature,
                    completedLessons = completedLessons,
                    quizScores = quizScores,
                    savedMaterials = savedMaterials,
                    onBack = goBack
                )
            }
        }

        "PersonalDetails" -> PersonalDetailsScreen(
            name = studentName ?: defaultStudentName, email = studentEmail, mobile = profile?.mobile_number.orEmpty(),
            district = profile?.district.orEmpty(), state = profile?.state.orEmpty(),
            onBack = goBack,
            onEdit = { navigateTo("EditProfile") }
        )

        "EditProfile" -> {
            val current = profile
            val saving by auth.profileSaving.collectAsStateWithLifecycle()
            val profileError by auth.profileError.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) {
                auth.clearProfileError()
                if (current == null) auth.loadProfile()
            }
            // Never edit blanks: saving them would replace the real details.
            if (current == null) {
                AppBackground { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
            } else {
                EditProfileScreen(
                    initialName = current.full_name, email = current.email,
                    initialMobile = current.mobile_number.orEmpty(), initialDistrict = current.district.orEmpty(),
                    initialState = current.state.orEmpty(),
                    saving = saving,
                    serverError = profileError,
                    onBack = goBack,
                    onSave = { name, mobile, district, stateValue ->
                        auth.updateProfile(name, mobile, district, stateValue) {
                            goBack()
                            navigateTo("PersonalDetails")
                        }
                    }
                )
            }
        }

        "HelpSupport" -> HelpSupportScreen(onBack = goBack)
        "PrivacyPolicy" -> LegalInfoScreen(title = R.string.profile_privacy_policy, onBack = goBack)
        "TermsConditions" -> LegalInfoScreen(title = R.string.profile_terms_conditions, onBack = goBack)
        "AboutApp" -> LegalInfoScreen(title = R.string.settings_about, onBack = goBack)

        "DisableAccount" -> DisableAccountScreen(
            onBack = goBack,
            onConfirm = { logout() }
        )

        "FreePdfList" -> FreePdfListScreen(
            onBack = goBack,
            onPreviewPdf = { pdf ->
                selectedPaidPdf = null
                selectedFreePdf = pdf
                selectedPdfUrl = pdf.fileUri
                selectedPdfTitle = pdf.title
                navigateTo("PdfPreview")
            }
        )

        "PaidPdfList" -> PaidPdfListScreen(
            onBack = goBack,
            onPreviewPdf = { pdf ->
                selectedFreePdf = null
                selectedPaidPdf = pdf
                selectedPdfUrl = pdf.fileUri
                selectedPdfTitle = pdf.title
                navigateTo("PdfPreview")
            }
        )

        "PdfPreview" -> {
            val free = selectedFreePdf
            val paid = selectedPaidPdf
            if (free != null) {
                PdfPreviewScreen(
                    title = free.title,
                    description = free.description,
                    category = free.category,
                    fileSize = free.fileSize,
                    uploadDate = free.uploadDate,
                    price = null,
                    isUnlocked = true,
                    onBack = goBack,
                    onOpenFullViewer = { navigateTo("PdfViewer") },
                    onPurchaseClick = {}
                )
            } else if (paid != null) {
                PdfPreviewScreen(
                    title = paid.title,
                    description = paid.description,
                    category = paid.category,
                    fileSize = paid.fileSize,
                    uploadDate = paid.uploadDate,
                    price = paid.price,
                    isUnlocked = false,
                    onBack = goBack,
                    onOpenFullViewer = { navigateTo("PdfViewer") },
                    onPurchaseClick = {}
                )
            } else {
                goBack()
            }
        }

        "PdfViewer" -> PdfViewerScreen(
            pdfUrl = selectedPdfUrl,
            pdfTitle = selectedPdfTitle,
            onBack = goBack
        )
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
    keyboardType: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    isError: Boolean = false
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = isError,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (password) androidx.compose.ui.text.input.KeyboardType.Password else keyboardType
        ),
        trailingIcon = if (password) {
            { TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.auth_hide else R.string.auth_show))
            } }
        } else null,
        visualTransformation = if (password && !visible)
            PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(15.dp)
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
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(25.dp))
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
        shape = RoundedCornerShape(15.dp)
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
    recentCategory: String,
    completed: List<String>,
    openFeature: (String, String) -> Unit,
    onTabChange: (String) -> Unit,
    onOpenPage: (String) -> Unit,
    onOpenProfilePage: (String) -> Unit,
    onProfileName: String,
    onProfileEmail: String,
    savedMaterials: List<String>,
    onOpenCategory: (String) -> Unit
) {

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,

        bottomBar = {

            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {

                val tabs = listOf(
                    Triple("Home", R.string.tab_home, R.drawable.ic_nav_home),
                    Triple("Categories", R.string.tab_categories, R.drawable.ic_nav_categories),
                    Triple("Downloads", R.string.tab_downloads, R.drawable.ic_profile_download),
                    Triple("Profile", R.string.profile_tab, R.drawable.ic_profile_person)
                )

                tabs.forEach { (tab, label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { onTabChange(tab) },
                        icon = { Icon(painterResource(icon), contentDescription = null) },
                        label = {
                            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                        },

                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                    name = onProfileName,
                    recent = recentCategory,
                    completed = completed,
                    lessonCount = sampleLessons.size,
                    openFeature = openFeature,
                    onOpenCategory = onOpenCategory,
                    onNotifications = {
                        onOpenPage("Notifications")
                    },
                    onSeeAll = {
                        onTabChange("Categories")
                    }
                )

                "Categories" -> CategoriesScreen(onOpenCategory)

                "Downloads" -> DownloadsScreen(savedMaterials) { onTabChange("Categories") }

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
                .fillMaxSize().safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.categories_back), color = MaterialTheme.colorScheme.primary)
            }

            Spacer(Modifier.height(20.dp))

            StudyBanner(categoryId, localizedCategoryTitle(categoryId))
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(category?.description ?: R.string.category_default_description),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(25.dp))

            categoryFeatures.forEach { (featureId, title) ->
                DetailOption(stringResource(title)) { onOpenFeature(featureId) }
            }

            Spacer(Modifier.height(20.dp))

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
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {

        Row(
            Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )

            Text(
                "→",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 22.sp
            )
        }
    }
}
// --------------------------------------------------
// DOWNLOADS
// --------------------------------------------------


@Composable
fun DownloadsScreen(savedMaterials: List<String>, onBrowse: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 580.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(stringResource(R.string.profile_downloads), style = type.headlineLarge,
                fontWeight = FontWeight.ExtraBold, color = colors.onBackground)
            Text(stringResource(R.string.downloads_subtitle), color = colors.onSurfaceVariant)
            if (savedMaterials.isEmpty()) {
                Surface(shape = RoundedCornerShape(24.dp), color = colors.surface,
                    border = BorderStroke(1.dp, colors.outlineVariant)) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFFFFE9C8)) {
                            StudyArt(2, Modifier.size(100.dp).padding(10.dp))
                        }
                        Text(stringResource(R.string.downloads_empty_title), style = type.titleLarge,
                            fontWeight = FontWeight.Bold)
                        Button(onClick = onBrowse) { Text(stringResource(R.string.categories_title)) }
                    }
                }
            } else {
                savedMaterials.forEach { item ->
                    val categoryId = item.substringBefore('|')
                    val materialId = item.substringAfter('|')
                    val title = sampleMaterials[materialId]?.let { stringResource(it) } ?: materialId
                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surface) {
                        Row(Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(painterResource(R.drawable.ic_profile_document), null, tint = colors.primary)
                            Column {
                                Text(title, style = type.titleMedium)
                                Text(localizedCategoryTitle(categoryId), color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                Text(stringResource(R.string.downloads_demo_notice), color = colors.onSurfaceVariant,
                    style = type.bodySmall)
            }
        }
    }
}

// --------------------------------------------------
// SETTINGS
// --------------------------------------------------

@Composable
fun SettingsScreen(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    onOpenPage: (String) -> Unit,
    onBack: () -> Unit,
    onLogout: () -> Unit
) {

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
                Text(stringResource(R.string.settings_back), color = MaterialTheme.colorScheme.primary)
            }

            Text(
                stringResource(R.string.settings_title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                stringResource(R.string.settings_description),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(25.dp))

            SettingRow(
                stringResource(R.string.settings_dark_mode),
                stringResource(R.string.settings_dark_mode_description),
                darkMode,
                onDarkModeChange
            )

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
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Row(Modifier.selectableGroup()) {
                LanguageOption("en", R.string.settings_language_english, selectedLanguage)
                Spacer(Modifier.width(12.dp))
                LanguageOption("hi", R.string.settings_language_hindi, selectedLanguage)
            }

            Spacer(Modifier.height(20.dp))

            ProfilePanel {
                ProfileMenuItem(R.string.profile_privacy_policy, R.drawable.ic_profile_shield) {
                    onOpenPage("PrivacyPolicy")
                }
                ProfileMenuItem(R.string.profile_terms_conditions, R.drawable.ic_profile_document) {
                    onOpenPage("TermsConditions")
                }
                ProfileMenuItem(R.string.settings_about, R.drawable.ic_profile_info, last = true) {
                    onOpenPage("AboutApp")
                }
            }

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
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary, unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant)
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurface)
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
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(15.dp)
            )
            .padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Column(Modifier.weight(1f)) {

            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )

            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onChange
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
                Text(stringResource(R.string.settings_back), color = MaterialTheme.colorScheme.primary)
            }

            Text(
                stringResource(R.string.notifications_title),
                color = MaterialTheme.colorScheme.onSurface,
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
                color = MaterialTheme.colorScheme.primary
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
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(15.dp))

            Text(
                stringResource(R.string.disable_account_question),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(25.dp))

            PremiumButton(
                stringResource(R.string.disable_account_continue),
                { showDialog = true }
            )

            TextButton(onClick = onBack) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.primary)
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
fun HelpSupportScreen(onBack: () -> Unit) {
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    AppBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = MaterialTheme.colorScheme.primary) }
            Text(stringResource(R.string.profile_help_support), color = MaterialTheme.colorScheme.onSurface, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(15.dp))
            Text(stringResource(R.string.support_faq), color = MaterialTheme.colorScheme.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val questionsAndAnswers = listOf(
                R.string.support_learning_question to R.string.support_learning_answer,
                R.string.support_test_question to R.string.support_test_answer,
                R.string.support_download_question to R.string.support_download_answer,
                R.string.support_sync_question to R.string.support_sync_answer
            )
            questionsAndAnswers.forEach { (question, answer) ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(stringResource(question), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        Text(stringResource(answer), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp)); Text(stringResource(R.string.support_send_message), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
            PremiumField(subject, { subject = it }, stringResource(R.string.support_subject)); Spacer(Modifier.height(10.dp))
            PremiumField(message, { message = it }, stringResource(R.string.support_message))
            Spacer(Modifier.height(12.dp)); PremiumButton(stringResource(R.string.support_submit), { sent = subject.isNotBlank() && message.isNotBlank() })
            if (sent) Text(stringResource(R.string.support_demo_notice), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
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
            TextButton(onClick = onBack) { Text(stringResource(R.string.settings_back), color = MaterialTheme.colorScheme.primary) }
            Text(stringResource(title), color = MaterialTheme.colorScheme.onSurface, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            paragraphs.forEach { paragraph ->
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Text(stringResource(paragraph), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                }
            }
            if (title != R.string.settings_about) Text(stringResource(R.string.legal_draft_notice), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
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
    AppBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.category_back, categoryTitle), color = MaterialTheme.colorScheme.primary) }
            if (feature == "Study Materials") {
                StudyBanner(category, stringResource(R.string.feature_study_materials))
                PublishedMaterials(category)
                return@Column
            }
            Text(categoryTitle, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(categoryFeatures.getValue(feature)), color = MaterialTheme.colorScheme.onSurface, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            when (feature) {
                "Start Learning" -> {
                    Text(stringResource(R.string.lesson_choose), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    stringResource(sampleLessons.getValue(lessonId)),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    stringResource(R.string.lesson_demo_body, categoryTitle),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    if (lessonCompleted) Text(stringResource(R.string.lesson_completed), color = MaterialTheme.colorScheme.primary)
                }

                "Practice Test" -> {
                    Text(stringResource(R.string.quiz_summary, questions.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    questions.forEachIndexed { index, q ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    stringResource(R.string.quiz_question_number, index + 1, q.first),
                                    color = MaterialTheme.colorScheme.onSurface,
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
                                                selectedColor = MaterialTheme.colorScheme.primary,
                                                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        )
                                        Text(option, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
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
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }



                "Previous Questions" -> {
                    listOf(
                        stringResource(R.string.previous_revision_question) to stringResource(R.string.previous_revision_answer),
                        stringResource(R.string.previous_papers_question) to stringResource(R.string.previous_papers_answer),
                        stringResource(R.string.previous_after_paper_question) to stringResource(R.string.previous_after_paper_answer)
                    ).forEachIndexed { i, qa ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(Modifier.padding(15.dp)) {
                                Text(
                                    stringResource(R.string.quiz_question_number, i + 1, qa.first),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold
                                ); Text(stringResource(R.string.previous_answer, qa.second), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.previous_questions_demo_notice),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }

                "My Progress" -> {
                    val done = sampleLessons.keys.count { "$category|$it" in completedLessons }
                    val score = quizScores[category]
                    Text(
                        stringResource(R.string.progress_lessons, done, sampleLessons.size),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp
                    )
                    LinearProgressIndicator(
                        progress = { done.toFloat() / sampleLessons.size },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    val scoreLabel = if (score == null) {
                        stringResource(R.string.progress_no_score)
                    } else {
                        stringResource(R.string.progress_score_fraction, score, questions.size)
                    }
                    Text(stringResource(R.string.progress_score, scoreLabel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(R.string.progress_demo_notice),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.category_demo_content, categoryTitle),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
        }
    }
}
