import os
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional
from uuid import uuid4

import httpx
from fastapi import HTTPException
from supabase import Client, create_client

from .models import (
    CreateTestIn,
    ExamAttemptOut,
    ExamQuestionOut,
    ExamResultOut,
    ExamTestSummary,
    ReviewedQuestionOut,
)
from .pdf_parser import parse_material_bytes

DEFAULT_TIME_LIMIT_SECONDS = int(os.environ.get("EXAM_TIME_LIMIT_SECONDS", "2400"))


def _pick_lang(hi_val: str, en_val: str, lang: str) -> str:
    if lang == "en":
        return en_val or hi_val
    return hi_val or en_val


def _pick_options(hi_opts: Dict[str, str], en_opts: Dict[str, str], lang: str) -> Dict[str, str]:
    primary = en_opts if lang == "en" else hi_opts
    fallback = hi_opts if lang == "en" else en_opts
    source = primary if primary and all(primary.get(k) for k in ("A", "B", "C", "D")) else fallback
    return {k: (source or {}).get(k, "") for k in ("A", "B", "C", "D")}


class SupabaseExamStore:
    def __init__(self) -> None:
        url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
        if url.endswith("/rest/v1"):
            url = url[: -len("/rest/v1")]
        key = os.environ.get("SUPABASE_SERVICE_ROLE_KEY", "").strip()
        if not url or not key:
            raise RuntimeError(
                "SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY must be set in .env"
            )
        self.client: Client = create_client(url, key)
        self.admin_api_url = os.environ.get("ADMIN_API_URL", "http://127.0.0.1:8000").rstrip("/")

    async def sync_from_admin(self) -> None:
        """Pull published 'Exam Test' materials from the Admin Panel if reachable."""
        if not self.admin_api_url:
            return
        try:
            async with httpx.AsyncClient(timeout=15.0) as http:
                resp = await http.get(f"{self.admin_api_url}/api/materials")
                if resp.status_code != 200:
                    return
                materials = resp.json()
        except httpx.HTTPError:
            return

        exam_materials = [
            m for m in materials
            if m.get("category") == "Exam Test" and m.get("published")
        ]
        if not exam_materials:
            return

        existing_rows = (
            self.client.table("exam_tests")
            .select("id, updated_at")
            .execute()
            .data
            or []
        )
        existing_map = {row["id"]: row.get("updated_at", 0) for row in existing_rows}

        async with httpx.AsyncClient(timeout=60.0) as http:
            for item in exam_materials:
                test_id = str(item["id"])
                updated_at = int(item.get("updated", 0))
                if existing_map.get(test_id) == updated_at:
                    continue

                file_info = item.get("file") or {}
                file_url = file_info.get("url", "")
                if not file_url:
                    continue
                full_url = file_url if file_url.startswith("http") else f"{self.admin_api_url}{file_url}"
                try:
                    file_resp = await http.get(full_url)
                    if file_resp.status_code != 200:
                        continue
                except httpx.HTTPError:
                    continue

                questions, needs_review = parse_material_bytes(
                    file_resp.content,
                    file_info.get("type", ""),
                    file_info.get("name", ""),
                )

                self.client.table("exam_tests").upsert({
                    "id": test_id,
                    "title": item.get("title", "Untitled Test"),
                    "category": "Exam Test",
                    "source_file_url": full_url,
                    "time_limit_seconds": DEFAULT_TIME_LIMIT_SECONDS,
                    "is_published": True,
                    "needs_review": needs_review,
                    "updated_at": updated_at,
                }).execute()

                self.client.table("exam_questions").delete().eq("test_id", test_id).execute()
                if questions:
                    rows = [{"test_id": test_id, **q} for q in questions]
                    self.client.table("exam_questions").insert(rows).execute()

    def list_tests(self) -> List[ExamTestSummary]:
        tests = (
            self.client.table("exam_tests")
            .select("id, title, time_limit_seconds, needs_review")
            .eq("is_published", True)
            .order("created_at", desc=True)
            .execute()
            .data
            or []
        )
        if not tests:
            return []

        test_ids = [t["id"] for t in tests]
        q_rows = (
            self.client.table("exam_questions")
            .select("test_id")
            .in_("test_id", test_ids)
            .execute()
            .data
            or []
        )
        counts: Dict[str, int] = {}
        for row in q_rows:
            tid = row["test_id"]
            counts[tid] = counts.get(tid, 0) + 1

        return [
            ExamTestSummary(
                id=t["id"],
                title=t["title"],
                question_count=counts.get(t["id"], 0),
                time_limit_seconds=t.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS,
                needs_review=bool(t.get("needs_review", False)),
            )
            for t in tests
        ]

    def start_attempt(
        self,
        test_id: str,
        lang: str = "hi",
        user_id: Optional[str] = None,
    ) -> ExamAttemptOut:
        test_rows = (
            self.client.table("exam_tests")
            .select("id, title, time_limit_seconds, is_published")
            .eq("id", test_id)
            .execute()
            .data
            or []
        )
        if not test_rows or not test_rows[0].get("is_published", True):
            raise HTTPException(404, "Test not found.")
        test = test_rows[0]

        q_rows = (
            self.client.table("exam_questions")
            .select("number, text_hi, text_en, options_hi, options_en")
            .eq("test_id", test_id)
            .order("number")
            .execute()
            .data
            or []
        )
        if not q_rows:
            raise HTTPException(422, "This test has no parsed questions yet.")

        attempt_id = str(uuid4())
        time_limit = int(test.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS)
        self.client.table("exam_attempts").insert({
            "id": attempt_id,
            "test_id": test_id,
            "user_id": user_id,
            "started_at": datetime.now(timezone.utc).isoformat(),
            "status": "in_progress",
            "total_questions": len(q_rows),
        }).execute()

        questions = [
            ExamQuestionOut(
                number=q["number"],
                text=_pick_lang(q.get("text_hi", ""), q.get("text_en", ""), lang),
                options=_pick_options(q.get("options_hi") or {}, q.get("options_en") or {}, lang),
            )
            for q in q_rows
        ]
        return ExamAttemptOut(
            attempt_id=attempt_id,
            title=test["title"],
            remaining_seconds=time_limit,
            questions=questions,
        )

    def submit_attempt(
        self,
        attempt_id: str,
        answers: Dict[str, str],
        lang: str = "hi",
    ) -> ExamResultOut:
        attempt_rows = (
            self.client.table("exam_attempts")
            .select("*")
            .eq("id", attempt_id)
            .execute()
            .data
            or []
        )
        if not attempt_rows:
            raise HTTPException(404, "Attempt not found.")
        attempt = attempt_rows[0]
        test_id = attempt["test_id"]

        test_rows = (
            self.client.table("exam_tests")
            .select("title, time_limit_seconds")
            .eq("id", test_id)
            .execute()
            .data
            or []
        )
        test = test_rows[0] if test_rows else {"title": "Exam Test", "time_limit_seconds": DEFAULT_TIME_LIMIT_SECONDS}
        time_limit = int(test.get("time_limit_seconds") or DEFAULT_TIME_LIMIT_SECONDS)

        started_at = datetime.fromisoformat(attempt["started_at"].replace("Z", "+00:00"))
        now = datetime.now(timezone.utc)
        elapsed_seconds = (now - started_at).total_seconds()
        status = "timed_out" if elapsed_seconds > time_limit else "completed"

        q_rows = (
            self.client.table("exam_questions")
            .select("number, text_hi, text_en, options_hi, options_en, correct_option")
            .eq("test_id", test_id)
            .order("number")
            .execute()
            .data
            or []
        )

        normalized_answers = {
            str(k): v.strip().upper()
            for k, v in answers.items()
            if v and v.strip().upper() in ("A", "B", "C", "D")
        }

        correct_count = 0
        wrong_count = 0
        unanswered_count = 0
        reviewed: List[ReviewedQuestionOut] = []

        for q in q_rows:
            num = q["number"]
            selected = normalized_answers.get(str(num))
            correct_opt = q["correct_option"]
            is_correct = selected == correct_opt

            if selected is None:
                unanswered_count += 1
            elif is_correct:
                correct_count += 1
            else:
                wrong_count += 1

            reviewed.append(
                ReviewedQuestionOut(
                    number=num,
                    text=_pick_lang(q.get("text_hi", ""), q.get("text_en", ""), lang),
                    options=_pick_options(q.get("options_hi") or {}, q.get("options_en") or {}, lang),
                    selected=selected,
                    correct_option=correct_opt,
                    is_correct=is_correct,
                )
            )

        total = len(q_rows)
        attempted = correct_count + wrong_count
        score = correct_count

        self.client.table("exam_attempts").update({
            "submitted_at": now.isoformat(),
            "status": status,
            "answers": normalized_answers,
            "total_questions": total,
            "attempted": attempted,
            "correct": correct_count,
            "wrong": wrong_count,
            "unanswered": unanswered_count,
            "score": score,
        }).eq("id", attempt_id).execute()

        return ExamResultOut(
            title=test["title"],
            status=status,
            total_questions=total,
            attempted=attempted,
            correct=correct_count,
            wrong=wrong_count,
            unanswered=unanswered_count,
            score=score,
            questions=reviewed,
        )

    def create_test(self, payload: CreateTestIn) -> ExamTestSummary:
        test_id = payload.id or str(uuid4())
        self.client.table("exam_tests").upsert({
            "id": test_id,
            "title": payload.title,
            "category": "Exam Test",
            "time_limit_seconds": payload.time_limit_seconds,
            "is_published": payload.is_published,
            "needs_review": False,
            "updated_at": int(datetime.now(timezone.utc).timestamp() * 1000),
        }).execute()

        self.client.table("exam_questions").delete().eq("test_id", test_id).execute()
        if payload.questions:
            rows = [{"test_id": test_id, **q.model_dump()} for q in payload.questions]
            self.client.table("exam_questions").insert(rows).execute()

        return ExamTestSummary(
            id=test_id,
            title=payload.title,
            question_count=len(payload.questions),
            time_limit_seconds=payload.time_limit_seconds,
            needs_review=False,
        )
