package com.ytdsedutech.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp

@Composable
private fun StudySearch(search: String, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = search,
        onValueChange = { change(it) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(stringResource(R.string.home_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_home_search), null) },
        trailingIcon = if (search.isNotEmpty()) {
            {
                IconButton(onClick = { change("") }) {
                    Icon(
                        painterResource(R.drawable.ic_home_clear),
                        stringResource(R.string.home_search_clear)
                    )
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedBorderColor = Color.Transparent,
            unfocusedContainerColor = colors.surfaceContainer
        )
    )
}

private val subjects = listOf("Science", "Mathematics", "General Knowledge", "Reasoning", "English", "Hindi", "Computer Knowledge")
private val resources = listOf("Free PDFs", "Paid PDFs", "Study Notes", "Previous Year Papers")
private val shortcuts = listOf("Mock Test", "Free PDFs", "Science", "Mathematics")
private val bannerColors = listOf(0xFFFFEEC1, 0xFFDDEAFF, 0xFFFFDEDB, 0xFFD1F7F6,
    0xFFFFE1C7, 0xFFCDE8FF, 0xFFD1F6E9, 0xFFE7DAFF,
    0xFFFFF1C7, 0xFFFFDBE6, 0xFFE6DDFF, 0xFFDCE6FF,
    0xFFE3E9FF, 0xFFFFDEDB, 0xFFDDEAFF, 0xFFFFE3CF)

private val peach = Color(0xFFFF8243)
private val pink = Color(0xFFFFC0CB)
private val yellow = Color(0xFFFCE883)
private val teal = Color(0xFF069494)
private val darkTeal = Color(0xFF005B59)
private val tileColors = listOf(yellow, teal, peach, teal, peach, teal, teal, pink,
    yellow, pink, pink, teal, teal, peach, yellow, peach)

private fun tileBackground(index: Int): Color =
    lerp(tileColors[index], Color(0xFFFFFAF3), .65f)

internal fun studyPreviewColors(colors: ColorScheme, dark: Boolean): ColorScheme = colors.copy(
    primary = if (dark) Color(0xFF83DAD4) else darkTeal,
    onPrimary = if (dark) Color(0xFF062C2B) else Color.White,
    primaryContainer = if (dark) Color(0xFF174542) else Color(0xFFC8EAE6),
    onPrimaryContainer = if (dark) Color(0xFFC4F3EE) else Color(0xFF073B38),
    background = if (dark) Color(0xFF111A19) else Color(0xFFFFFAF3),
    surface = if (dark) Color(0xFF182523) else Color(0xFFFFFEFC),
    surfaceContainer = if (dark) Color(0xFF243532) else Color(0xFFF5EBDF),
    surfaceVariant = if (dark) Color(0xFF243532) else Color(0xFFF5EBDF),
    onBackground = if (dark) Color(0xFFF5F1E9) else Color(0xFF242D28),
    onSurface = if (dark) Color(0xFFF5F1E9) else Color(0xFF242D28),
    onSurfaceVariant = if (dark) Color(0xFFC1D1CA) else Color(0xFF4E5D54),
    outline = if (dark) Color(0xFF899F97) else Color(0xFF686F66),
    outlineVariant = if (dark) Color(0xFF40544D) else Color(0xFFDAD5C9)
)

private fun tile(id: String) = when (id) {
    "Daily Quiz" -> 0
    "Mock Test", "Test Pass" -> 1
    "Paid PDFs", "Free PDFs" -> 2
    "Science" -> 5
    "Mathematics" -> 4
    "General Knowledge" -> 6
    "Reasoning" -> 7
    "English", "Book Test" -> 8
    "Hindi", "Study Notes" -> 9
    "NCERT Test" -> 10
    "Computer Knowledge" -> 11
    "Current Affairs", "Previous Year Papers" -> 12
    "Exam Test" -> 13
    "Job Preparation" -> 15
    else -> 3
}

internal val LocalStudySheet = staticCompositionLocalOf<Lazy<ImageBitmap>> {
    error("Missing study illustrations")
}

@Composable
internal fun StudyArt(index: Int, modifier: Modifier) {
    val sheet = LocalStudySheet.current.value
    Canvas(modifier.aspectRatio(1f)) {
        val side = sheet.width / 4
        drawImage(sheet, srcOffset = IntOffset(index % 4 * side + 3, index / 4 * side + 3),
            srcSize = IntSize(side - 6, side - 6),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            blendMode = BlendMode.Multiply, filterQuality = FilterQuality.Medium)
    }
}

@Composable
internal fun StudyBanner(id: String, title: String) {
    val index = if (id == "Science") 3 else tile(id)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.linearGradient(listOf(Color(0xFFE8EFFF), Color(bannerColors[index]))))
        .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Color(0xFF101832),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
        StudyArt(index, Modifier.size(104.dp))
    }
}

@Composable
private fun CategoryTiles(entries: List<LearningCategory>, compact: Boolean, open: (String) -> Unit) {
    val columns = if (compact) 4 else 2
    if (entries.isEmpty()) Text(stringResource(R.string.home_search_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
    entries.chunked(columns).forEach { group ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            group.forEach { entry ->
                val index = if (compact && entry.id == "Science") 3 else tile(entry.id)
                Surface(onClick = { open(entry.id) }, modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (compact) Color.Transparent else tileBackground(index)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StudyArt(index, Modifier.fillMaxWidth(if (compact) 1f else 0.76f)
                            .clip(RoundedCornerShape(16.dp)).background(tileBackground(index)).padding(6.dp))
                        Row(Modifier.padding(horizontal = if (compact) 0.dp else 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(entry.title), if (compact) Modifier else Modifier.weight(1f),
                                color = if (compact) MaterialTheme.colorScheme.onBackground else Color(0xFF14172A),
                                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            if (!compact) Icon(painterResource(R.drawable.ic_profile_next), null,
                                Modifier.size(24.dp).background(Color.White.copy(alpha = .65f), RoundedCornerShape(50)).padding(4.dp),
                                tint = Color(0xFF14172A))
                        }
                    }
                }
            }
            repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun matching(query: String) = learningCategories.filter {
    stringResource(it.title).contains(query, true) || it.id.contains(query, true) ||
        stringResource(it.description).contains(query, true)
}

@Composable
internal fun CategoriesScreen(onOpenCategory: (String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.categories_title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
        StudySearch(search) { search = it }
        StudyFilters(listOf(R.string.study_all, R.string.study_subjects, R.string.study_exams, R.string.study_resources), filter) { filter = it }
        val entries = matching(search.trim()).filter {
            when (filter) {
                1 -> it.id in subjects
                2 -> it.id !in subjects && it.id !in resources
                3 -> it.id in resources
                else -> true
            }
        }.sortedBy { subjects.indexOf(it.id).takeIf { n -> n >= 0 } ?: 100 }
        CategoryTiles(entries, false, onOpenCategory)
    }
}

@Composable
internal fun StudyFilters(labels: List<Int>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected == i, { choose(i) }, { Text(stringResource(label)) },
                shape = RoundedCornerShape(50), border = null,
                colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary))
        }
    }
}

@Composable
internal fun HomeScreen(name: String, recent: String, completed: List<String>, lessonCount: Int,
    openFeature: (String, String) -> Unit, onOpenCategory: (String) -> Unit,
    unreadNotifications: Int, onNotifications: () -> Unit, onSeeAll: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogo(34.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.app_name), Modifier.weight(1f), style = type.titleLarge, fontWeight = FontWeight.ExtraBold)
            IconButton(onClick = onNotifications) {
                androidx.compose.material3.BadgedBox(badge = {
                    if (unreadNotifications > 0) androidx.compose.material3.Badge { Text("$unreadNotifications") }
                }) {
                    Icon(painterResource(R.drawable.ic_profile_bell), stringResource(R.string.profile_notifications))
                }
            }
        }
        if (search.isBlank()) {
            Column {
                Text(stringResource(R.string.study_hi, name.trim().substringBefore(' ')), style = type.headlineLarge,
                    fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(stringResource(R.string.study_today), color = colors.onSurfaceVariant)
            }
        }
        StudySearch(search) { search = it }
        if (search.isNotBlank()) {
            CategoryTiles(matching(search.trim()), false, onOpenCategory)
            return@Column
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF034744), darkTeal, Color(0xFF087877))))
            .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.category_daily_quiz), color = Color.White, style = type.labelLarge, letterSpacing = 1.sp)
                Text(stringResource(R.string.study_challenge), color = Color.White, style = type.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Button(onClick = { openFeature("Daily Quiz", "Practice Test") },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = darkTeal)) {
                    Text(stringResource(R.string.study_start))
                }
            }
            StudyArt(0, Modifier.fillMaxWidth(.39f).clip(RoundedCornerShape(50)).background(yellow).padding(7.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_popular_categories), Modifier.weight(1f), style = type.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.home_see_all)) }
        }
        CategoryTiles(shortcuts.map { id -> learningCategories.first { it.id == id } }, true, onOpenCategory)
        val recentSubject = learningCategories.find { it.id == recent && "Start Learning" in moduleFeatures(it.id) }
        val subject = recentSubject ?: learningCategories.first { it.id == "Science" }
        val count = completed.count { it.startsWith(subject.id + "|") }
        Text(stringResource(if (recentSubject == null) R.string.feature_start_learning else R.string.study_continue),
            style = type.titleLarge, fontWeight = FontWeight.Bold)
        Card(onClick = { openFeature(subject.id, "Start Learning") }, shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StudyArt(tile(subject.id), Modifier.size(66.dp).clip(RoundedCornerShape(14.dp)).background(tileBackground(tile(subject.id))))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(subject.title), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.progress_lessons, count, lessonCount), style = type.bodySmall)
                    LinearProgressIndicator(progress = { count.toFloat() / lessonCount }, modifier = Modifier.fillMaxWidth())
                }
                Icon(painterResource(R.drawable.ic_profile_next), null)
            }
        }
    }
}
