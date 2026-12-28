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

internal val ExCyan = Color(0xFF27D9FF)
internal val ExSoftBlue = Color(0xFFB8CEFF)
internal val ExCard = Color(0xFF25477F)
private val ExGreen = Color(0xFF3DDC84)
internal val ExRed = Color(0xFFFF6B6B)
internal val ExAmber = Color(0xFFFFC857)
private val OPTION_KEYS = listOf("A", "B", "C", "D")

/** Exam Test -> Practice Test, backed by /api/exam-test. */
@Composable
fun ExamPracticeScreen(onBack: () -> Unit) = PracticeTestScreen(PracticeKind.EXAM, "Exam Test", onBack)

/** Book Test -> Practice Test: AI questions from a book, backed by /api/book-test. */
@Composable
fun BookPracticeScreen(onBack: () -> Unit) = PracticeTestScreen(PracticeKind.BOOK, "Book Test", onBack)

/** Current Affairs: read the published files, newest first, and take an AI test on each. */
@Composable
fun CurrentAffairsScreen(onBack: () -> Unit) = PracticeTestScreen(PracticeKind.CURRENT_AFFAIRS, "Current Affairs", onBack)

/**
 * Shared Practice Test screen for Exam Test, Book Test and Current Affairs;
 * other categories keep their sample quiz.
 */
@Composable
private fun PracticeTestScreen(kind: PracticeKind, category: String, onBack: () -> Unit) {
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
                Text(if (state is ExamUiState.Finished) "← Back to tests" else "← Back to $category", color = ExCyan)
            }
            Text(category, color = ExCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(if (kind == PracticeKind.CURRENT_AFFAIRS) "Read & Test" else "Practice Test", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))

            when (val s = state) {
                ExamUiState.Loading -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) {
                    CircularProgressIndicator(color = ExCyan)
                }

                is ExamUiState.Failed -> {
                    Text(s.message, color = ExRed)
                    Spacer(Modifier.height(12.dp))
                    if (!s.sessionExpired) PremiumButton("TRY AGAIN", { vm.loadTests() })
                }

                is ExamUiState.TestList ->
                    when (kind) {
                        PracticeKind.BOOK ->
                            BookListContent(s.tests, covers, starting, message) { book, l -> vm.start(book, l) }
                        PracticeKind.CURRENT_AFFAIRS ->
                            CurrentAffairsList(s.tests, covers, starting, message, vm::read) { item, l -> vm.start(item, l) }
                        PracticeKind.EXAM ->
                            TestListContent(s.tests, lang, busy, message, vm::setLang) { vm.start(it) }
                    }

                is ExamUiState.Reading -> Unit // shown above

                is ExamUiState.InExam -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.attempt.title, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            "⏱ ${formatTime(s.remainingSeconds)}",
                            color = if (s.remainingSeconds < 60) ExRed else ExCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                    Text("Answered ${s.answers.size} / ${s.attempt.questions.size}", color = ExSoftBlue, fontSize = 13.sp)
                    if (kind.isAi) AiNote()
                    s.attempt.questions.forEach { q ->
                        QuestionCard(q, s.answers[q.number], enabled = !s.submitting && s.remainingSeconds > 0) {
                            vm.choose(q.number, it)
                        }
                    }
                    s.error?.let { Text(it, color = ExRed, modifier = Modifier.padding(vertical = 6.dp)) }
                    when {
                        s.submitting -> Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) {
                            CircularProgressIndicator(color = ExCyan)
                        }
                        else -> PremiumButton(if (s.error != null) "RETRY SUBMIT" else "SUBMIT TEST", {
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
            title = { Text("Leave the test?") },
            text = { Text("Your answers will not be submitted.") },
            confirmButton = { TextButton({ confirmQuit = false; vm.quit() }) { Text("Leave") } },
            dismissButton = { TextButton({ confirmQuit = false }) { Text("Continue test") } }
        )
    }
    if (confirmSubmit && inExam) {
        val s = state as ExamUiState.InExam
        AlertDialog(
            onDismissRequest = { confirmSubmit = false },
            title = { Text("Submit the test?") },
            text = { Text("${s.attempt.questions.size - s.answers.size} question(s) are not answered yet.") },
            confirmButton = { TextButton({ confirmSubmit = false; vm.submit() }) { Text("Submit") } },
            dismissButton = { TextButton({ confirmSubmit = false }) { Text("Go back") } }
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
        Text("Language:", color = ExSoftBlue, modifier = Modifier.padding(end = 8.dp))
        listOf("hi" to "हिंदी", "en" to "English").forEach { (code, label) ->
            FilterChip(
                selected = lang == code,
                onClick = { onLang(code) },
                label = { Text(label) },
                modifier = Modifier.padding(end = 8.dp),
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = Color.White,
                    selectedContainerColor = ExCyan,
                    selectedLabelColor = Color.Black
                )
            )
        }
    }
    message?.let { Text(it, color = ExAmber, modifier = Modifier.padding(vertical = 6.dp)) }
    if (tests.isEmpty()) {
        Text(
            "No practice tests yet. Tests added from the Admin Panel will appear here.",
            color = ExSoftBlue,
            modifier = Modifier.padding(vertical = 16.dp)
        )
    }
    tests.forEach { test ->
        Card(
            Modifier.fillMaxWidth().padding(vertical = 7.dp),
            colors = CardDefaults.cardColors(containerColor = ExCard)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(test.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "${test.question_count} questions • ${(test.time_limit_seconds + 59) / 60} min",
                    color = ExSoftBlue,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                PremiumButton(if (busy) "STARTING..." else "START TEST", { onStart(test) }, enabled = !busy)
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
    Text("Tap a book, then choose the language for your test.", color = ExSoftBlue)
    message?.let { Text(it, color = ExAmber, modifier = Modifier.padding(vertical = 6.dp)) }
    if (books.isEmpty()) {
        Text(
            "No books yet. Books uploaded from the Admin Panel will appear here.",
            color = ExSoftBlue,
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
                    .clickable(onClickLabel = "Show test options") { openedId = if (openedId == book.id) null else book.id }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookPoster(covers[coverKey(book)])
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        book.title,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${book.question_count} MCQs • ${(book.time_limit_seconds + 59) / 60} min",
                        color = ExSoftBlue,
                        fontSize = 12.sp
                    )
                }
            }
            if (loading) {
                Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = ExCyan, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                    Text(
                        "  Generating questions from this book… this can take up to a minute.",
                        color = ExCyan,
                        fontSize = 13.sp
                    )
                }
            } else if (openedId == book.id) {
                PremiumButton("GENERATE IN HINDI", { onGenerate(book, "hi") }, enabled = starting == null)
                Spacer(Modifier.height(8.dp))
                PremiumButton("GENERATE IN ENGLISH", { onGenerate(book, "en") }, enabled = starting == null)
                Spacer(Modifier.height(12.dp))
            }
            HorizontalDivider(color = ExCard)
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
        Modifier.size(width = 136.dp, height = 80.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF16305C)),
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
        "ℹ Questions are AI-generated from the book and may contain mistakes.",
        color = ExAmber,
        fontSize = 12.sp,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun QuestionCard(q: ExamQuestion, selected: String?, enabled: Boolean, onSelect: (String) -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        colors = CardDefaults.cardColors(containerColor = ExCard)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Q${q.number}. ${q.text}", color = Color.White, fontWeight = FontWeight.Bold)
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
                            selectedColor = ExCyan,
                            unselectedColor = Color.White,
                            disabledSelectedColor = ExCyan,
                            disabledUnselectedColor = ExSoftBlue
                        )
                    )
                    Text(
                        "$key. ${q.options[key].orEmpty()}",
                        color = Color.White,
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
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = ExCard)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(result.title, color = Color.White, fontWeight = FontWeight.Bold)
            Text("Your score", color = ExSoftBlue, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text(
                "${result.score} / ${result.total_questions}",
                color = ExCyan,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold
            )
            if (result.status == "timed_out") {
                Text("Time was up before the test was submitted, so answers were not counted.", color = ExAmber, fontSize = 13.sp)
            }
            Text(
                "Correct ${result.correct} • Wrong ${result.wrong} • Not answered ${result.unanswered}",
                color = ExSoftBlue,
                fontSize = 13.sp
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    result.questions.forEach { q ->
        Card(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = ExCard)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("Q${q.number}. ${q.text}", color = Color.White, fontWeight = FontWeight.Bold)
                OPTION_KEYS.forEach { key ->
                    val (mark, color) = when {
                        key == q.correct_option -> "✓" to ExGreen
                        key == q.selected -> "✗" to ExRed
                        else -> " " to Color.White
                    }
                    Text("$mark $key. ${q.options[key].orEmpty()}", color = color, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 2.dp))
                }
                if (q.selected == null) Text("Not answered", color = ExAmber, fontSize = 12.sp)
            }
        }
    }
    Text(
        "Your score: ${result.score} / ${result.total_questions}",
        color = ExCyan,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 10.dp)
    )
    PremiumButton("BACK TO TESTS", onDone)
}

private fun formatTime(seconds: Int): String = "%02d:%02d".format(seconds / 60, seconds % 60)
