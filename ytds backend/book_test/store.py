"""Book Test rules and storage.

Flow:
  Admin uploads a book (or the Admin Panel sync imports it) -> its text is
  split into chunks and saved.
  Student picks the book and a language -> the backend takes questions from
  that book's question pool, asking Groq for more first if the pool is too
  small -> a timed attempt starts -> submit -> score and review.

Generated questions are kept in a pool per book and language, so most
students start instantly and the AI is only called when the pool runs low
(or when an admin pre-generates). Correct answers stay on the server until
the attempt is submitted.
"""

import base64
import binascii
import logging
import os
import random
import threading
from collections import Counter
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, List, Optional, Sequence, Tuple
from urllib.parse import urljoin, urlparse
from uuid import uuid4

import httpx
from fastapi import HTTPException
from postgrest.exceptions import APIError

from exam_test.models import (
    OPTION_LETTERS,
    ExamAttemptOut,
    ExamQuestionOut,
    ExamResultOut,
    ExamTestSummary,
    ProgressOut,
    ReviewedQuestionOut,
)
from exam_test.store import IST, SUBMIT_GRACE_SECONDS, _download, _parse_ts, _safe_file_url, summarize_attempts

from . import generator
from .text import DEFAULT_CHUNK_CHARS, chunk_text, extract_book_text, render_cover, render_poster

logger = logging.getLogger(__name__)


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, "") or default)
    except ValueError:
        return default


QUESTIONS_PER_TEST = _env_int("BOOK_QUESTIONS_PER_TEST", 30)
TIME_LIMIT_SECONDS = _env_int("BOOK_TEST_TIME_LIMIT_SECONDS", 1800)  # 30 minutes
MIN_QUESTIONS = 5  # below this, no test is started
CHUNKS_PER_CALL = _env_int("BOOK_CHUNKS_PER_CALL", 3)
CHUNK_CHARS = _env_int("BOOK_CHUNK_CHARS", DEFAULT_CHUNK_CHARS)
MAX_CALLS_PER_START = 3  # bounds how long a student waits
MAX_BOOK_BYTES = 50 * 1024 * 1024
LANGS = ("hi", "en")
# After each start the pool grows in the background, until it
# holds about this many questions per part of the book. 0 turns that off.
POOL_QUESTIONS_PER_CHUNK = _env_int("BOOK_POOL_QUESTIONS_PER_CHUNK", 5)
MAX_POOL = 1000
TOP_UP_QUESTIONS = 15  # few per call, so the calls spread over the whole book
TOP_UP_CALLS = 2  # together about one test's worth, so a retake gets new questions
# Questions of an older version of a book are kept for attempts that already
# use them, but marked with this chunk_idx and never given to new attempts.
RETIRED_CHUNK_IDX = -1


@dataclass(frozen=True)
class Section:
    """An app category whose tests are generated from uploaded files."""

    category: str  # name in the Admin Panel
    id_prefix: str  # tells the sections apart in book_sources
    questions: int
    seconds: int
    readable: bool  # students can open the file, so it is listed even if no test can be made from it
    langs: Tuple[str, ...] = ("hi", "en")  # languages a test can be taken in
    note: str = ""  # extra instructions for the AI
    verify: bool = False  # the AI solves every question again; those with a different answer are dropped


def _subject(category: str, id_prefix: str, langs: Tuple[str, ...] = ("hi", "en"), note: str = "",
             questions: int = 30, seconds: int = 1800, readable: bool = True, verify: bool = False) -> Section:
    """A category whose test size can be changed in .env, e.g.
    SCIENCE_QUESTIONS_PER_TEST and SCIENCE_TIME_LIMIT_SECONDS."""
    env = category.upper().replace(" ", "_")
    return Section(category, id_prefix, _env_int(f"{env}_QUESTIONS_PER_TEST", questions),
                   _env_int(f"{env}_TIME_LIMIT_SECONDS", seconds), readable, langs, note, verify)


LANGUAGE_NOTE = (
    "The excerpts are {0} language lessons. Test {0} grammar, vocabulary, usage or literature exactly as taught in them, "
    "in {0} only. The rule being tested must make one option clearly correct."
)
REASONING_NOTE = (
    "The excerpts teach reasoning (series, coding, directions, blood relations and so on). Instead of asking about facts, "
    "you may write new problems of the types and methods shown there. Put all the data a problem needs in the question. "
    "Solve each problem step by step before choosing the answer, and leave out any problem that has more than one possible "
    "answer or needs a picture. Describe every person, series and code again in each question; never write "
    "\"the same person\" or \"the given series\"."
)
MATHS_NOTE = (
    "The excerpts teach mathematics. Instead of asking about facts, you may write new problems that use the formulas and "
    "methods shown there, with different numbers. Put all the data a problem needs in the question. Choose numbers that "
    "give a short exact answer. Solve each problem step by step and check the result a second way before choosing the "
    "answer; exactly one option may equal it. Leave out any problem that needs a picture. Write formulas as plain text, "
    "such as x^2 or 3/4, never LaTeX, and money in ₹. In each JSON question add \"working\", the short calculation, "
    "before \"options\", and take the answer from it."
)

SECTIONS = {
    "book": Section("Book Test", "", QUESTIONS_PER_TEST, TIME_LIMIT_SECONDS, False),
    "current-affairs": _subject("Current Affairs", "ca-"),
    "general-knowledge": _subject("General Knowledge", "gk-"),
    "science": _subject("Science", "sci-"),
    "reasoning": _subject("Reasoning", "rsn-", note=REASONING_NOTE),
    # A grammar question translated into another language makes no sense.
    "hindi": _subject("Hindi", "hin-", ("hi",), LANGUAGE_NOTE.format("Hindi")),
    "english": _subject("English", "eng-", ("en",), LANGUAGE_NOTE.format("English")),
    "mathematics": _subject("Mathematics", "math-", note=MATHS_NOTE, verify=True),
    "computer-knowledge": _subject("Computer Knowledge", "comp-"),
    "job-preparation": _subject("Job Preparation", "job-"),
    "ncert": _subject("NCERT Test", "ncert-", readable=False),
    # Reading the file first would give the quiz away.
    "daily-quiz": _subject("Daily Quiz", "quiz-", questions=10, seconds=600, readable=False),
}
_SECTION_BY_CATEGORY = {s.category: s for s in SECTIONS.values()}


def section_of(book_id: str) -> Section:
    for section in SECTIONS.values():
        if section.id_prefix and book_id.startswith(section.id_prefix):
            return section
    return SECTIONS["book"]


# One generation at a time per (book, language) in this process, so twenty
# students opening the same new book do not trigger twenty AI calls.
_pool_locks: Dict[Tuple[str, str], threading.Lock] = {}
_pool_locks_guard = threading.Lock()


def _pool_lock(book_id: str, lang: str) -> threading.Lock:
    with _pool_locks_guard:
        return _pool_locks.setdefault((book_id, lang), threading.Lock())


def _now() -> datetime:
    return datetime.now(timezone.utc)


class BookSummary(ExamTestSummary):
    # Set when GET /books/{id}/cover has an image; changes when the image may have.
    cover_version: Optional[int] = None
    published_on: Optional[str] = None  # YYYY-MM-DD, Indian time
    can_test: bool = True  # False: the file can only be read (a scanned PDF)
    langs: List[str] = ["hi", "en"]  # languages a test can be taken in


def _title_key(title: Any) -> str:
    return " ".join(str(title or "").split()).casefold()


class BookService:
    """Business rules. Subclasses provide storage."""

    # --- storage interface -------------------------------------------------

    def _published_books(self) -> List[Dict[str, Any]]: ...
    def _get_book(self, book_id: str) -> Optional[Dict[str, Any]]: ...
    def _chunk_indices(self, book_id: str) -> List[int]: ...
    def _chunks(self, book_id: str, indices: Sequence[int]) -> List[Tuple[int, str]]: ...
    def _questions(self, book_id: str, lang: str) -> List[Dict[str, Any]]: ...
    def _insert_questions(self, book_id: str, rows: List[Dict[str, Any]]) -> None:
        """Insert, silently skipping questions whose fingerprint already exists."""
    def _questions_by_ids(self, ids: Sequence[str]) -> List[Dict[str, Any]]: ...
    def _insert_attempt(self, row: Dict[str, Any]) -> None: ...
    def _finished_attempts(self, user_id: str) -> List[Dict[str, Any]]: ...
    def _get_attempt(self, attempt_id: str) -> Optional[Dict[str, Any]]: ...
    def _finish_attempt(self, attempt_id: str, update: Dict[str, Any]) -> bool: ...
    def _all_chunks(self, book_id: str) -> List[str]: ...
    def _update_book(self, book_row: Dict[str, Any]) -> None:
        """Change an existing book's details; its text and questions stay."""
    def _seen_question_ids(self, book_id: str, user_id: str) -> set: ...
    def _book_meta(self) -> Dict[str, Dict[str, Any]]:
        """id -> {updated_at, source_file_url, is_published, needs_review} for every book."""
    def _set_published(self, book_id: str, published: bool) -> None: ...
    def _cover_versions(self) -> Optional[Dict[str, int]]:
        """book id -> version of its stored cover. None if covers cannot be stored."""
    def _get_cover(self, book_id: str) -> Optional[bytes]: ...
    def _save_cover(self, book_id: str, image: Optional[bytes], version: int) -> None:
        """Store the cover, or remove the old one if image is None."""
    def _save_book(self, book_row: Dict[str, Any], chunks: List[str]) -> None:
        """Upsert the book, replace its chunks and retire its old questions, in one transaction."""

    # --- AI question pool --------------------------------------------------

    def ensure_pool(self, book_id: str, lang: str, target: int, max_calls: int, http=None) -> List[Dict[str, Any]]:
        pool = self._questions(book_id, lang)
        if len(pool) >= target:
            return pool  # do not wait for a background top-up of this book
        with _pool_lock(book_id, lang):
            pool = self._questions(book_id, lang)
            indices = self._chunk_indices(book_id)
            calls = 0
            while len(pool) < target and calls < max_calls and indices:
                calls += 1
                pool = self._generate_once(book_id, lang, pool, indices, min(target - len(pool) + 5, 25), http)
            return pool

    def _generate_once(self, book_id: str, lang: str, pool: List[Dict[str, Any]], indices: List[int],
                       want: int, http=None) -> List[Dict[str, Any]]:
        """One AI request. Returns the pool afterwards. Call with the pool lock held."""
        # Prefer the parts of the book with the fewest questions so far, so
        # tests cover the whole book, not just chapter 1.
        coverage = Counter(q["chunk_idx"] for q in pool)
        shuffled = random.sample(indices, len(indices))
        picked = sorted(sorted(shuffled, key=lambda i: coverage[i])[:CHUNKS_PER_CALL])
        excerpts = self._chunks(book_id, picked)
        known = {q["fingerprint"] for q in pool}
        section = section_of(book_id)
        questions = generator.generate_mcqs(excerpts, lang, want, http=http, note=section.note)
        new = [q for q in questions if q["fingerprint"] not in known]
        if section.verify:
            new = generator.keep_verified(new, http=http)
        if not new:
            return pool
        self._insert_questions(book_id, new)
        return self._questions(book_id, lang)

    def top_up_pool(self, book_id: str, lang: str, http=None) -> None:
        """Add questions from parts of the book that have few. Runs after the
        student already has their test, so it must never raise."""
        lock = _pool_lock(book_id, lang)
        if not lock.acquire(blocking=False):
            return  # someone is already generating for this book
        try:
            indices = self._chunk_indices(book_id)
            pool = self._questions(book_id, lang)
            goal = min(len(indices) * POOL_QUESTIONS_PER_CHUNK, MAX_POOL)
            for _ in range(TOP_UP_CALLS):
                if len(pool) >= goal:
                    break
                pool = self._generate_once(book_id, lang, pool, indices, TOP_UP_QUESTIONS, http)
        except HTTPException as exc:
            logger.warning("Question top-up for book %s skipped: %s", book_id, exc.detail)
        except Exception:
            logger.exception("Question top-up for book %s failed", book_id)
        finally:
            lock.release()

    def _pick_questions(self, pool: List[Dict[str, Any]], seen: set, count: int) -> List[Dict[str, Any]]:
        """Random questions, ones this student has not had before first."""
        fresh = [q for q in pool if q["id"] not in seen]
        old = [q for q in pool if q["id"] in seen]
        picked = random.sample(fresh, min(count, len(fresh)))
        picked += random.sample(old, min(count - len(picked), len(old)))
        return sorted(picked, key=lambda q: (q["chunk_idx"], q["id"]))

    # --- student endpoints -------------------------------------------------

    def list_books(self, section_name: str = "book") -> List[BookSummary]:
        section = SECTIONS[section_name]
        covers = self._cover_versions() or {}
        return [
            BookSummary(
                id=b["id"],
                title=b["title"],
                question_count=section.questions,
                time_limit_seconds=section.seconds,
                cover_version=covers.get(b["id"]),
                published_on=_parse_ts(b["created_at"]).astimezone(IST).date().isoformat() if b.get("created_at") else None,
                can_test=(b.get("chunk_count") or 0) > 0,
                langs=list(section.langs),
            )
            for b in self._published_books()
            if section_of(b["id"]) is section and (section.readable or (b.get("chunk_count") or 0) > 0)
        ]

    def get_cover(self, book_id: str) -> bytes:
        book = self._get_book(book_id)
        image = self._get_cover(book_id) if book and book.get("is_published") else None
        if not image:
            raise HTTPException(404, "This book has no cover image.")
        return image

    def get_file(self, book_id: str, admin_api_url: str, http: Optional[httpx.Client] = None) -> Tuple[bytes, str]:
        """The original file, fetched from the Admin Panel, and its type."""
        book = self._get_book(book_id)
        if not book or not book.get("is_published") or not book.get("source_file_url") or not section_of(book_id).readable:
            raise HTTPException(404, "File not found.")
        # Only the path is taken from the database: the host is always the configured one.
        url = urljoin(admin_api_url.rstrip("/") + "/", urlparse(book["source_file_url"]).path) if admin_api_url else None
        own = http is None
        http = http or httpx.Client(timeout=20.0, follow_redirects=False)
        try:
            content = _download(http, url, MAX_BOOK_BYTES) if url else None
        finally:
            if own:
                http.close()
        if content is None:
            raise HTTPException(503, "This file cannot be opened right now. Please try again later.")
        return content, "application/pdf" if content.startswith(b"%PDF-") else "text/plain; charset=utf-8"

    def progress(self, user_id: str, section_name: str) -> ProgressOut:
        section = SECTIONS[section_name]
        return summarize_attempts([a for a in self._finished_attempts(user_id) if section_of(a["book_id"]) is section])

    def start_attempt(self, book_id: str, user_id: str, lang: str, http=None) -> ExamAttemptOut:
        book = self._get_book(book_id)
        if not book or not book.get("is_published") or not (book.get("chunk_count") or 0):
            raise HTTPException(404, "Book not found.")

        section = section_of(book_id)
        if lang not in section.langs:
            raise HTTPException(422, f"{section.category} tests are not available in this language.")
        pool = self.ensure_pool(book_id, lang, section.questions, MAX_CALLS_PER_START, http=http)
        if len(pool) < MIN_QUESTIONS:
            raise HTTPException(503, "Could not create enough questions from this book right now. Please try again.")

        # A fresh random set each attempt, shown in book order.
        picked = self._pick_questions(pool, self._seen_question_ids(book_id, user_id), section.questions)
        attempt_id = str(uuid4())
        self._insert_attempt({
            "id": attempt_id,
            "book_id": book_id,
            "user_id": user_id,
            "lang": lang,
            "question_ids": [q["id"] for q in picked],
            "started_at": _now().isoformat(),
            "status": "in_progress",
            "total_questions": len(picked),
        })
        return ExamAttemptOut(
            attempt_id=attempt_id,
            test_id=book_id,
            title=book["title"],
            time_limit_seconds=section.seconds,
            remaining_seconds=section.seconds,
            questions=[
                ExamQuestionOut(number=n, text=q["text"], options=q["options"])
                for n, q in enumerate(picked, start=1)
            ],
        )

    def submit_attempt(self, attempt_id: str, user_id: str, answers: Dict[str, str]) -> ExamResultOut:
        attempt = self._get_attempt(attempt_id)
        if not attempt or str(attempt.get("user_id")) != str(user_id):
            raise HTTPException(404, "Attempt not found.")
        if attempt.get("status") != "in_progress":
            raise HTTPException(409, "This test has already been submitted.")

        now = _now()
        deadline = _parse_ts(attempt["started_at"]) + timedelta(
            seconds=section_of(attempt["book_id"]).seconds + SUBMIT_GRACE_SECONDS)
        timed_out = now > deadline

        ids = list(attempt.get("question_ids") or [])
        by_id = {q["id"]: q for q in self._questions_by_ids(ids)}
        questions = [by_id[i] for i in ids if i in by_id]

        chosen: Dict[str, str] = {}
        if not timed_out:
            valid = {str(n) for n in range(1, len(questions) + 1)}
            for key, value in answers.items():
                k, v = str(key).strip(), (value or "").strip().upper()
                if k in valid and v in OPTION_LETTERS:
                    chosen[k] = v

        correct = wrong = 0
        reviewed: List[ReviewedQuestionOut] = []
        for n, q in enumerate(questions, start=1):
            selected = chosen.get(str(n))
            is_correct = selected is not None and selected == q["correct_option"]
            if selected is not None:
                correct += is_correct
                wrong += not is_correct
            reviewed.append(ReviewedQuestionOut(
                number=n, text=q["text"], options=q["options"], selected=selected,
                correct_option=q["correct_option"], is_correct=is_correct,
            ))

        total = len(questions)
        status = "timed_out" if timed_out else "completed"
        result = {
            "status": status, "submitted_at": now.isoformat(), "answers": chosen,
            "total_questions": total, "attempted": correct + wrong, "correct": correct,
            "wrong": wrong, "unanswered": total - correct - wrong, "score": correct,
        }
        if not self._finish_attempt(attempt_id, result):
            raise HTTPException(409, "This test has already been submitted.")

        book = self._get_book(attempt["book_id"]) or {}
        return ExamResultOut(
            attempt_id=attempt_id, title=book.get("title", "Book Test"), status=status,
            total_questions=total, attempted=correct + wrong, correct=correct, wrong=wrong,
            unanswered=total - correct - wrong, score=correct, questions=reviewed,
        )

    # --- admin endpoints ---------------------------------------------------

    def add_book(self, book_id: Optional[str], title: str, content: bytes, content_type: str,
                 filename: str, source_url: Optional[str] = None, updated_at: int = 0,
                 publish: bool = True) -> Dict[str, Any]:
        text, needs_review = extract_book_text(content, content_type, filename)
        chunks = chunk_text(text, CHUNK_CHARS) if not needs_review else []
        if not chunks:
            needs_review = True
        row = {
            "id": book_id or str(uuid4()),
            "title": title[:200],
            "source_file_url": source_url,
            "is_published": publish and (not needs_review or section_of(book_id or "").readable),
            "needs_review": needs_review,
            "chunk_count": len(chunks),
            "updated_at": updated_at or int(_now().timestamp() * 1000),
        }
        if chunks and self._all_chunks(row["id"]) == chunks:
            # Same text (say, only the title changed, or the Admin Panel
            # published it again): keep the questions already made.
            self._update_book(row)
        else:
            self._save_book(row, chunks)
        self._save_cover(row["id"], render_cover(content, content_type, filename), row["updated_at"])
        return {"id": row["id"], "title": row["title"], "chunk_count": len(chunks),
                "needs_review": needs_review, "is_published": row["is_published"]}

    def warm_pool(self, book_id: str, lang: str, count: int, http=None) -> Dict[str, Any]:
        book = self._get_book(book_id)
        if not book or not (book.get("chunk_count") or 0):
            raise HTTPException(404, "Book not found.")
        before = len(self._questions(book_id, lang))
        pool = self.ensure_pool(book_id, lang, before + count, max_calls=min(10, count // 15 + 1), http=http)
        return {"book_id": book_id, "lang": lang, "added": len(pool) - before, "pool_size": len(pool)}

    def sync_from_admin(self, admin_api_url: str, http: Optional[httpx.Client] = None) -> Dict[str, Any]:
        """Import published files of every section in SECTIONS from the Admin Panel, and hide synced books that are no longer published there.

        An image is not a book: it is the poster of the book with the same
        title in the same category."""
        base = admin_api_url.rstrip("/")
        own = http is None
        http = http or httpx.Client(timeout=60.0, follow_redirects=False)
        synced, skipped, unpublished, review = 0, 0, 0, []
        try:
            try:
                resp = http.get(f"{base}/api/materials")
                resp.raise_for_status()
                materials = resp.json()
            except (httpx.HTTPError, ValueError) as exc:
                raise HTTPException(502, f"Could not read materials from the Admin Panel: {exc}") from exc
            if not isinstance(materials, list):
                raise HTTPException(502, "Admin Panel returned an unexpected materials format.")
            known = self._book_meta()
            live = set()
            books: List[Tuple[str, Dict[str, Any]]] = []
            posters: Dict[Tuple[str, str], Dict[str, Any]] = {}
            for item in materials:
                if not isinstance(item, dict) or not item.get("published"):
                    continue
                section = _SECTION_BY_CATEGORY.get(str(item.get("category")))
                material_id = str(item.get("id") or "").strip()
                if not section or not material_id:
                    continue
                book_id = section.id_prefix + material_id
                if str((item.get("file") or {}).get("type") or "").startswith("image/"):
                    posters.setdefault((section.category, _title_key(item.get("title"))), item)  # newest first
                    continue
                live.add(book_id)
                updated_at = int(item.get("updated") or 0)
                old = known.get(book_id)
                if old and int(old.get("updated_at") or 0) == updated_at:
                    if not old["is_published"] and not old["needs_review"]:
                        self._set_published(book_id, True)  # published again in the Admin Panel
                    skipped += 1
                    books.append((book_id, item))
                    continue
                info = item.get("file") or {}
                url = _safe_file_url(base, str(info.get("url") or ""))
                content = _download(http, url, MAX_BOOK_BYTES) if url else None
                if content is None:
                    review.append(book_id)
                    continue
                res = self.add_book(book_id, str(item.get("title") or "Untitled Book"), content,
                                    str(info.get("type") or ""), str(info.get("name") or ""), url, updated_at)
                if res["needs_review"]:
                    review.append(book_id)
                synced += 1
                books.append((book_id, item))
            self._sync_covers(http, base, books, posters)
            for book_id, old in known.items():
                # Books uploaded directly have no source URL: not the Admin Panel's to hide.
                if old["is_published"] and old.get("source_file_url") and book_id not in live:
                    self._set_published(book_id, False)
                    unpublished += 1
        finally:
            if own:
                http.close()
        return {"synced": synced, "skipped": skipped, "unpublished": unpublished, "needs_review": review}

    def _sync_covers(self, http: httpx.Client, base: str, books: List[Tuple[str, Dict[str, Any]]],
                     posters: Dict[Tuple[str, str], Dict[str, Any]]) -> None:
        """Give each book its poster, or its first PDF page if it has none.
        Only downloads something when the stored cover is not the right one."""
        have = self._cover_versions()
        if have is None:
            return
        for book_id, item in books:
            poster = posters.get((str(item.get("category")), _title_key(item.get("title"))))
            source = poster or item
            version = int(source.get("updated") or 0)
            if have.get(book_id) == version or (book_id, version) in self._no_cover:
                continue
            info = source.get("file") or {}
            url = _safe_file_url(base, str(info.get("url") or ""))
            content = _download(http, url, MAX_BOOK_BYTES) if url else None
            if content is None:
                continue
            ctype = str(info.get("type") or "")
            image = render_poster(content, ctype) if poster else render_cover(content, ctype, str(info.get("name") or ""))
            if image is None:
                self._no_cover.add((book_id, version))  # e.g. a text book: do not try every minute
                if poster:
                    continue  # keep the cover it has
            self._save_cover(book_id, image, version)


class SupabaseBookStore(BookService):
    def __init__(self, client=None) -> None:
        self._no_cover: set = set()
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    @staticmethod
    def _all_rows(query) -> List[Dict[str, Any]]:
        """Every row of an ordered query: Supabase returns at most 1000 at a time."""
        rows: List[Dict[str, Any]] = []
        while True:
            page = query.range(len(rows), len(rows) + 999).execute().data or []
            rows.extend(page)
            if len(page) < 1000:
                return rows

    def _published_books(self):
        return (self.db.table("book_sources").select("id, title, chunk_count, is_published, updated_at, created_at")
                .eq("is_published", True).order("created_at", desc=True).execute().data or [])

    def _get_book(self, book_id):
        rows = (self.db.table("book_sources").select("id, title, chunk_count, is_published, source_file_url")
                .eq("id", book_id).limit(1).execute().data)
        return rows[0] if rows else None

    def _chunk_indices(self, book_id):
        rows = self._all_rows(self.db.table("book_chunks").select("idx").eq("book_id", book_id).order("idx"))
        return [r["idx"] for r in rows]

    def _chunks(self, book_id, indices):
        rows = (self.db.table("book_chunks").select("idx, text").eq("book_id", book_id)
                .in_("idx", list(indices)).order("idx").execute().data or [])
        return [(r["idx"], r["text"]) for r in rows]

    def _questions(self, book_id, lang):
        return self._all_rows(
            self.db.table("book_questions")
            .select("id, chunk_idx, text, options, correct_option, fingerprint")
            .eq("book_id", book_id).eq("lang", lang).gt("chunk_idx", RETIRED_CHUNK_IDX).order("id"))

    def _insert_questions(self, book_id, rows):
        self.db.table("book_questions").upsert(
            [{"book_id": book_id, **r} for r in rows],
            on_conflict="book_id,lang,fingerprint",
            ignore_duplicates=True,
        ).execute()

    def _questions_by_ids(self, ids):
        if not ids:
            return []
        return (self.db.table("book_questions").select("id, chunk_idx, text, options, correct_option")
                .in_("id", list(ids)).execute().data or [])

    def _finished_attempts(self, user_id):
        rows = (self.db.table("book_attempts")
                .select("book_id, score, total_questions, status, submitted_at, book_sources(title)")
                .eq("user_id", user_id).neq("status", "in_progress")
                .order("submitted_at", desc=True).limit(1000).execute().data) or []
        return [dict(r, title=(r.get("book_sources") or {}).get("title") or "Test") for r in rows]

    def _insert_attempt(self, row):
        self.db.table("book_attempts").insert(row).execute()

    def _get_attempt(self, attempt_id):
        rows = (self.db.table("book_attempts").select("id, book_id, user_id, started_at, status, question_ids")
                .eq("id", attempt_id).limit(1).execute().data)
        return rows[0] if rows else None

    def _finish_attempt(self, attempt_id, update):
        res = (self.db.table("book_attempts").update(update).eq("id", attempt_id)
               .eq("status", "in_progress").execute())
        return bool(res.data)

    def _all_chunks(self, book_id):
        rows = self._all_rows(self.db.table("book_chunks").select("idx, text").eq("book_id", book_id).order("idx"))
        return [r["text"] for r in rows]

    def _update_book(self, book_row):
        self.db.table("book_sources").update(
            {k: v for k, v in book_row.items() if k != "id"}).eq("id", book_row["id"]).execute()

    def _seen_question_ids(self, book_id, user_id):
        rows = (self.db.table("book_attempts").select("question_ids").eq("book_id", book_id).eq("user_id", user_id)
                .order("started_at", desc=True).limit(50).execute().data or [])
        return {qid for r in rows for qid in (r.get("question_ids") or [])}

    def _book_meta(self):
        rows = self._all_rows(self.db.table("book_sources")
                              .select("id, updated_at, source_file_url, is_published, needs_review").order("id"))
        return {r["id"]: r for r in rows}

    def _set_published(self, book_id, published):
        self.db.table("book_sources").update({"is_published": published}).eq("id", book_id).execute()

    # Covers are optional: if the book_covers table is missing (SQL not run
    # yet) or fails, books still work and the app shows a placeholder.

    def _cover_versions(self):
        try:
            rows = self._all_rows(self.db.table("book_covers").select("book_id, version").order("book_id"))
            return {r["book_id"]: int(r["version"]) for r in rows}
        except APIError as exc:
            logger.warning("Could not list book covers (was book_test_setup.sql run?): %s", exc.message)
            return None

    def _get_cover(self, book_id):
        try:
            rows = self.db.table("book_covers").select("image_base64").eq("book_id", book_id).limit(1).execute().data
            return base64.b64decode(rows[0]["image_base64"]) if rows else None
        except (APIError, binascii.Error) as exc:
            logger.warning("Could not read the cover of book %s: %s", book_id, exc)
            return None

    def _save_cover(self, book_id, image, version):
        try:
            if image is None:
                self.db.table("book_covers").delete().eq("book_id", book_id).execute()
            else:
                self.db.table("book_covers").upsert(
                    {"book_id": book_id, "image_base64": base64.b64encode(image).decode(),
                     "version": version}).execute()
        except APIError as exc:
            logger.warning("Could not save the cover of book %s (was book_test_setup.sql run?): %s", book_id, exc.message)

    def _save_book(self, book_row, chunks):
        self.db.rpc("book_save_source", {"p_book": book_row, "p_chunks": chunks}).execute()


class InMemoryBookStore(BookService):
    """Storage for tests."""

    def __init__(self) -> None:
        self.books: Dict[str, Dict[str, Any]] = {}
        self.chunks: Dict[str, List[str]] = {}
        self.questions: List[Dict[str, Any]] = []
        self.covers: Dict[str, Tuple[bytes, int]] = {}
        self._no_cover: set = set()
        self.attempts: Dict[str, Dict[str, Any]] = {}
        self._order = 0

    def _published_books(self):
        return sorted((b for b in self.books.values() if b["is_published"]), key=lambda b: -b["_order"])

    def _get_book(self, book_id):
        return self.books.get(book_id)

    def _chunk_indices(self, book_id):
        return list(range(len(self.chunks.get(book_id, []))))

    def _chunks(self, book_id, indices):
        texts = self.chunks.get(book_id, [])
        return [(i, texts[i]) for i in sorted(indices) if i < len(texts)]

    def _questions(self, book_id, lang):
        return [q for q in self.questions if q["book_id"] == book_id and q["lang"] == lang
                and q["chunk_idx"] != RETIRED_CHUNK_IDX]

    def _insert_questions(self, book_id, rows):
        existing = {(q["book_id"], q["lang"], q["fingerprint"]) for q in self.questions}
        for r in rows:
            if (book_id, r["lang"], r["fingerprint"]) not in existing:
                self.questions.append({"id": str(uuid4()), "book_id": book_id, **r})

    def _questions_by_ids(self, ids):
        wanted = set(ids)
        return [q for q in self.questions if q["id"] in wanted]

    def _insert_attempt(self, row):
        self.attempts[row["id"]] = dict(row)

    def _finished_attempts(self, user_id):
        rows = [dict(a, title=self.books[a["book_id"]]["title"]) for a in self.attempts.values()
                if a["user_id"] == user_id and a["status"] != "in_progress"]
        return sorted(rows, key=lambda a: a["submitted_at"], reverse=True)

    def _get_attempt(self, attempt_id):
        return self.attempts.get(attempt_id)

    def _finish_attempt(self, attempt_id, update):
        a = self.attempts.get(attempt_id)
        if not a or a["status"] != "in_progress":
            return False
        a.update(update)
        return True

    def _all_chunks(self, book_id):
        return self.chunks.get(book_id, [])

    def _update_book(self, book_row):
        self.books[book_row["id"]].update(book_row)

    def _seen_question_ids(self, book_id, user_id):
        return {qid for a in self.attempts.values() if a["book_id"] == book_id and a["user_id"] == user_id
                for qid in a["question_ids"]}

    def _book_meta(self):
        return {k: dict(v) for k, v in self.books.items()}

    def _set_published(self, book_id, published):
        self.books[book_id]["is_published"] = published

    def _cover_versions(self):
        return {k: version for k, (_image, version) in self.covers.items()}

    def _get_cover(self, book_id):
        return self.covers[book_id][0] if book_id in self.covers else None

    def _save_cover(self, book_id, image, version):
        self.covers.pop(book_id, None)
        if image is not None:
            self.covers[book_id] = (image, version)

    def _save_book(self, book_row, chunks):
        old = self.books.get(book_row["id"])
        self._order += 1
        self.books[book_row["id"]] = dict(
            book_row, _order=old["_order"] if old else self._order,
            created_at=old["created_at"] if old else _now().isoformat())
        self.chunks[book_row["id"]] = list(chunks)
        for q in self.questions:
            if q["book_id"] == book_row["id"] and q["chunk_idx"] != RETIRED_CHUNK_IDX:
                q.update(chunk_idx=RETIRED_CHUNK_IDX, fingerprint=f"{q['fingerprint']}:{q['id']}")
