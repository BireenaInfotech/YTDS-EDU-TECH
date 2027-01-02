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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp

@Composable
private fun StudySearch(search: String, inHeader: Boolean = false, change: (String) -> Unit) {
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
        shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedBorderColor = Color.Transparent,
            unfocusedContainerColor = if (inHeader) colors.surface else colors.surfaceContainer
        )
    )
}

private val subjects = listOf("Science", "Mathematics", "General Knowledge", "Reasoning", "English", "Hindi", "Computer Knowledge")
private val resources = listOf("Free PDFs", "Paid PDFs", "Study Notes", "Previous Year Papers")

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
internal fun WelcomeBanner(title: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.linearGradient(listOf(Color(0xFFE8EFFF), Color(0xFFFFF1C7))))
        .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Color(0xFF101832),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
        StudyArt(8, Modifier.size(104.dp))
    }
}

@Composable
private fun CategoryIcon(entry: LearningCategory, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val size = if (compact) 24.dp else 32.dp
    val dark = colors.surface.luminance() < .4f
    val backdrop = if (dark) Modifier.background(colors.onSurface, RoundedCornerShape(9.dp)).padding(4.dp)
        else Modifier
    Image(painterResource(entry.icon), null, Modifier.size(size).then(backdrop))
}

@Composable
internal fun StudyBanner(id: String, title: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        learningCategories.find { it.id == id }?.let { CategoryIcon(it) }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun CategoryRows(entries: List<LearningCategory>, open: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (entries.isEmpty()) Text(stringResource(R.string.home_search_empty), color = colors.onSurfaceVariant)
    entries.forEach { entry ->
        Surface(
            onClick = { open(entry.id) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Row(
                Modifier.heightIn(min = 68.dp).padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryIcon(entry)
                Text(stringResource(entry.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Icon(painterResource(R.drawable.ic_category_arrow), null,
                    Modifier.size(19.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun matching(query: String) = learningCategories.filter {
    stringResource(it.title).contains(query, true) || it.id.contains(query, true) ||
        stringResource(it.description).contains(query, true)
}

@Composable
internal fun CategoriesScreen(onOpenCategory: (String) -> Unit, subjectsOnly: Boolean = false) {
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(if (subjectsOnly) 1 else 0) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF0E203B)).padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.tab_categories), color = Color.White,
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
            StudySearch(search, inHeader = true) { search = it }
        }
        StudyFilters(listOf(R.string.study_all, R.string.study_subjects, R.string.study_exams, R.string.study_resources),
            filter, outlined = true) { filter = it }
        val entries = matching(search.trim()).filter {
            when (filter) {
                1 -> it.id in subjects
                2 -> it.id !in subjects && it.id !in resources
                3 -> it.id in resources
                else -> true
            }
        }.sortedBy { subjects.indexOf(it.id).takeIf { n -> n >= 0 } ?: 100 }
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            CategoryRows(entries, onOpenCategory)
        }
    }
}

@Composable
internal fun StudyFilters(labels: List<Int>, selected: Int, outlined: Boolean = false, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val margin = if (outlined) Modifier.padding(horizontal = 14.dp, vertical = 10.dp) else Modifier
    Row(margin.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected == i, { choose(i) }, {
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
            }, shape = CircleShape,
                border = if (outlined && i != selected) BorderStroke(1.dp, colors.outlineVariant) else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = if (outlined) Color.Transparent else colors.surfaceContainer,
                    selectedContainerColor = if (outlined) Color(0xFF1D4ED8) else colors.primary,
                    selectedLabelColor = if (outlined) Color.White else colors.onPrimary))
        }
    }
}

@Composable
internal fun HomeScreen(name: String, recent: String, completed: List<String>, lessonCount: Int,
    openFeature: (String, String) -> Unit, onOpenCategory: (String) -> Unit,
    onNotifications: () -> Unit, onSeeAll: () -> Unit, onTopics: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        var searching by rememberSaveable { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val resources = LocalResources.current
            val logo = remember(resources) {
                android.graphics.BitmapFactory.decodeResource(resources, R.drawable.ytds_logo,
                    android.graphics.BitmapFactory.Options().apply {
                        inScaled = false
                        inSampleSize = 8
                    }).asImageBitmap()
            }
            Image(logo, null, Modifier.size(46.dp).clip(CircleShape), filterQuality = FilterQuality.Medium)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("YTDS", color = colors.primary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text(stringResource(R.string.series_label), style = type.labelSmall, letterSpacing = 2.sp)
            }
            IconButton(onClick = { searching = !searching; search = "" }) {
                Icon(painterResource(if (searching) R.drawable.ic_home_clear else R.drawable.ic_home_search),
                    stringResource(if (searching) R.string.home_search_clear else R.string.home_search))
            }
            IconButton(onClick = onNotifications) {
                Icon(painterResource(R.drawable.ic_profile_bell), stringResource(R.string.profile_notifications))
            }
        }
        if (searching) {
            androidx.activity.compose.BackHandler { searching = false; search = "" }
            StudySearch(search) { search = it }
            CategoryRows(matching(search.trim()), onOpenCategory)
            return@Column
        }
        ExamCarousel { openFeature(it, "Practice Test") }
        QuickTests(onOpenCategory, onTopics)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_popular_categories), Modifier.weight(1f), style = type.titleMedium, fontWeight = FontWeight.Bold)
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.home_see_all)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (id in listOf("Free PDFs", "Paid PDFs", "Science", "Mathematics", "Study Notes")) {
                val entry = learningCategories.first { it.id == id }
                Surface(onClick = { onOpenCategory(id) }, shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CategoryIcon(entry, compact = true)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(entry.title), style = type.labelLarge)
                    }
                }
            }
        }
        Text(stringResource(R.string.study_hi, name.trim().substringBefore(' ')), style = type.titleMedium)
        val recentSubject = learningCategories.find { it.id == recent && "Start Learning" in moduleFeatures(it.id) }
        val subject = recentSubject ?: learningCategories.first { it.id == "Science" }
        val count = completed.count { it.startsWith(subject.id + "|") }
        Text(stringResource(if (recentSubject == null) R.string.feature_start_learning else R.string.study_continue),
            style = type.titleLarge, fontWeight = FontWeight.Bold)
        Card(onClick = { openFeature(subject.id, "Start Learning") }, shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CategoryIcon(subject)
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

@Composable
private fun ExamCarousel(start: (String) -> Unit) {
    val exams = listOf("Mock Test", "Exam Test", "NCERT Test")
    val pager = rememberPagerState { exams.size }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp)).padding(4.dp)) {
            exams.forEachIndexed { i, id ->
                val selected = pager.currentPage == i
                Surface(selected = selected, onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                    color = if (selected) colors.primaryContainer else colors.surface) {
                    Box(Modifier.heightIn(min = 42.dp).padding(4.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(learningCategories.first { it.id == id }.title),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = if (selected) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
        HorizontalPager(pager, pageSpacing = 12.dp) { index ->
            val id = exams[index]
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF11286D), Color(0xFF2563EB))))) {
                Canvas(Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    for (i in 0..3) {
                        val x = w * (.42f + .13f * i)
                        drawPath(Path().apply {
                            moveTo(x, h)
                            lineTo(w, h * (.16f * i - .18f))
                            lineTo(w, h)
                            close()
                        }, Color.White.copy(.09f))
                    }
                    drawCircle(Color(0xFFFFAD22), w * .19f, Offset(w, 0f))
                }
                Icon(painterResource(R.drawable.ic_profile_document), null,
                    Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 24.dp).size(58.dp).rotate(14f),
                    tint = Color.White)
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.series_practice), color = Color(0xFFFFD579),
                        style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                    Text(stringResource(learningCategories.first { it.id == id }.title),
                        Modifier.fillMaxWidth(.72f), fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    Text(stringResource(R.string.quiz_summary, sampleQuestions().size), color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(2.dp))
                    Button({ start(id) }, Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFAD19), contentColor = Color(0xFF132450)),
                        shape = RoundedCornerShape(10.dp)) {
                        Text(stringResource(R.string.series_start), fontWeight = FontWeight.ExtraBold)
                        Icon(painterResource(R.drawable.ic_profile_next), null, Modifier.size(18.dp))
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(exams.size) { i ->
                val active = i == pager.currentPage
                Spacer(Modifier.size(if (active) 20.dp else 6.dp, 6.dp)
                    .background(if (active) colors.primary else colors.outlineVariant, CircleShape))
            }
        }
    }
}

@Composable
private fun QuickTests(open: (String) -> Unit, topics: () -> Unit) {
    val cards = listOf(
        Triple(R.string.category_daily_quiz, R.drawable.series_bulb, "Daily Quiz"),
        Triple(R.string.category_mock_test, R.drawable.ic_profile_document, "Mock Test"),
        Triple(R.string.series_papers, R.drawable.series_book, "Previous Year Papers"),
        Triple(R.string.series_topic, R.drawable.series_check, null)
    )
    val gradients = listOf(
        listOf(Color(0xFFFFBE36), Color(0xFFFF9022)),
        listOf(Color(0xFF3474EF), Color(0xFF183DAE)),
        listOf(Color(0xFF079B7D), Color(0xFF006454)),
        listOf(Color(0xFF9757DB), Color(0xFF6025B4))
    )
    repeat(2) { row ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(2) { col ->
                val i = row * 2 + col
                val (title, icon, id) = cards[i]
                val ink = if (i == 0) Color(0xFF412206) else Color.White
                Surface(onClick = { if (id == null) topics() else open(id) },
                    modifier = Modifier.weight(1f).fillMaxHeight(), shadowElevation = 3.dp,
                    shape = RoundedCornerShape(16.dp)) {
                    Box(Modifier.background(Brush.linearGradient(gradients[i]))) {
                        Icon(painterResource(icon), null, Modifier.align(Alignment.TopEnd)
                            .offset(12.dp, (-12).dp).rotate(12f).size(86.dp), tint = Color.White.copy(.15f))
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(painterResource(icon), null, Modifier.size(30.dp), tint = ink)
                            Text(stringResource(title), fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium, color = ink)
                        }
                    }
                }
            }
        }
    }
}
