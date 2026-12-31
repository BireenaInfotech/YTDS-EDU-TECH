"""Book Test API, mounted by app.main under /api/book-test.

Student endpoints (Android: Book Test -> Practice Test) use the Bearer token
from /auth. Admin endpoints use the same X-Admin-Key as the Exam Test admin
API and are meant for the Admin Panel's server only.

Responses reuse the Exam Test shapes (ExamTestSummary, ExamAttemptOut,
ExamResultOut) so the app shows both tests with the same screens.
"""

import os
from functools import lru_cache
from typing import Annotated, List, Literal, Optional

from fastapi import APIRouter, BackgroundTasks, Depends, File, Form, HTTPException, Path, Query, Response, UploadFile
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel

from app.rate_limiting import InMemoryRateLimiter
from exam_test.models import ExamAttemptOut, ExamResultOut, ProgressOut, SubmitAnswersIn
from exam_test.routes import AttemptId, get_student_id, require_admin

from .store import MAX_BOOK_BYTES, SECTIONS, BookService, BookSummary, SupabaseBookStore, section_of

router = APIRouter(prefix="/api/book-test", tags=["Book Test"])

Lang = Literal["hi", "en"]
SectionName = Literal[tuple(SECTIONS)]
BookId = Annotated[str, Path(min_length=1, max_length=100, pattern=r"^[A-Za-z0-9_\-]+$")]
StudentId = Annotated[str, Depends(get_student_id)]

# Starting a test can call the AI, which costs money: at most 10 starts per
# student per 10 minutes.
_start_limiter = InMemoryRateLimiter(window_seconds=600, max_attempts=10)


@lru_cache(maxsize=1)
def get_book_store() -> BookService:
    return SupabaseBookStore()


Store = Annotated[BookService, Depends(get_book_store)]


class BookAddedOut(BaseModel):
    id: str
    title: str
    chunk_count: int
    needs_review: bool
    is_published: bool


class PoolOut(BaseModel):
    book_id: str
    lang: str
    added: int
    pool_size: int


class BookSyncOut(BaseModel):
    synced: int
    skipped: int
    unpublished: int
    needs_review: List[str]


# --- Student ---------------------------------------------------------------


@router.get("/books", response_model=List[BookSummary])
def list_books(store: Store, _student: StudentId, section: SectionName = Query("book")):
    return store.list_books(section)


@router.get("/progress", response_model=ProgressOut)
def my_progress(store: Store, student_id: StudentId, section: SectionName = Query("book")):
    return store.progress(student_id, section)


@router.get("/books/{book_id}/cover", response_class=Response)
def book_cover(book_id: BookId, store: Store, _student: StudentId):
    """The book's cover (first PDF page) as a JPEG."""
    return Response(store.get_cover(book_id), media_type="image/jpeg")


@router.get("/books/{book_id}/file", response_class=Response)
def book_file(book_id: BookId, store: Store, _student: StudentId):
    """The original PDF or text, for sections students can read (every one except Book Test)."""
    content, media_type = store.get_file(book_id, os.environ.get("ADMIN_API_URL", "").strip())
    return Response(content, media_type=media_type, headers={"X-Content-Type-Options": "nosniff"})


@router.post("/books/{book_id}/attempts", response_model=ExamAttemptOut, status_code=201)
def start_book_test(book_id: BookId, store: Store, student_id: StudentId, background: BackgroundTasks,
                    lang: Lang = Query("hi")):
    try:
        _start_limiter.check(f"book-start:{student_id}")
    except RuntimeError:
        raise HTTPException(429, "Too many tests started. Please wait a few minutes and try again.")
    attempt = store.start_attempt(book_id=book_id, user_id=student_id, lang=lang)
    background.add_task(store.top_up_pool, book_id, lang)  # runs after the student has the test
    return attempt


@router.post("/attempts/{attempt_id}/submit", response_model=ExamResultOut)
def submit_book_test(
    attempt_id: AttemptId,
    payload: SubmitAnswersIn,
    store: Store,
    student_id: StudentId,
    lang: Lang = Query("hi"),  # accepted for symmetry with Exam Test; questions are already in one language
):
    return store.submit_attempt(attempt_id=attempt_id, user_id=student_id, answers=payload.answers)


# --- Admin (server-to-server) ----------------------------------------------


@router.post("/books", response_model=BookAddedOut, status_code=201, dependencies=[Depends(require_admin)])
async def upload_book(
    store: Store,
    title: Annotated[str, Form(min_length=1, max_length=200)],
    file: Annotated[UploadFile, File(description="Book as PDF or UTF-8 text")],
    book_id: Annotated[Optional[str], Form(alias="id", max_length=100, pattern=r"^[A-Za-z0-9_\-]+$")] = None,
    publish: Annotated[bool, Form()] = True,
):
    if book_id and section_of(book_id) is not SECTIONS["book"]:
        raise HTTPException(422, "This id is reserved for files synced from the Admin Panel.")
    data = bytearray()
    while chunk := await file.read(1024 * 1024):
        data.extend(chunk)
        if len(data) > MAX_BOOK_BYTES:
            raise HTTPException(413, "Book file is larger than 50 MB.")
    # Parsing a big PDF and saving it is blocking work: keep it off the event loop.
    return await run_in_threadpool(store.add_book, book_id, title.strip(), bytes(data),
                                   file.content_type or "", file.filename or "", publish=publish)


@router.post("/books/{book_id}/generate", response_model=PoolOut, dependencies=[Depends(require_admin)])
def pregenerate_questions(book_id: BookId, store: Store, lang: Lang = Query("hi"),
                          count: int = Query(40, ge=5, le=200)):
    """Fill the question pool ahead of time so students do not wait for the AI."""
    return store.warm_pool(book_id, lang, count)


@router.post("/admin/sync", response_model=BookSyncOut, dependencies=[Depends(require_admin)])
def sync_books_from_admin(store: Store):
    admin_url = os.environ.get("ADMIN_API_URL", "").strip()
    if not admin_url:
        raise HTTPException(503, "ADMIN_API_URL is not set on the server.")
    return store.sync_from_admin(admin_url)
