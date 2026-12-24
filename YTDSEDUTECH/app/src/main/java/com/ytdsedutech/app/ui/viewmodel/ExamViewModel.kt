package com.ytdsedutech.app.ui.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ytdsedutech.app.data.remote.ApiService
import com.ytdsedutech.app.data.repository.AuthRepository
import com.ytdsedutech.app.domain.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    data class Finished(val result: ExamResult) : ExamUiState
    data class Failed(val message: String, val sessionExpired: Boolean = false) : ExamUiState
}

/**
 * Exam Test -> Practice Test. The backend keeps the answer key and the clock;
 * the countdown here is only for display and for auto-submitting at 0.
 */
class ExamViewModel(
    private val api: ApiService,
    private val auth: AuthRepository
) : ViewModel() {

    private val _state = MutableStateFlow<ExamUiState>(ExamUiState.Loading)
    val state: StateFlow<ExamUiState> = _state.asStateFlow()

    /** "hi" or "en": language the questions are shown in. */
    private val _lang = MutableStateFlow("hi")
    val lang: StateFlow<String> = _lang.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var timerJob: Job? = null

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
            _state.value = when (val r = auth.withAuth { api.getExamTests(it) }) {
                is ApiResult.Success -> ExamUiState.TestList(r.data)
                is ApiResult.Error -> ExamUiState.Failed(r.message, r.code == 401)
            }
        }
    }

    fun start(test: ExamTestSummary) {
        if (_busy.value) return
        _busy.value = true
        _message.value = null
        viewModelScope.launch {
            when (val r = auth.withAuth { api.startExamAttempt(it, test.id, _lang.value) }) {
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
            when (val r = auth.withAuth { api.submitExamAttempt(it, s.attempt.attempt_id, _lang.value, request) }) {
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
}
