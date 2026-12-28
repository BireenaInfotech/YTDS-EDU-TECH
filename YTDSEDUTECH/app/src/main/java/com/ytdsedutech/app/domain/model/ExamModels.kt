package com.ytdsedutech.app.domain.model

/** Mirrors the backend's /api/exam-test models (exam_test/models.py). */

data class ExamTestSummary(
    val id: String,
    val title: String,
    val question_count: Int,
    val time_limit_seconds: Int,
    /** Book Test only: set when the book has a cover image. */
    val cover_version: Long? = null,
    /** Current Affairs only: YYYY-MM-DD. */
    val published_on: String? = null,
    /** Current Affairs only: false if the file can be read but has no test. */
    val can_test: Boolean? = null
)

data class ExamQuestion(
    val number: Int,
    val text: String,
    /** "A".."D" -> option text */
    val options: Map<String, String>
)

data class ExamAttempt(
    val attempt_id: String,
    val test_id: String,
    val title: String,
    val time_limit_seconds: Int,
    val remaining_seconds: Int,
    val questions: List<ExamQuestion>
)

data class SubmitAnswersRequest(
    /** question number (as text) -> chosen option "A".."D" */
    val answers: Map<String, String>
)

data class ReviewedQuestion(
    val number: Int,
    val text: String,
    val options: Map<String, String>,
    val selected: String?,
    val correct_option: String,
    val is_correct: Boolean
)

data class ExamResult(
    val attempt_id: String,
    val title: String,
    /** "completed" or "timed_out" */
    val status: String,
    val total_questions: Int,
    val attempted: Int,
    val correct: Int,
    val wrong: Int,
    val unanswered: Int,
    val score: Int,
    val questions: List<ReviewedQuestion>
)
