package com.ytdsedutech.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytdsedutech.app.data.remote.RetrofitClient
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.ExamQuestion
import com.ytdsedutech.app.domain.model.ExamResult
import com.ytdsedutech.app.domain.model.ExamTestSummary
import com.ytdsedutech.app.ui.viewmodel.ExamUiState
import com.ytdsedutech.app.ui.viewmodel.ExamViewModel
import com.ytdsedutech.app.ui.viewmodel.PracticeKind
import com.ytdsedutech.app.ui.viewmodel.coverKey

internal val accentColor @Composable get() = MaterialTheme.colorScheme.primary
internal val textColor @Composable get() = MaterialTheme.colorScheme.onSurface
internal val mutedColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val cardColor @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh
internal val errorColor @Composable get() = MaterialTheme.colorScheme.error
private val isDark @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f
private val correctColor @Composable get() = if (isDark) Color(0xFF3DDC84) else Color(0xFF14713A)
internal val warningColor @Composable get() = if (isDark) Color(0xFFFFC857) else Color(0xFF7A4F00)
private val OPTION_KEYS = listOf("A", "B", "C", "D")

/**
 * Which backend section a category's feature opens, or null if the category
 * still uses sample content. New categories are added in [PracticeKind].
 */
internal fun practiceKindFor(category: String, feature: String): PracticeKind? {
    val kind = PracticeKind.entries.find { it.category == category } ?: return null
    // Files that can be read are listed together with their test, so Start Learning opens the same list.
    return kind.takeIf { feature == "Practice Test" || (it.readable && feature == "Start Learning") }
}

/** Practice Test for every connected category; [category] is its translated name. */
@Composable
internal fun PracticeTestScreen(kind: PracticeKind, category: String, onBack: () -> Unit, onLogin: () -> Unit) {
    val context = LocalContext.current
    val vm: ExamViewModel = viewModel(key = "practice-${kind.name}") {
        ExamViewModel(
            RetrofitClient.apiService,
            AuthRepository(RetrofitClient.apiService, context.applicationContext),
            kind,
            context.applicationContext.cacheDir
        )
    }
    val starting by vm.starting.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val covers by vm.covers.collectAsStateWithLifecycle()
    var confirmQuit by remember { mutableStateOf(false) }
    var confirmSubmit by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.open() }

    val inExam = state is ExamUiState.InExam
    val goBack = {
        when (state) {
            is ExamUiState.InExam -> confirmQuit = true
            is ExamUiState.Finished, is ExamUiState.Reading -> vm.backToList()
            else -> onBack()
        }
    }
    BackHandler(onBack = goBack)

    (state as? ExamUiState.Reading)?.let {
        FileReader(it.title, it.file, goBack)
        return
    }

    // Each step (list, test, result) starts at the top. With one shared scroll
    // position the result opened at the last question, hiding the score.
    val scroll = key(state::class) { rememberScrollState() }

    AppBackground {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(scroll).padding(20.dp)) {
            TextButton(onClick = goBack) {
                Text(if (state is ExamUiState.Finished) stringResource(R.string.practice_back_tests) else stringResource(R.string.practice_back, category), color = accentColor)
            }
            Text(category, color = accentColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(if (kind.readable) R.string.practice_read_test else R.string.feature_practice_test), color = textColor, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))

            when (val s = state) {
                ExamUiState.Loading -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }

                is ExamUiState.Failed -> {
                    Text(s.message, color = errorColor)
                    Spacer(Modifier.height(12.dp))
                    if (s.sessionExpired) PremiumButton(stringResource(R.string.auth_login), onLogin)
                    else PremiumButton(stringResource(R.string.practice_try_again), { vm.loadTests() })
                }

                is ExamUiState.TestList ->
                    when (kind) {
                        PracticeKind.BOOK, PracticeKind.NCERT ->
                            BookListContent(s.tests, covers, starting, message) { book, l -> vm.start(book, l) }
                        PracticeKind.EXAM, PracticeKind.MOCK, PracticeKind.TEST_PASS ->
                            TestListContent(s.tests, lang, busy, message, vm::setLang) { vm.start(it) }
                        else ->
                            ReadableFileList(
                                s.tests, covers, starting, message,
                                showDates = kind == PracticeKind.CURRENT_AFFAIRS || kind == PracticeKind.DAILY_QUIZ,
                                onRead = if (kind.readable) vm::read else null
                            ) { item, l -> vm.start(item, l) }
                    }

                is ExamUiState.Reading -> Unit // shown above

                is ExamUiState.InExam -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.attempt.title, color = textColor, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            "⏱ ${formatTime(s.remainingSeconds)}",
                            color = if (s.remainingSeconds < 60) errorColor else accentColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                    Text(stringResource(R.string.practice_answered, s.answers.size, s.attempt.questions.size), color = mutedColor, fontSize = 13.sp)
                    if (kind.isAi) AiNote()
                    s.attempt.questions.forEach { q ->
                        QuestionCard(q, s.answers[q.number], enabled = !s.submitting && s.remainingSeconds > 0) {
                            vm.choose(q.number, it)
                        }
                    }
                    s.error?.let { Text(it, color = errorColor, modifier = Modifier.padding(vertical = 6.dp)) }
                    when {
                        s.submitting -> Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) {
                            CircularProgressIndicator(color = accentColor)
                        }
                        else -> PremiumButton(stringResource(if (s.error != null) R.string.practice_retry_submit else R.string.quiz_submit), {
                            if (s.remainingSeconds > 0 && s.answers.size < s.attempt.questions.size) confirmSubmit = true
                            else vm.submit()
                        })
                    }
                }

                is ExamUiState.Finished -> {
                    if (kind.isAi) AiNote()
                    ResultContent(s.result) { vm.backToList() }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (confirmQuit && inExam) {
        AlertDialog(
            onDismissRequest = { confirmQuit = false },
            title = { Text(stringResource(R.string.practice_leave_title)) },
            text = { Text(stringResource(R.string.practice_leave_text)) },
            confirmButton = { TextButton({ confirmQuit = false; vm.quit() }) { Text(stringResource(R.string.practice_leave)) } },
            dismissButton = { TextButton({ confirmQuit = false }) { Text(stringResource(R.string.practice_continue)) } }
        )
    }
    if (confirmSubmit && inExam) {
        val s = state as ExamUiState.InExam
        AlertDialog(
            onDismissRequest = { confirmSubmit = false },
            title = { Text(stringResource(R.string.practice_submit_title)) },
            text = { Text(stringResource(R.string.practice_unanswered, s.attempt.questions.size - s.answers.size)) },
            confirmButton = { TextButton({ confirmSubmit = false; vm.submit() }) { Text(stringResource(R.string.practice_submit)) } },
            dismissButton = { TextButton({ confirmSubmit = false }) { Text(stringResource(R.string.practice_go_back)) } }
        )
    }
}

@Composable
private fun TestListContent(
    tests: List<ExamTestSummary>,
    lang: String,
    busy: Boolean,
    message: String?,
    onLang: (String) -> Unit,
    onStart: (ExamTestSummary) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.practice_language), color = mutedColor, modifier = Modifier.padding(end = 8.dp))
        listOf("hi" to "हिंदी", "en" to "English").forEach { (code, label) ->
            FilterChip(
                selected = lang == code,
                onClick = { onLang(code) },
                label = { Text(label) },
                modifier = Modifier.padding(end = 8.dp),
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = textColor,
                    selectedContainerColor = accentColor,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
    message?.let { Text(it, color = warningColor, modifier = Modifier.padding(vertical = 6.dp)) }
    if (tests.isEmpty()) {
        Text(
            stringResource(R.string.practice_no_tests),
            color = mutedColor,
            modifier = Modifier.padding(vertical = 16.dp)
        )
    }
    tests.forEach { test ->
        Card(
            Modifier.fillMaxWidth().padding(vertical = 7.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(test.title, color = textColor, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    stringResource(R.string.practice_question_count, test.question_count, (test.time_limit_seconds + 59) / 60),
                    color = mutedColor,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                PremiumButton(stringResource(if (busy) R.string.practice_starting else R.string.practice_start), { onStart(test) }, enabled = !busy)
            }
        }
    }
}

@Composable
private fun BookListContent(
    books: List<ExamTestSummary>,
    covers: Map<String, ImageBitmap>,
    starting: Pair<String, String>?,
    message: String?,
    onGenerate: (ExamTestSummary, String) -> Unit
) {
    Text(stringResource(R.string.book_choose), color = mutedColor)
    message?.let { Text(it, color = warningColor, modifier = Modifier.padding(vertical = 6.dp)) }
    if (books.isEmpty()) {
        Text(
            stringResource(R.string.book_empty),
            color = mutedColor,
            modifier = Modifier.padding(vertical = 16.dp)
        )
    }
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    books.forEach { book ->
        val loading = starting?.first == book.id
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.practice_show_options)) { openedId = if (openedId == book.id) null else book.id }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookPoster(covers[coverKey(book)])
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        book.title,
                        color = textColor,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.practice_question_count, book.question_count, (book.time_limit_seconds + 59) / 60),
                        color = mutedColor,
                        fontSize = 12.sp
                    )
                }
            }
            if (loading) {
                Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = accentColor, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                    Text(
                        stringResource(R.string.practice_generating),
                        modifier = Modifier.padding(start = 10.dp),
                        color = accentColor,
                        fontSize = 13.sp
                    )
                }
            } else if (openedId == book.id) {
                PremiumButton(stringResource(R.string.book_generate_hi), { onGenerate(book, "hi") }, enabled = starting == null)
                Spacer(Modifier.height(8.dp))
                PremiumButton(stringResource(R.string.book_generate_en), { onGenerate(book, "en") }, enabled = starting == null)
                Spacer(Modifier.height(12.dp))
            }
            HorizontalDivider(color = cardColor)
        }
    }
}

/**
 * The book's poster (wide), or its first page (tall, shown whole), or a book
 * icon while it loads or if there is none. The title is next to it, so
 * screen readers skip the picture.
 */
@Composable
internal fun BookPoster(image: ImageBitmap?) {
    Box(
        Modifier.size(width = 136.dp, height = 80.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(
                image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (image.width > image.height) ContentScale.Crop else ContentScale.Fit
            )
        } else {
            Text("📘", fontSize = 32.sp)
        }
    }
}

@Composable
private fun AiNote() {
    Text(
        stringResource(R.string.practice_ai_note),
        color = warningColor,
        fontSize = 12.sp,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun QuestionCard(q: ExamQuestion, selected: String?, enabled: Boolean, onSelect: (String) -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Q${q.number}. ${q.text}", color = textColor, fontWeight = FontWeight.Bold)
            OPTION_KEYS.forEach { key ->
                // The whole row is tappable (not only the small radio circle), so
                // tapping the option text selects it too.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = selected == key,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(key) }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected == key,
                        onClick = null,
                        enabled = enabled,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = accentColor,
                            unselectedColor = mutedColor,
                            disabledSelectedColor = accentColor,
                            disabledUnselectedColor = mutedColor
                        )
                    )
                    Text(
                        "$key. ${q.options[key].orEmpty()}",
                        color = textColor,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultContent(result: ExamResult, onDone: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = cardColor)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(result.title, color = textColor, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.practice_your_score), color = mutedColor, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text(
                "${result.score} / ${result.total_questions}",
                color = accentColor,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold
            )
            if (result.status == "timed_out") {
                Text(stringResource(R.string.practice_timed_out), color = warningColor, fontSize = 13.sp)
            }
            Text(
                stringResource(R.string.practice_breakdown, result.correct, result.wrong, result.unanswered),
                color = mutedColor,
                fontSize = 13.sp
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    result.questions.forEach { q ->
        Card(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("Q${q.number}. ${q.text}", color = textColor, fontWeight = FontWeight.Bold)
                OPTION_KEYS.forEach { key ->
                    val (mark, color) = when {
                        key == q.correct_option -> "✓" to correctColor
                        key == q.selected -> "✗" to errorColor
                        else -> " " to textColor
                    }
                    Text("$mark $key. ${q.options[key].orEmpty()}", color = color, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 2.dp))
                }
                if (q.selected == null) Text(stringResource(R.string.practice_not_answered), color = warningColor, fontSize = 12.sp)
            }
        }
    }
    Text(
        stringResource(R.string.quiz_score, result.score, result.total_questions),
        color = accentColor,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 10.dp)
    )
    PremiumButton(stringResource(R.string.practice_done), onDone)
}

private fun formatTime(seconds: Int): String = "%02d:%02d".format(seconds / 60, seconds % 60)
