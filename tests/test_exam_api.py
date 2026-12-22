from datetime import datetime, timedelta, timezone
import unittest
from uuid import uuid4

from fastapi.testclient import TestClient

from exam_test.main import app, get_store
from exam_test.models import (
    CreateTestIn,
    ExamAttemptOut,
    ExamQuestionOut,
    ExamResultOut,
    ExamTestSummary,
    ReviewedQuestionOut,
)
from exam_test.pdf_parser import parse_csv_questions, parse_text_questions


class InMemoryExamStore:
    """In-memory test double matching SupabaseExamStore's interface."""

    def __init__(self) -> None:
        self.tests = {}
        self.questions = {}
        self.attempts = {}

    async def sync_from_admin(self) -> None:
        return None

    def list_tests(self):
        return [
            ExamTestSummary(
                id=tid,
                title=t["title"],
                question_count=len(self.questions.get(tid, [])),
                time_limit_seconds=t["time_limit_seconds"],
                needs_review=t["needs_review"],
            )
            for tid, t in self.tests.items()
            if t["is_published"]
        ]

    def create_test(self, payload: CreateTestIn) -> ExamTestSummary:
        tid = payload.id or str(uuid4())
        self.tests[tid] = {
            "title": payload.title,
            "time_limit_seconds": payload.time_limit_seconds,
            "is_published": payload.is_published,
            "needs_review": False,
        }
        self.questions[tid] = [q.model_dump() for q in payload.questions]
        return ExamTestSummary(
            id=tid,
            title=payload.title,
            question_count=len(payload.questions),
            time_limit_seconds=payload.time_limit_seconds,
            needs_review=False,
        )

    def start_attempt(self, test_id: str, lang: str = "hi", user_id=None) -> ExamAttemptOut:
        test = self.tests[test_id]
        qs = self.questions[test_id]
        aid = str(uuid4())
        self.attempts[aid] = {
            "test_id": test_id,
            "started_at": datetime.now(timezone.utc),
        }
        out_qs = [
            ExamQuestionOut(
                number=q["number"],
                text=(q["text_en"] or q["text_hi"]) if lang == "en" else (q["text_hi"] or q["text_en"]),
                options=q["options_en"] if lang == "en" and q["options_en"] else q["options_hi"],
            )
            for q in qs
        ]
        return ExamAttemptOut(
            attempt_id=aid,
            title=test["title"],
            remaining_seconds=test["time_limit_seconds"],
            questions=out_qs,
        )

    def submit_attempt(self, attempt_id: str, answers, lang: str = "hi") -> ExamResultOut:
        attempt = self.attempts[attempt_id]
        test = self.tests[attempt["test_id"]]
        qs = self.questions[attempt["test_id"]]
        elapsed = (datetime.now(timezone.utc) - attempt["started_at"]).total_seconds()
        status = "timed_out" if elapsed > test["time_limit_seconds"] else "completed"

        correct = wrong = unanswered = 0
        reviewed = []
        for q in qs:
            sel = answers.get(str(q["number"]))
            is_ok = sel == q["correct_option"]
            if sel is None:
                unanswered += 1
            elif is_ok:
                correct += 1
            else:
                wrong += 1
            reviewed.append(
                ReviewedQuestionOut(
                    number=q["number"],
                    text=(q["text_en"] or q["text_hi"]) if lang == "en" else (q["text_hi"] or q["text_en"]),
                    options=q["options_en"] if lang == "en" and q["options_en"] else q["options_hi"],
                    selected=sel,
                    correct_option=q["correct_option"],
                    is_correct=is_ok,
                )
            )
        return ExamResultOut(
            title=test["title"],
            status=status,
            total_questions=len(qs),
            attempted=correct + wrong,
            correct=correct,
            wrong=wrong,
            unanswered=unanswered,
            score=correct,
            questions=reviewed,
        )


class ExamApiTests(unittest.TestCase):
    def setUp(self) -> None:
        self.store = InMemoryExamStore()
        app.dependency_overrides[get_store] = lambda: self.store
        self.client = TestClient(app)

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_hindi_and_english_flow_40min_and_scoring(self) -> None:
        create_resp = self.client.post(
            "/api/exam-test/tests",
            json={
                "id": "maharaja-1",
                "title": "Maharaja Series Test 1",
                "time_limit_seconds": 2400,
                "questions": [
                    {
                        "number": 1,
                        "text_hi": "भारत की राजधानी क्या है?",
                        "text_en": "What is the capital of India?",
                        "options_hi": {"A": "मुंबई", "B": "नई दिल्ली", "C": "कोलकाता", "D": "चेन्नई"},
                        "options_en": {"A": "Mumbai", "B": "New Delhi", "C": "Kolkata", "D": "Chennai"},
                        "correct_option": "B",
                    },
                    {
                        "number": 2,
                        "text_hi": "जल का रासायनिक सूत्र क्या है?",
                        "text_en": "What is the chemical formula of water?",
                        "options_hi": {"A": "H2O", "B": "CO2", "C": "O2", "D": "NaCl"},
                        "options_en": {"A": "H2O", "B": "CO2", "C": "O2", "D": "NaCl"},
                        "correct_option": "A",
                    },
                ],
            },
        )
        self.assertEqual(create_resp.status_code, 201)

        tests_resp = self.client.get("/api/exam-test/tests")
        self.assertEqual(tests_resp.status_code, 200)
        tests = tests_resp.json()
        self.assertEqual(len(tests), 1)
        self.assertEqual(tests[0]["time_limit_seconds"], 2400)
        self.assertEqual(tests[0]["question_count"], 2)

        # Start in Hindi
        start_hi = self.client.post("/api/exam-test/tests/maharaja-1/attempts?lang=hi").json()
        self.assertEqual(start_hi["remaining_seconds"], 2400)
        self.assertEqual(start_hi["questions"][0]["text"], "भारत की राजधानी क्या है?")
        self.assertNotIn("correct_option", start_hi["questions"][0])

        # Start in English
        start_en = self.client.post("/api/exam-test/tests/maharaja-1/attempts?lang=en").json()
        self.assertEqual(start_en["questions"][0]["text"], "What is the capital of India?")

        # Submit: Q1 correct (B), Q2 wrong (C)
        submit_resp = self.client.post(
            f"/api/exam-test/attempts/{start_hi['attempt_id']}/submit",
            json={"answers": {"1": "B", "2": "C"}},
        )
        self.assertEqual(submit_resp.status_code, 200)
        result = submit_resp.json()
        self.assertEqual(result["status"], "completed")
        self.assertEqual(result["total_questions"], 2)
        self.assertEqual(result["attempted"], 2)
        self.assertEqual(result["correct"], 1)
        self.assertEqual(result["wrong"], 1)
        self.assertEqual(result["unanswered"], 0)
        self.assertEqual(result["score"], 1)

        # Simulate timeout (> 40 min)
        self.store.attempts[start_en["attempt_id"]]["started_at"] = (
            datetime.now(timezone.utc) - timedelta(seconds=2500)
        )
        timeout_resp = self.client.post(
            f"/api/exam-test/attempts/{start_en['attempt_id']}/submit",
            json={"answers": {"1": "B"}},
        )
        self.assertEqual(timeout_resp.json()["status"], "timed_out")

    def test_parse_hindi_text_questions(self) -> None:
        sample = """
        1. विद्युत धारा की दिशा उलट दी जाए तो बल की दिशा पर क्या प्रभाव पड़ेगा?
        A. बल की दिशा अपरिवर्तित रहेगी।
        B. बल की दिशा भी विपरीत हो जायेगी।
        C. बल का परिमाण शून्य हो जायेगा।
        D. कंडक्टर समानांतर घूमेगा।
        उत्तर: B
        """
        qs, needs_review = parse_text_questions(sample)
        self.assertFalse(needs_review)
        self.assertEqual(len(qs), 1)
        self.assertEqual(qs[0]["correct_option"], "B")
        self.assertIn("विपरीत", qs[0]["options_hi"]["B"])

    def test_parse_bilingual_csv(self) -> None:
        csv_data = (
            "number,text_hi,text_en,option_a_hi,option_b_hi,option_c_hi,option_d_hi,"
            "option_a_en,option_b_en,option_c_en,option_d_en,correct_option\n"
            "1,भारत की राजधानी?,Capital of India?,मुंबई,दिल्ली,कोलकाता,चेन्नई,Mumbai,Delhi,Kolkata,Chennai,B\n"
        )
        qs, needs_review = parse_csv_questions(csv_data)
        self.assertFalse(needs_review)
        self.assertEqual(len(qs), 1)
        self.assertEqual(qs[0]["text_en"], "Capital of India?")
        self.assertEqual(qs[0]["correct_option"], "B")


if __name__ == "__main__":
    unittest.main()
