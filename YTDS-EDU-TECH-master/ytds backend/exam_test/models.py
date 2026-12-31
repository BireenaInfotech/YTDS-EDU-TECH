"""Request / response models for the Exam Test API."""

from typing import Dict, List, Literal, Optional

from pydantic import BaseModel, Field, field_validator, model_validator

OptionLetter = Literal["A", "B", "C", "D"]
OPTION_LETTERS = ("A", "B", "C", "D")

MAX_QUESTIONS = 500


class ExamTestSummary(BaseModel):
    id: str
    title: str
    question_count: int
    time_limit_seconds: int


class ExamQuestionOut(BaseModel):
    number: int
    text: str
    options: Dict[OptionLetter, str]


class ExamAttemptOut(BaseModel):
    attempt_id: str
    test_id: str
    title: str
    time_limit_seconds: int
    remaining_seconds: int
    questions: List[ExamQuestionOut]


class SubmitAnswersIn(BaseModel):
    # {"1": "B", "2": "D"}: question number -> chosen option. Unanswered
    # questions are simply left out.
    answers: Dict[str, str] = Field(default_factory=dict, max_length=MAX_QUESTIONS)


class ReviewedQuestionOut(BaseModel):
    number: int
    text: str
    options: Dict[OptionLetter, str]
    selected: Optional[OptionLetter] = None
    correct_option: OptionLetter
    is_correct: bool


class ExamResultOut(BaseModel):
    attempt_id: str
    title: str
    status: Literal["completed", "timed_out"]
    total_questions: int
    attempted: int
    correct: int
    wrong: int
    unanswered: int
    score: int
    questions: List[ReviewedQuestionOut]


class QuestionInput(BaseModel):
    number: int = Field(ge=1, le=10_000)
    text_hi: str = Field(default="", max_length=4000)
    text_en: str = Field(default="", max_length=4000)
    options_hi: Dict[OptionLetter, str] = Field(default_factory=dict)
    options_en: Dict[OptionLetter, str] = Field(default_factory=dict)
    correct_option: OptionLetter

    @model_validator(mode="after")
    def _check_complete(self) -> "QuestionInput":
        self.text_hi = self.text_hi.strip()
        self.text_en = self.text_en.strip()
        self.options_hi = {k: v.strip() for k, v in self.options_hi.items()}
        self.options_en = {k: v.strip() for k, v in self.options_en.items()}

        def complete(text: str, options: Dict[str, str]) -> bool:
            return bool(text) and all(options.get(k) for k in OPTION_LETTERS)

        if not (complete(self.text_hi, self.options_hi) or complete(self.text_en, self.options_en)):
            raise ValueError(
                f"question {self.number}: needs the question text and all four options "
                "(A-D) in Hindi or English"
            )
        return self


class CreateTestIn(BaseModel):
    id: Optional[str] = Field(default=None, min_length=1, max_length=100, pattern=r"^[A-Za-z0-9_\-]+$")
    title: str = Field(min_length=1, max_length=200)
    time_limit_seconds: int = Field(default=2400, ge=60, le=6 * 60 * 60)
    is_published: bool = True
    questions: List[QuestionInput] = Field(min_length=1, max_length=MAX_QUESTIONS)

    @field_validator("title")
    @classmethod
    def _strip_title(cls, v: str) -> str:
        v = v.strip()
        if not v:
            raise ValueError("title must not be empty")
        return v

    @field_validator("questions")
    @classmethod
    def _unique_numbers(cls, questions: List[QuestionInput]) -> List[QuestionInput]:
        numbers = [q.number for q in questions]
        if len(numbers) != len(set(numbers)):
            raise ValueError("question numbers must be unique")
        return questions


class SyncResultOut(BaseModel):
    synced: int
    skipped: int
    needs_review: List[str]


class PastAttemptOut(BaseModel):
    title: str
    status: str  # "completed" or "timed_out"
    score: int
    total_questions: int
    submitted_on: Optional[str] = None  # YYYY-MM-DD, India time


class ProgressOut(BaseModel):
    """One student's results in one section (My Progress)."""

    tests_taken: int
    average_percent: int
    best_percent: int
    recent: List[PastAttemptOut]  # newest first
