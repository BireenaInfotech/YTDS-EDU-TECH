from typing import Dict, List, Literal, Optional
from pydantic import BaseModel, Field

OptionLetter = Literal["A", "B", "C", "D"]


class ExamTestSummary(BaseModel):
    id: str
    title: str
    question_count: int
    time_limit_seconds: int = 2400
    needs_review: bool = False


class ExamQuestionOut(BaseModel):
    number: int
    text: str
    options: Dict[OptionLetter, str]


class ExamAttemptOut(BaseModel):
    attempt_id: str
    title: str
    remaining_seconds: int
    questions: List[ExamQuestionOut]


class SubmitAnswersIn(BaseModel):
    answers: Dict[str, str] = Field(default_factory=dict)


class ReviewedQuestionOut(BaseModel):
    number: int
    text: str
    options: Dict[OptionLetter, str]
    selected: Optional[str] = None
    correct_option: OptionLetter
    is_correct: bool


class ExamResultOut(BaseModel):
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
    number: int
    text_hi: str = ""
    text_en: str = ""
    options_hi: Dict[OptionLetter, str] = Field(default_factory=dict)
    options_en: Dict[OptionLetter, str] = Field(default_factory=dict)
    correct_option: OptionLetter


class CreateTestIn(BaseModel):
    id: Optional[str] = None
    title: str
    time_limit_seconds: int = 2400
    is_published: bool = True
    questions: List[QuestionInput]
