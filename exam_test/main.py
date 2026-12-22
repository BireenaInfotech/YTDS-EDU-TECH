from functools import lru_cache
from typing import Annotated, List, Literal, Optional

from dotenv import load_dotenv
from fastapi import APIRouter, Depends, FastAPI, Header, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware

from .models import (
    CreateTestIn,
    ExamAttemptOut,
    ExamResultOut,
    ExamTestSummary,
    SubmitAnswersIn,
)
from .store import SupabaseExamStore

load_dotenv()

router = APIRouter(prefix="/api/exam-test", tags=["Exam Test"])

app = FastAPI(title="YTDS Exam Test API", version="1.0.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@lru_cache(maxsize=1)
def get_store() -> SupabaseExamStore:
    try:
        return SupabaseExamStore()
    except RuntimeError as exc:
        raise HTTPException(status_code=500, detail=str(exc)) from exc


def _extract_user_id(
    store: SupabaseExamStore,
    authorization: Annotated[Optional[str], Header()] = None,
) -> Optional[str]:
    if not authorization or not authorization.lower().startswith("bearer "):
        return None
    token = authorization.split(" ", 1)[1].strip()
    if not token:
        return None
    try:
        user_resp = store.client.auth.get_user(token)
        return user_resp.user.id if user_resp and user_resp.user else None
    except Exception:
        return None


@app.get("/health")
def health():
    return {"status": "ok"}


@router.get("/tests", response_model=List[ExamTestSummary])
async def list_exam_tests(store: Annotated[SupabaseExamStore, Depends(get_store)]):
    await store.sync_from_admin()
    return store.list_tests()


@router.post("/tests/{test_id}/attempts", response_model=ExamAttemptOut)
def start_exam_attempt(
    test_id: str,
    store: Annotated[SupabaseExamStore, Depends(get_store)],
    lang: Literal["hi", "en"] = Query(default="hi"),
    authorization: Annotated[Optional[str], Header()] = None,
):
    user_id = _extract_user_id(store, authorization)
    return store.start_attempt(test_id=test_id, lang=lang, user_id=user_id)


@router.post("/attempts/{attempt_id}/submit", response_model=ExamResultOut)
def submit_exam_attempt(
    attempt_id: str,
    payload: SubmitAnswersIn,
    store: Annotated[SupabaseExamStore, Depends(get_store)],
    lang: Literal["hi", "en"] = Query(default="hi"),
):
    return store.submit_attempt(attempt_id=attempt_id, answers=payload.answers, lang=lang)


@router.post("/tests", response_model=ExamTestSummary, status_code=201)
def create_exam_test(
    payload: CreateTestIn,
    store: Annotated[SupabaseExamStore, Depends(get_store)],
):
    return store.create_test(payload)


app.include_router(router)
