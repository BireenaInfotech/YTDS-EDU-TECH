"""Exam Test API, mounted by app.main under /api/exam-test.

Students (Android app, Exam Test -> Practice Test) call the first three
endpoints with the same Bearer token they got from /auth. The attempt is tied
to the student from that token; the app never sends a user id.

The admin endpoints need the X-Admin-Key header to equal EXAM_ADMIN_API_KEY.
They are meant to be called server-to-server by the Admin Panel's backend,
never from a browser or from the app. If EXAM_ADMIN_API_KEY is not set, they
are switched off.
"""

import hmac
import os
from functools import lru_cache
from typing import Annotated, List, Literal, Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Path, Query

from app.routes.auth import get_user_token

from .models import (
    CreateTestIn,
    ExamAttemptOut,
    ExamResultOut,
    ExamTestSummary,
    ProgressOut,
    SubmitAnswersIn,
    SyncResultOut,
)
from .store import EXAM_SECTIONS, ExamService, SupabaseExamStore

router = APIRouter(prefix="/api/exam-test", tags=["Exam Test"])

Lang = Literal["hi", "en"]
SectionName = Literal[tuple(EXAM_SECTIONS)]
TestId = Annotated[str, Path(min_length=1, max_length=100, pattern=r"^[A-Za-z0-9_\-]+$")]
AttemptId = Annotated[
    str,
    Path(pattern=r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"),
]


@lru_cache(maxsize=1)
def get_exam_store() -> ExamService:
    return SupabaseExamStore()


def get_student_id(auth: tuple = Depends(get_user_token)) -> str:
    user_id, _token = auth
    return user_id


def require_admin(x_admin_key: Annotated[Optional[str], Header()] = None) -> None:
    expected = os.environ.get("EXAM_ADMIN_API_KEY", "").strip()
    if not expected:
        raise HTTPException(503, "Exam admin API is disabled: set EXAM_ADMIN_API_KEY on the server.")
    if not x_admin_key or not hmac.compare_digest(x_admin_key.encode(), expected.encode()):
        raise HTTPException(401, "Invalid admin key.")


Store = Annotated[ExamService, Depends(get_exam_store)]
StudentId = Annotated[str, Depends(get_student_id)]


# --- Student ---------------------------------------------------------------


@router.get("/tests", response_model=List[ExamTestSummary])
def list_exam_tests(store: Store, _student: StudentId, section: SectionName = Query("exam")):
    return store.list_tests(section)


@router.get("/progress", response_model=ProgressOut)
def my_progress(store: Store, student_id: StudentId, section: SectionName = Query("exam")):
    return store.progress(student_id, section)


@router.post("/tests/{test_id}/attempts", response_model=ExamAttemptOut, status_code=201)
def start_exam_attempt(test_id: TestId, store: Store, student_id: StudentId, lang: Lang = Query("hi")):
    return store.start_attempt(test_id=test_id, user_id=student_id, lang=lang)


@router.post("/attempts/{attempt_id}/submit", response_model=ExamResultOut)
def submit_exam_attempt(
    attempt_id: AttemptId,
    payload: SubmitAnswersIn,
    store: Store,
    student_id: StudentId,
    lang: Lang = Query("hi"),
):
    return store.submit_attempt(attempt_id=attempt_id, user_id=student_id, answers=payload.answers, lang=lang)


# --- Admin (server-to-server) ----------------------------------------------


@router.post("/tests", response_model=ExamTestSummary, status_code=201, dependencies=[Depends(require_admin)])
def create_exam_test(payload: CreateTestIn, store: Store):
    return store.create_test(payload)


@router.post("/admin/sync", response_model=SyncResultOut, dependencies=[Depends(require_admin)])
def sync_exam_tests_from_admin(store: Store):
    admin_url = os.environ.get("ADMIN_API_URL", "").strip()
    if not admin_url:
        raise HTTPException(503, "ADMIN_API_URL is not set on the server.")
    return store.sync_from_admin(admin_url)
