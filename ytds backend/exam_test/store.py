"""Exam Test logic and storage.

``ExamService`` holds all the rules (timing, one submission per attempt,
grading, admin sync). Storage is behind a small set of methods so the rules
are tested offline with ``InMemoryExamStore`` and run in production with
``SupabaseExamStore`` (service-role client: these tables have RLS enabled and
no policies, so the Android app can only reach them through this API).
"""

import logging
import os
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, List, Optional
from urllib.parse import urljoin, urlparse
from uuid import uuid4

import httpx
from fastapi import HTTPException

from .models import (
    OPTION_LETTERS,
    CreateTestIn,
    ExamAttemptOut,
    ExamQuestionOut,
    ExamResultOut,
    ExamTestSummary,
    PastAttemptOut,
    ProgressOut,
    ReviewedQuestionOut,
    SyncResultOut,
)
from .pdf_parser import parse_material_bytes

logger = logging.getLogger(__name__)

DEFAULT_TIME_LIMIT_SECONDS = int(os.environ.get("EXAM_TIME_LIMIT_SECONDS", "2400"))
# Extra time accepted after the limit, for the app's auto-submit to arrive
# over a slow network.
SUBMIT_GRACE_SECONDS = 30
RECENT_ATTEMPTS = 20
# App categories whose tests are uploaded with their answer key -> name in the Admin Panel.
EXAM_SECTIONS = {"exam": "Exam Test", "mock": "Mock Test", "test-pass": "Test Pass"}
IST = timezone(timedelta(hours=5, minutes=30))
MAX_FILE_BYTES = 10 * 1024 * 1024


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _parse_ts(value: Any) -> datetime:
    if isinstance(value, datetime):
        return value if value.tzinfo else value.replace(tzinfo=timezone.utc)
    return datetime.fromisoformat(str(value).replace("Z", "+00:00"))


def _pick_lang(hi_val: str, en_val: str, lang: str) -> str:
    if lang == "en":
        return en_val or hi_val
    return hi_val or en_val


def _pick_options(hi_opts: Dict[str, str], en_opts: Dict[str, str], lang: str) -> Dict[str, str]:
    primary = en_opts if lang == "en" else hi_opts
    fallback = hi_opts if lang == "en" else en_opts
    source = primary if primary and all(primary.get(k) for k in OPTION_LETTERS) else fallback
    return {k: (source or {}).get(k, "") for k in OPTION_LETTERS}


def summarize_attempts(rows: List[Dict[str, Any]]) -> ProgressOut:
    """My Progress from finished attempts, newest first. A timed-out test counts with its score of 0."""
    percents = [100 * r["score"] / r["total_questions"] for r in rows if r.get("total_questions")]
    return ProgressOut(
        tests_taken=len(rows),
        average_percent=round(sum(percents) / len(percents)) if percents else 0,
        best_percent=round(max(percents)) if percents else 0,
        recent=[PastAttemptOut(
            title=r["title"], status=r["status"], score=r["score"], total_questions=r["total_questions"],
            submitted_on=_parse_ts(r["submitted_at"]).astimezone(IST).date().isoformat() if r.get("submitted_at") else None,
        ) for r in rows[:RECENT_ATTEMPTS]],
    )


class ExamService:
    """Business rules. Subclasses provide storage."""

    # --- storage interface -------------------------------------------------

    def _published_tests(self, category: str) -> List[Dict[str, Any]]: ...
    def _question_counts(self, test_ids: List[str]) -> Dict[str, int]: ...
    def _get_test(self, test_id: str) -> Optional[Dict[str, Any]]: ...
    def _get_questions(self, test_id: str) -> List[Dict[str, Any]]: ...
    def _insert_attempt(self, row: Dict[str, Any]) -> None: ...
    def _get_attempt(self, attempt_id: str) -> Optional[Dict[str, Any]]: ...
    def _finished_attempts(self, user_id: str) -> List[Dict[str, Any]]:
        """The student's submitted attempts with their test's title and category, newest first."""
    def _finish_attempt(self, attempt_id: str, update: Dict[str, Any]) -> bool:
        """Apply ``update`` only if the attempt is still in progress. True if applied."""
    def _test_meta(self) -> Dict[str, Dict[str, Any]]: ...
    def _set_published(self, test_id: str, published: bool) -> None: ...
    def _save_test(self, test_row: Dict[str, Any], questions: List[Dict[str, Any]]) -> None:
        """Upsert the test and replace its questions in one transaction."""

    # --- student endpoints -------------------------------------------------

    def list_tests(self, section: str = "exam") -> List[ExamTestSummary]:
        tests = self._published_tests(EXAM_SECTIONS[section])
        counts = self._question_counts([t["id"] for t in tests]) if tests else {}
        return [
            ExamTestSummary(
                id=t["id"],
                title=t["title"],
                question_count=counts[t["id"]],
                time_limit_seconds=int(t.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS),
            )
            for t in tests
            if counts.get(t["id"], 0) > 0  # never show a test with no questions
        ]

    def progress(self, user_id: str, section: str = "exam") -> ProgressOut:
        category = EXAM_SECTIONS[section]
        return summarize_attempts([a for a in self._finished_attempts(user_id) if a["category"] == category])

    def start_attempt(self, test_id: str, user_id: str, lang: str = "hi") -> ExamAttemptOut:
        test = self._get_test(test_id)
        if not test or not test.get("is_published"):
            raise HTTPException(404, "Test not found.")
        questions = self._get_questions(test_id)
        if not questions:
            raise HTTPException(404, "Test not found.")

        time_limit = int(test.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS)
        attempt_id = str(uuid4())
        self._insert_attempt({
            "id": attempt_id,
            "test_id": test_id,
            "user_id": user_id,
            "started_at": _now().isoformat(),
            "status": "in_progress",
            "total_questions": len(questions),
        })
        return ExamAttemptOut(
            attempt_id=attempt_id,
            test_id=test_id,
            title=test["title"],
            time_limit_seconds=time_limit,
            remaining_seconds=time_limit,
            # Correct answers are never sent before the attempt is submitted.
            questions=[
                ExamQuestionOut(
                    number=q["number"],
                    text=_pick_lang(q.get("text_hi", ""), q.get("text_en", ""), lang),
                    options=_pick_options(q.get("options_hi") or {}, q.get("options_en") or {}, lang),
                )
                for q in questions
            ],
        )

    def submit_attempt(
        self, attempt_id: str, user_id: str, answers: Dict[str, str], lang: str = "hi"
    ) -> ExamResultOut:
        attempt = self._get_attempt(attempt_id)
        # Someone else's attempt looks exactly like a missing one.
        if not attempt or str(attempt.get("user_id")) != str(user_id):
            raise HTTPException(404, "Attempt not found.")
        if attempt.get("status") != "in_progress":
            raise HTTPException(409, "This test has already been submitted.")

        test = self._get_test(attempt["test_id"]) or {}
        title = test.get("title", "Exam Test")
        time_limit = int(test.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS)
        now = _now()
        deadline = _parse_ts(attempt["started_at"]) + timedelta(seconds=time_limit + SUBMIT_GRACE_SECONDS)
        timed_out = now > deadline

        questions = self._get_questions(attempt["test_id"])
        valid_numbers = {str(q["number"]) for q in questions}
        chosen: Dict[str, str] = {}
        if not timed_out:  # answers sent after the deadline are not accepted
            for key, value in answers.items():
                k = str(key).strip()
                v = (value or "").strip().upper()
                if k in valid_numbers and v in OPTION_LETTERS:
                    chosen[k] = v

        correct = wrong = 0
        reviewed: List[ReviewedQuestionOut] = []
        for q in questions:
            selected = chosen.get(str(q["number"]))
            is_correct = selected is not None and selected == q["correct_option"]
            if selected is not None:
                correct += is_correct
                wrong += not is_correct
            reviewed.append(ReviewedQuestionOut(
                number=q["number"],
                text=_pick_lang(q.get("text_hi", ""), q.get("text_en", ""), lang),
                options=_pick_options(q.get("options_hi") or {}, q.get("options_en") or {}, lang),
                selected=selected,
                correct_option=q["correct_option"],
                is_correct=is_correct,
            ))

        total = len(questions)
        status = "timed_out" if timed_out else "completed"
        result = {
            "status": status,
            "submitted_at": now.isoformat(),
            "answers": chosen,
            "total_questions": total,
            "attempted": correct + wrong,
            "correct": correct,
            "wrong": wrong,
            "unanswered": total - correct - wrong,
            "score": correct,
        }
        # Conditional update: if two submits race, only the first one wins.
        if not self._finish_attempt(attempt_id, result):
            raise HTTPException(409, "This test has already been submitted.")

        return ExamResultOut(
            attempt_id=attempt_id,
            title=title,
            status=status,
            total_questions=total,
            attempted=result["attempted"],
            correct=correct,
            wrong=wrong,
            unanswered=result["unanswered"],
            score=correct,
            questions=reviewed,
        )

    # --- admin endpoints ---------------------------------------------------

    def create_test(self, payload: CreateTestIn) -> ExamTestSummary:
        test_id = payload.id or str(uuid4())
        self._save_test(
            {
                "id": test_id,
                "title": payload.title,
                "category": "Exam Test",
                "time_limit_seconds": payload.time_limit_seconds,
                "is_published": payload.is_published,
                "needs_review": False,
                "updated_at": int(_now().timestamp() * 1000),
            },
            [q.model_dump() for q in payload.questions],
        )
        return ExamTestSummary(
            id=test_id,
            title=payload.title,
            question_count=len(payload.questions),
            time_limit_seconds=payload.time_limit_seconds,
        )

    def sync_from_admin(self, admin_api_url: str, http: Optional[httpx.Client] = None) -> SyncResultOut:
        """Import published materials of every category in EXAM_SECTIONS from the Admin Panel.

        Run on demand (POST /api/exam-test/admin/sync), never on a student
        request. Synced tests no longer published there are hidden. A material whose file has any incomplete question is saved
        unpublished and listed in ``needs_review``, so students never see a
        wrong answer key.
        """
        base = admin_api_url.rstrip("/")
        own = http is None
        http = http or httpx.Client(timeout=30.0, follow_redirects=False)
        synced = skipped = 0
        review: List[str] = []
        try:
            try:
                resp = http.get(f"{base}/api/materials")
                resp.raise_for_status()
                materials = resp.json()
            except (httpx.HTTPError, ValueError) as exc:
                raise HTTPException(502, f"Could not read materials from the Admin Panel: {exc}") from exc
            if not isinstance(materials, list):
                raise HTTPException(502, "Admin Panel returned an unexpected materials format.")

            known = self._test_meta()
            live = set()
            for item in materials:
                if not isinstance(item, dict):
                    continue
                category = item.get("category")
                if category not in EXAM_SECTIONS.values() or not item.get("published"):
                    continue
                test_id = str(item.get("id") or "").strip()
                if not test_id:
                    continue
                updated_at = int(item.get("updated") or 0)
                live.add(test_id)
                old = known.get(test_id)
                if old and int(old.get("updated_at") or 0) == updated_at:
                    if not old["is_published"] and not old["needs_review"]:
                        self._set_published(test_id, True)  # published again in the Admin Panel
                    skipped += 1
                    continue

                file_info = item.get("file") or {}
                file_url = _safe_file_url(base, str(file_info.get("url") or ""))
                content = _download(http, file_url) if file_url else None
                if content is None:
                    review.append(test_id)
                    continue

                questions, needs_review = parse_material_bytes(
                    content, str(file_info.get("type") or ""), str(file_info.get("name") or "")
                )
                if needs_review or not questions:
                    review.append(test_id)
                self._save_test(
                    {
                        "id": test_id,
                        "title": str(item.get("title") or "Untitled Test")[:200],
                        "category": category,
                        "source_file_url": file_url,
                        "time_limit_seconds": DEFAULT_TIME_LIMIT_SECONDS,
                        "is_published": bool(questions) and not needs_review,
                        "needs_review": needs_review or not questions,
                        "updated_at": updated_at,
                    },
                    questions,
                )
                synced += 1
            for test_id, old in known.items():
                # Tests created directly through the API have no source URL.
                if old["is_published"] and old.get("source_file_url") and test_id not in live:
                    self._set_published(test_id, False)
        finally:
            if own:
                http.close()
        return SyncResultOut(synced=synced, skipped=skipped, needs_review=review)


def _safe_file_url(base: str, file_url: str) -> Optional[str]:
    """Only download files hosted by the Admin Panel itself (no SSRF to other hosts)."""
    if not file_url:
        return None
    full = urljoin(base + "/", file_url)
    b, f = urlparse(base), urlparse(full)
    if f.scheme not in ("http", "https") or (f.scheme, f.netloc) != (b.scheme, b.netloc):
        logger.warning("Skipping exam file outside the Admin Panel host: %s", full)
        return None
    return full


def _download(http: httpx.Client, url: str, max_bytes: int = MAX_FILE_BYTES) -> Optional[bytes]:
    try:
        with http.stream("GET", url) as resp:
            if resp.status_code != 200:
                return None
            chunks, size = [], 0
            for chunk in resp.iter_bytes():
                size += len(chunk)
                if size > max_bytes:
                    logger.warning("Exam file too large, skipped: %s", url)
                    return None
                chunks.append(chunk)
            return b"".join(chunks)
    except httpx.HTTPError as exc:
        logger.warning("Could not download exam file %s: %s", url, exc)
        return None


class SupabaseExamStore(ExamService):
    def __init__(self, client=None) -> None:
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    def _published_tests(self, category):
        return (
            self.db.table("exam_tests")
            .select("id, title, time_limit_seconds, is_published")
            .eq("is_published", True)
            .eq("category", category)
            .order("created_at", desc=True)
            .execute()
            .data
            or []
        )

    def _question_counts(self, test_ids):
        rows = self.db.table("exam_questions").select("test_id").in_("test_id", test_ids).execute().data or []
        counts: Dict[str, int] = {}
        for row in rows:
            counts[row["test_id"]] = counts.get(row["test_id"], 0) + 1
        return counts

    def _get_test(self, test_id):
        rows = (
            self.db.table("exam_tests")
            .select("id, title, time_limit_seconds, is_published")
            .eq("id", test_id)
            .limit(1)
            .execute()
            .data
        )
        return rows[0] if rows else None

    def _get_questions(self, test_id):
        return (
            self.db.table("exam_questions")
            .select("number, text_hi, text_en, options_hi, options_en, correct_option")
            .eq("test_id", test_id)
            .order("number")
            .execute()
            .data
            or []
        )

    def _finished_attempts(self, user_id):
        rows = (self.db.table("exam_attempts")
                .select("score, total_questions, status, submitted_at, exam_tests(title, category)")
                .eq("user_id", user_id).neq("status", "in_progress")
                .order("submitted_at", desc=True).limit(1000).execute().data) or []
        tests = [r.get("exam_tests") or {} for r in rows]
        return [dict(r, title=t.get("title") or "Exam Test", category=t.get("category") or "Exam Test")
                for r, t in zip(rows, tests)]

    def _insert_attempt(self, row):
        self.db.table("exam_attempts").insert(row).execute()

    def _get_attempt(self, attempt_id):
        rows = (
            self.db.table("exam_attempts")
            .select("id, test_id, user_id, started_at, status")
            .eq("id", attempt_id)
            .limit(1)
            .execute()
            .data
        )
        return rows[0] if rows else None

    def _finish_attempt(self, attempt_id, update):
        res = (
            self.db.table("exam_attempts")
            .update(update)
            .eq("id", attempt_id)
            .eq("status", "in_progress")
            .execute()
        )
        return bool(res.data)

    def _test_meta(self):
        rows = (
            self.db.table("exam_tests")
            .select("id, updated_at, source_file_url, is_published, needs_review")
            .execute()
            .data
            or []
        )
        return {r["id"]: r for r in rows}

    def _set_published(self, test_id, published):
        self.db.table("exam_tests").update({"is_published": published}).eq("id", test_id).execute()

    def _save_test(self, test_row, questions):
        # One SQL transaction (see exam_test_setup.sql), so students never see
        # a test while its questions are half replaced.
        self.db.rpc("exam_save_test", {"p_test": test_row, "p_questions": questions}).execute()


class InMemoryExamStore(ExamService):
    """Storage for tests and local experiments."""

    def __init__(self) -> None:
        self.tests: Dict[str, Dict[str, Any]] = {}
        self.questions: Dict[str, List[Dict[str, Any]]] = {}
        self.attempts: Dict[str, Dict[str, Any]] = {}
        self._order = 0

    def _published_tests(self, category):
        rows = [t for t in self.tests.values() if t.get("is_published") and t["category"] == category]
        return sorted(rows, key=lambda t: t["_order"], reverse=True)

    def _question_counts(self, test_ids):
        return {tid: len(self.questions.get(tid, [])) for tid in test_ids}

    def _get_test(self, test_id):
        return self.tests.get(test_id)

    def _get_questions(self, test_id):
        return sorted(self.questions.get(test_id, []), key=lambda q: q["number"])

    def _insert_attempt(self, row):
        self.attempts[row["id"]] = dict(row)

    def _finished_attempts(self, user_id):
        rows = [dict(a, title=self.tests[a["test_id"]]["title"], category=self.tests[a["test_id"]]["category"]) for a in self.attempts.values()
                if a["user_id"] == user_id and a["status"] != "in_progress"]
        return sorted(rows, key=lambda a: a["submitted_at"], reverse=True)

    def _get_attempt(self, attempt_id):
        return self.attempts.get(attempt_id)

    def _finish_attempt(self, attempt_id, update):
        attempt = self.attempts.get(attempt_id)
        if not attempt or attempt["status"] != "in_progress":
            return False
        attempt.update(update)
        return True

    def _test_meta(self):
        return {tid: dict(t) for tid, t in self.tests.items()}

    def _set_published(self, test_id, published):
        self.tests[test_id]["is_published"] = published

    def _save_test(self, test_row, questions):
        existing = self.tests.get(test_row["id"])
        self._order += 1
        row = dict(test_row, _order=existing["_order"] if existing else self._order)
        self.tests[test_row["id"]] = row
        self.questions[test_row["id"]] = [dict(q) for q in questions]
