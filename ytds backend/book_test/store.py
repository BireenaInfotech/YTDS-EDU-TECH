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

import logging
import os
import random
import threading
from collections import Counter
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, List, Optional, Sequence, Tuple
from uuid import uuid4

import httpx
from fastapi import HTTPException

from exam_test.models import (
    OPTION_LETTERS,
    ExamAttemptOut,
    ExamQuestionOut,
    ExamResultOut,
    ExamTestSummary,
    ReviewedQuestionOut,
)
from exam_test.store import SUBMIT_GRACE_SECONDS, _download, _parse_ts, _safe_file_url

from . import generator
from .text import DEFAULT_CHUNK_CHARS, chunk_text, extract_book_text

logger = logging.getLogger(__name__)


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, "") or default)
    except ValueError:
        return default


QUESTIONS_PER_TEST = _env_int("BOOK_QUESTIONS_PER_TEST", 20)
TIME_LIMIT_SECONDS = _env_int("BOOK_TEST_TIME_LIMIT_SECONDS", 1800)  # 30 minutes
MIN_QUESTIONS = 5  # below this, no test is started
CHUNKS_PER_CALL = _env_int("BOOK_CHUNKS_PER_CALL", 3)
CHUNK_CHARS = _env_int("BOOK_CHUNK_CHARS", DEFAULT_CHUNK_CHARS)
MAX_CALLS_PER_START = 2  # bounds how long a student waits
MAX_BOOK_BYTES = 50 * 1024 * 1024
LANGS = ("hi", "en")

# One generation at a time per (book, language) in this process, so twenty
# students opening the same new book do not trigger twenty AI calls.
_pool_locks: Dict[Tuple[str, str], threading.Lock] = {}
_pool_locks_guard = threading.Lock()


def _pool_lock(book_id: str, lang: str) -> threading.Lock:
    with _pool_locks_guard:
        return _pool_locks.setdefault((book_id, lang), threading.Lock())


def _now() -> datetime:
    return datetime.now(timezone.utc)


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
    def _get_attempt(self, attempt_id: str) -> Optional[Dict[str, Any]]: ...
    def _finish_attempt(self, attempt_id: str, update: Dict[str, Any]) -> bool: ...
    def _book_versions(self) -> Dict[str, int]: ...
    def _save_book(self, book_row: Dict[str, Any], chunks: List[str]) -> None:
        """Upsert the book, replace its chunks and drop its old questions, in one transaction."""

    # --- AI question pool --------------------------------------------------

    def ensure_pool(self, book_id: str, lang: str, target: int, max_calls: int, http=None) -> List[Dict[str, Any]]:
        with _pool_lock(book_id, lang):
            pool = self._questions(book_id, lang)
            indices = self._chunk_indices(book_id)
            calls = 0
            while len(pool) < target and calls < max_calls and indices:
                calls += 1
                # Prefer the parts of the book with the fewest questions so
                # far, so tests cover the whole book, not just chapter 1.
                coverage = Counter(q["chunk_idx"] for q in pool)
                shuffled = random.sample(indices, len(indices))
                picked = sorted(sorted(shuffled, key=lambda i: coverage[i])[:CHUNKS_PER_CALL])
                excerpts = self._chunks(book_id, picked)
                want = min(target - len(pool) + 5, 25)
                known = {q["fingerprint"] for q in pool}
                new = [q for q in generator.generate_mcqs(excerpts, lang, want, http=http) if q["fingerprint"] not in known]
                if new:
                    self._insert_questions(book_id, new)
                    pool = self._questions(book_id, lang)
            return pool

    # --- student endpoints -------------------------------------------------

    def list_books(self) -> List[ExamTestSummary]:
        return [
            ExamTestSummary(
                id=b["id"],
                title=b["title"],
                question_count=QUESTIONS_PER_TEST,
                time_limit_seconds=TIME_LIMIT_SECONDS,
            )
            for b in self._published_books()
            if (b.get("chunk_count") or 0) > 0
        ]

    def start_attempt(self, book_id: str, user_id: str, lang: str, http=None) -> ExamAttemptOut:
        book = self._get_book(book_id)
        if not book or not book.get("is_published") or not (book.get("chunk_count") or 0):
            raise HTTPException(404, "Book not found.")

        pool = self.ensure_pool(book_id, lang, QUESTIONS_PER_TEST, MAX_CALLS_PER_START, http=http)
        if len(pool) < MIN_QUESTIONS:
            raise HTTPException(503, "Could not create enough questions from this book right now. Please try again.")

        # A fresh random set each attempt, shown in book order.
        picked = sorted(random.sample(pool, min(QUESTIONS_PER_TEST, len(pool))), key=lambda q: (q["chunk_idx"], q["id"]))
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
            time_limit_seconds=TIME_LIMIT_SECONDS,
            remaining_seconds=TIME_LIMIT_SECONDS,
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
        deadline = _parse_ts(attempt["started_at"]) + timedelta(seconds=TIME_LIMIT_SECONDS + SUBMIT_GRACE_SECONDS)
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
            "is_published": publish and not needs_review,
            "needs_review": needs_review,
            "chunk_count": len(chunks),
            "updated_at": updated_at or int(_now().timestamp() * 1000),
        }
        self._save_book(row, chunks)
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
        """Import published "Book Test" materials from the Admin Panel."""
        base = admin_api_url.rstrip("/")
        own = http is None
        http = http or httpx.Client(timeout=60.0, follow_redirects=False)
        synced, skipped, review = 0, 0, []
        try:
            try:
                resp = http.get(f"{base}/api/materials")
                resp.raise_for_status()
                materials = resp.json()
            except (httpx.HTTPError, ValueError) as exc:
                raise HTTPException(502, f"Could not read materials from the Admin Panel: {exc}") from exc
            if not isinstance(materials, list):
                raise HTTPException(502, "Admin Panel returned an unexpected materials format.")
            versions = self._book_versions()
            for item in materials:
                if not isinstance(item, dict) or item.get("category") != "Book Test" or not item.get("published"):
                    continue
                book_id = str(item.get("id") or "").strip()
                if not book_id:
                    continue
                updated_at = int(item.get("updated") or 0)
                if versions.get(book_id) == updated_at:
                    skipped += 1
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
        finally:
            if own:
                http.close()
        return {"synced": synced, "skipped": skipped, "needs_review": review}


class SupabaseBookStore(BookService):
    def __init__(self, client=None) -> None:
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    def _published_books(self):
        return (self.db.table("book_sources").select("id, title, chunk_count, is_published")
                .eq("is_published", True).order("created_at", desc=True).execute().data or [])

    def _get_book(self, book_id):
        rows = (self.db.table("book_sources").select("id, title, chunk_count, is_published")
                .eq("id", book_id).limit(1).execute().data)
        return rows[0] if rows else None

    def _chunk_indices(self, book_id):
        rows = self.db.table("book_chunks").select("idx").eq("book_id", book_id).order("idx").execute().data or []
        return [r["idx"] for r in rows]

    def _chunks(self, book_id, indices):
        rows = (self.db.table("book_chunks").select("idx, text").eq("book_id", book_id)
                .in_("idx", list(indices)).order("idx").execute().data or [])
        return [(r["idx"], r["text"]) for r in rows]

    def _questions(self, book_id, lang):
        return (self.db.table("book_questions")
                .select("id, chunk_idx, text, options, correct_option, fingerprint")
                .eq("book_id", book_id).eq("lang", lang).execute().data or [])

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

    def _book_versions(self):
        rows = self.db.table("book_sources").select("id, updated_at").execute().data or []
        return {r["id"]: int(r.get("updated_at") or 0) for r in rows}

    def _save_book(self, book_row, chunks):
        self.db.rpc("book_save_source", {"p_book": book_row, "p_chunks": chunks}).execute()


class InMemoryBookStore(BookService):
    """Storage for tests."""

    def __init__(self) -> None:
        self.books: Dict[str, Dict[str, Any]] = {}
        self.chunks: Dict[str, List[str]] = {}
        self.questions: List[Dict[str, Any]] = []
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
        return [q for q in self.questions if q["book_id"] == book_id and q["lang"] == lang]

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

    def _get_attempt(self, attempt_id):
        return self.attempts.get(attempt_id)

    def _finish_attempt(self, attempt_id, update):
        a = self.attempts.get(attempt_id)
        if not a or a["status"] != "in_progress":
            return False
        a.update(update)
        return True

    def _book_versions(self):
        return {k: int(v.get("updated_at") or 0) for k, v in self.books.items()}

    def _save_book(self, book_row, chunks):
        old = self.books.get(book_row["id"])
        self._order += 1
        self.books[book_row["id"]] = dict(book_row, _order=old["_order"] if old else self._order)
        self.chunks[book_row["id"]] = list(chunks)
        self.questions = [q for q in self.questions if q["book_id"] != book_row["id"]]
