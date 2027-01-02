package com.ytdsedutech.app.ui.viewmodel

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface ExamUiState {
    data object Loading : ExamUiState
    data class TestList(val tests: List<ExamTestSummary>) : ExamUiState
    data class InExam(
        val attempt: ExamAttempt,
        /** question number -> "A".."D" */
        val answers: Map<Int, String> = emptyMap(),
        val remainingSeconds: Int,
        val submitting: Boolean = false,
        val error: String? = null
    ) : ExamUiState
    /** Reading a Current Affairs or General Knowledge file. */
    data class Reading(val title: String, val file: File) : ExamUiState
    data class Finished(val result: ExamResult) : ExamUiState
    data class Failed(val message: String, val sessionExpired: Boolean = false) : ExamUiState
}

fun coverKey(book: ExamTestSummary) = "${book.id}:${book.cover_version}"

/** Which Practice Test this is: a test uploaded with its answer key, or AI questions from an uploaded file. */
enum class PracticeKind(
    /** Category id in the app, the same as the Admin Panel's category name. */
    val category: String,
    /** Section of /api/book-test, or of /api/exam-test if not [isAi]. */
    val section: String,
    /** Questions are written by AI from an uploaded file. */
    val isAi: Boolean = true,
    /** Students can open the file itself, not only take a test on it. */
    val readable: Boolean = isAi
) {
    EXAM("Exam Test", "exam", isAi = false),
    MOCK("Mock Test", "mock", isAi = false),
    TEST_PASS("Test Pass", "test-pass", isAi = false),
    BOOK("Book Test", "book", readable = false),
    NCERT("NCERT Test", "ncert", readable = false),
    DAILY_QUIZ("Daily Quiz", "daily-quiz", readable = false),
    CURRENT_AFFAIRS("Current Affairs", "current-affairs"),
    GENERAL_KNOWLEDGE("General Knowledge", "general-knowledge"),
    SCIENCE("Science", "science"),
    REASONING("Reasoning", "reasoning"),
    HINDI("Hindi", "hindi"),
    ENGLISH("English", "english"),
    MATHEMATICS("Mathematics", "mathematics"),
    COMPUTER_KNOWLEDGE("Computer Knowledge", "computer-knowledge"),
    JOB_PREPARATION("Job Preparation", "job-preparation")
}

/**
 * Exam Test / Book Test -> Practice Test. The backend keeps the answer key
 * and the clock; the countdown here is only for display and for
 * auto-submitting at 0.
 */
class ExamViewModel(
    private val api: ApiService,
    private val auth: AuthRepository,
    private val kind: PracticeKind = PracticeKind.EXAM,
    /** Where a file being read is kept until it is closed. */
    private val cacheDir: File? = null
) : ViewModel() {

    private val _state = MutableStateFlow<ExamUiState>(ExamUiState.Loading)
    val state: StateFlow<ExamUiState> = _state.asStateFlow()

    /** "hi" or "en": language the questions are shown in. */
    private val _lang = MutableStateFlow("hi")
    val lang: StateFlow<String> = _lang.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** (test id, language) being started, to show which button is loading. */
    private val _starting = MutableStateFlow<Pair<String, String>?>(null)
    val starting: StateFlow<Pair<String, String>?> = _starting.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Book covers already downloaded, by [coverKey]. */
    private val _covers = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val covers: StateFlow<Map<String, ImageBitmap>> = _covers.asStateFlow()

    private var timerJob: Job? = null
    private var coversJob: Job? = null

    /** Called when the screen opens. Keeps a test that is still running. */
    fun open() {
        if (_state.value is ExamUiState.InExam) return
        loadTests()
    }

    fun setLang(value: String) {
        if (value == "hi" || value == "en") _lang.value = value
    }

    fun loadTests() {
        _message.value = null
        _state.value = ExamUiState.Loading
        viewModelScope.launch {
            val result = auth.withAuth {
                if (kind.isAi) api.getBooks(it, kind.section) else api.getExamTests(it, kind.section)
            }
            _state.value = when (val r = result) {
                is ApiResult.Success -> {
                    if (kind.isAi) loadCovers(r.data)
                    ExamUiState.TestList(r.data)
                }
                is ApiResult.Error -> ExamUiState.Failed(r.message, r.code == 401)
            }
        }
    }

    /** A cover that cannot be loaded is skipped; the screen shows a placeholder. */
    private fun loadCovers(books: List<ExamTestSummary>) {
        coversJob?.cancel()
        coversJob = viewModelScope.launch {
            books.filter { it.cover_version != null && coverKey(it) !in _covers.value }.forEach { book ->
                val r = auth.withAuth { api.getBookCover(it, book.id) }
                if (r is ApiResult.Success) {
                    val image = withContext(Dispatchers.IO) {
                        try {
                            val bytes = r.data.bytes()
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        } catch (_: IOException) {
                            null
                        }
                    }
                    if (image != null) _covers.update { it + (coverKey(book) to image) }
                }
            }
        }
    }

    fun start(test: ExamTestSummary, lang: String = _lang.value) {
        if (_busy.value) return
        setLang(lang)
        _busy.value = true
        _starting.value = test.id to lang
        _message.value = null
        viewModelScope.launch {
            val result = auth.withAuth {
                if (kind.isAi) api.startBookAttempt(it, test.id, lang)
                else api.startExamAttempt(it, test.id, lang)
            }
            when (val r = result) {
                is ApiResult.Success -> {
                    val attempt = r.data
                    _state.value = ExamUiState.InExam(attempt, remainingSeconds = attempt.remaining_seconds)
                    startTimer(attempt.remaining_seconds)
                }
                is ApiResult.Error -> {
                    if (r.code == 401) _state.value = ExamUiState.Failed(r.message, true)
                    else _message.value = r.message
                }
            }
            _busy.value = false
            _starting.value = null
        }
    }

    /** Download the original file and show it. */
    fun read(item: ExamTestSummary) {
        val dir = cacheDir ?: return
        if (_busy.value) return
        _busy.value = true
        _starting.value = item.id to READ
        _message.value = null
        viewModelScope.launch {
            when (val r = auth.withAuth { api.getBookFile(it, item.id) }) {
                is ApiResult.Success -> {
                    val file = withContext(Dispatchers.IO) {
                        try {
                            File(dir, "reading-${kind.name}").apply {
                                outputStream().use { out -> r.data.byteStream().use { it.copyTo(out) } }
                            }
                        } catch (_: IOException) {
                            null
                        }
                    }
                    if (file != null) _state.value = ExamUiState.Reading(item.title, file)
                    else _message.value = "The file could not be opened. Please try again."
                }
                is ApiResult.Error -> {
                    if (r.code == 401) _state.value = ExamUiState.Failed(r.message, true)
                    else _message.value = r.message
                }
            }
            _busy.value = false
            _starting.value = null
        }
    }

    fun choose(questionNumber: Int, option: String) {
        _state.update { s ->
            if (s is ExamUiState.InExam && !s.submitting && s.remainingSeconds > 0)
                s.copy(answers = s.answers + (questionNumber to option))
            else s
        }
    }

    fun submit() {
        val s = _state.value as? ExamUiState.InExam ?: return
        if (s.submitting) return
        _state.value = s.copy(submitting = true, error = null)
        viewModelScope.launch {
            val request = SubmitAnswersRequest(s.answers.mapKeys { it.key.toString() })
            val result = auth.withAuth {
                if (kind.isAi) api.submitBookAttempt(it, s.attempt.attempt_id, _lang.value, request)
                else api.submitExamAttempt(it, s.attempt.attempt_id, _lang.value, request)
            }
            when (val r = result) {
                is ApiResult.Success -> {
                    timerJob?.cancel()
                    _state.value = ExamUiState.Finished(r.data)
                }
                is ApiResult.Error -> when (r.code) {
                    401 -> {
                        timerJob?.cancel()
                        _state.value = ExamUiState.Failed(r.message, true)
                    }
                    404, 409 -> {
                        timerJob?.cancel()
                        _message.value = r.message
                        loadTests()
                    }
                    // Network problem: keep the answers so the student can retry.
                    else -> _state.update { cur ->
                        if (cur is ExamUiState.InExam) cur.copy(submitting = false, error = r.message) else cur
                    }
                }
            }
        }
    }

    /** Leave a running test without submitting it. */
    fun quit() {
        timerJob?.cancel()
        loadTests()
    }

    /** Back from the result screen to the list of tests. */
    fun backToList() = loadTests()

    private fun startTimer(seconds: Int) {
        timerJob?.cancel()
        // elapsedRealtime is not affected by the user changing the phone's clock.
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        timerJob = viewModelScope.launch {
            while (isActive) {
                val left = ((deadline - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0)
                _state.update { s -> if (s is ExamUiState.InExam) s.copy(remainingSeconds = left) else s }
                if (left == 0) {
                    submit() // time is up: auto-submit
                    break
                }
                delay(1000)
            }
        }
    }

    override fun onCleared() {
        timerJob?.cancel()
    }

    companion object {
        /** In [starting], instead of a language: the file is being opened to read. */
        const val READ = "read"
    }
}
