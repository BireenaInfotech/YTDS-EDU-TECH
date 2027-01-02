"""Offline tests for the Exam Test API (in-memory store, mocked auth).

Run with: python -m pytest tests/test_exam_test.py -v
"""

import os

os.environ.setdefault("SUPABASE_URL", "https://mock.supabase.co")
os.environ.setdefault("SUPABASE_KEY", "mock_key")
os.environ.setdefault("SUPABASE_SERVICE_ROLE_KEY", "mock_service_role_key")

from datetime import datetime, timedelta, timezone
from pathlib import Path

import httpx
import pytest
from typing import Optional

from fastapi import Header, HTTPException
from fastapi.testclient import TestClient

from app.main import app
from app.routes.auth import get_user_token
from exam_test.pdf_parser import parse_csv_questions, parse_material_bytes, parse_text_questions
from exam_test.routes import get_exam_store
from exam_test.store import InMemoryExamStore

ROOT = Path(__file__).resolve().parent.parent
STUDENT = "11111111-1111-1111-1111-111111111111"
OTHER = "22222222-2222-2222-2222-222222222222"
ADMIN_KEY = "test-admin-key-123"

TEST_PAYLOAD = {
    "id": "gk-1",
    "title": "GK Practice",
    "time_limit_seconds": 600,
    "questions": [
        {
            "number": 1,
            "text_hi": "भारत की राजधानी?",
            "text_en": "Capital of India?",
            "options_hi": {"A": "मुंबई", "B": "नई दिल्ली", "C": "कोलकाता", "D": "चेन्नई"},
            "options_en": {"A": "Mumbai", "B": "New Delhi", "C": "Kolkata", "D": "Chennai"},
            "correct_option": "B",
        },
        {
            "number": 2,
            "text_en": "H2O is?",
            "options_en": {"A": "Water", "B": "Salt", "C": "Gold", "D": "Air"},
            "correct_option": "A",
        },
        {
            "number": 3,
            "text_en": "2 + 2 = ?",
            "options_en": {"A": "3", "B": "5", "C": "4", "D": "6"},
            "correct_option": "C",
        },
    ],
}


@pytest.fixture
def store():
    return InMemoryExamStore()


@pytest.fixture
def client(store, monkeypatch):
    current = {"user": STUDENT}

    def fake_user_token(authorization: Optional[str] = Header(None)):
        if not authorization:
            raise HTTPException(401, "Missing authorization header")
        return current["user"], "token"

    app.dependency_overrides[get_exam_store] = lambda: store
    app.dependency_overrides[get_user_token] = fake_user_token
    monkeypatch.setenv("EXAM_ADMIN_API_KEY", ADMIN_KEY)
    c = TestClient(app)
    c.current = current
    yield c
    app.dependency_overrides.clear()


AUTH = {"Authorization": "Bearer t"}
ADMIN = {"X-Admin-Key": ADMIN_KEY}


def _create(client, payload=TEST_PAYLOAD):
    r = client.post("/api/exam-test/tests", json=payload, headers=ADMIN)
    assert r.status_code == 201, r.text
    return r.json()


def _start(client, test_id="gk-1", lang="en"):
    r = client.post(f"/api/exam-test/tests/{test_id}/attempts?lang={lang}", headers=AUTH)
    assert r.status_code == 201, r.text
    return r.json()


# --- auth -----------------------------------------------------------------


def test_student_endpoints_require_login(client):
    _create(client)
    assert client.get("/api/exam-test/tests").status_code == 401
    assert client.post("/api/exam-test/tests/gk-1/attempts").status_code == 401
    r = client.post(f"/api/exam-test/attempts/{STUDENT}/submit", json={"answers": {}})
    assert r.status_code == 401


def test_create_test_requires_admin_key(client):
    assert client.post("/api/exam-test/tests", json=TEST_PAYLOAD).status_code == 401
    r = client.post("/api/exam-test/tests", json=TEST_PAYLOAD, headers={"X-Admin-Key": "wrong"})
    assert r.status_code == 401
    # A student token is not an admin key.
    assert client.post("/api/exam-test/tests", json=TEST_PAYLOAD, headers=AUTH).status_code == 401


def test_admin_api_disabled_without_key(client, monkeypatch):
    monkeypatch.delenv("EXAM_ADMIN_API_KEY")
    r = client.post("/api/exam-test/tests", json=TEST_PAYLOAD, headers=ADMIN)
    assert r.status_code == 503


# --- student flow ----------------------------------------------------------


def test_full_flow(client, store):
    _create(client)
    tests = client.get("/api/exam-test/tests", headers=AUTH).json()
    assert tests == [{"id": "gk-1", "title": "GK Practice", "question_count": 3, "time_limit_seconds": 600}]

    attempt = _start(client)
    assert attempt["remaining_seconds"] == 600
    assert [q["number"] for q in attempt["questions"]] == [1, 2, 3]
    assert attempt["questions"][0]["text"] == "Capital of India?"
    assert "correct_option" not in str(attempt)  # answer key never sent before submit
    assert store.attempts[attempt["attempt_id"]]["user_id"] == STUDENT

    r = client.post(
        f"/api/exam-test/attempts/{attempt['attempt_id']}/submit?lang=en",
        json={"answers": {"1": "B", "2": "c", "99": "A", "3": "Z"}},
        headers=AUTH,
    )
    assert r.status_code == 200, r.text
    res = r.json()
    assert (res["status"], res["correct"], res["wrong"], res["unanswered"], res["score"]) == ("completed", 1, 1, 1, 1)
    assert res["questions"][1]["selected"] == "C" and res["questions"][1]["correct_option"] == "A"
    assert res["questions"][2]["selected"] is None


def test_hindi_text_with_english_fallback(client):
    _create(client)
    q = _start(client, lang="hi")["questions"]
    assert q[0]["text"] == "भारत की राजधानी?" and q[0]["options"]["B"] == "नई दिल्ली"
    assert q[1]["text"] == "H2O is?"  # no Hindi version -> English


def test_cannot_submit_twice(client):
    _create(client)
    aid = _start(client)["attempt_id"]
    url = f"/api/exam-test/attempts/{aid}/submit"
    assert client.post(url, json={"answers": {"1": "B"}}, headers=AUTH).status_code == 200
    assert client.post(url, json={"answers": {"1": "B", "2": "A", "3": "C"}}, headers=AUTH).status_code == 409


def test_cannot_submit_someone_elses_attempt(client):
    _create(client)
    aid = _start(client)["attempt_id"]
    client.current["user"] = OTHER
    r = client.post(f"/api/exam-test/attempts/{aid}/submit", json={"answers": {"1": "B"}}, headers=AUTH)
    assert r.status_code == 404


def test_late_submit_is_timed_out_and_answers_ignored(client, store):
    _create(client)
    aid = _start(client)["attempt_id"]
    store.attempts[aid]["started_at"] = (datetime.now(timezone.utc) - timedelta(seconds=600 + 31)).isoformat()
    res = client.post(
        f"/api/exam-test/attempts/{aid}/submit", json={"answers": {"1": "B", "2": "A", "3": "C"}}, headers=AUTH
    ).json()
    assert res["status"] == "timed_out" and res["score"] == 0 and res["unanswered"] == 3


def test_submit_within_grace_period_counts(client, store):
    _create(client)
    aid = _start(client)["attempt_id"]
    store.attempts[aid]["started_at"] = (datetime.now(timezone.utc) - timedelta(seconds=600 + 10)).isoformat()
    res = client.post(f"/api/exam-test/attempts/{aid}/submit", json={"answers": {"1": "B"}}, headers=AUTH).json()
    assert res["status"] == "completed" and res["score"] == 1


def test_unknown_and_unpublished_tests(client):
    assert client.post("/api/exam-test/tests/nope/attempts", headers=AUTH).status_code == 404
    _create(client, dict(TEST_PAYLOAD, id="hidden", is_published=False))
    assert client.get("/api/exam-test/tests", headers=AUTH).json() == []
    assert client.post("/api/exam-test/tests/hidden/attempts", headers=AUTH).status_code == 404


def test_bad_ids_rejected(client):
    assert client.post("/api/exam-test/tests/a%20b/attempts", headers=AUTH).status_code == 422
    assert client.post("/api/exam-test/attempts/not-a-uuid/submit", json={}, headers=AUTH).status_code == 422


def test_create_validation(client):
    incomplete = dict(TEST_PAYLOAD, questions=[{"number": 1, "text_en": "Q?", "options_en": {"A": "x"}, "correct_option": "A"}])
    assert client.post("/api/exam-test/tests", json=incomplete, headers=ADMIN).status_code == 422
    dup = dict(TEST_PAYLOAD, questions=[TEST_PAYLOAD["questions"][1], TEST_PAYLOAD["questions"][1]])
    assert client.post("/api/exam-test/tests", json=dup, headers=ADMIN).status_code == 422
    assert client.post("/api/exam-test/tests", json=dict(TEST_PAYLOAD, questions=[]), headers=ADMIN).status_code == 422


# --- parser ----------------------------------------------------------------


def test_parser_never_guesses_a_missing_answer():
    text = "1. Q one?\nA. a\nB. b\nC. c\nD. d\nAnswer: C\n\n2. Q two?\nA. a\nB. b\nC. c\nD. d\n"
    questions, needs_review = parse_text_questions(text)
    assert [q["number"] for q in questions] == [1]
    assert questions[0]["correct_option"] == "C" and needs_review


def test_csv_missing_answer_is_dropped():
    csv_text = "number,question,a,b,c,d,answer\n1,Q1?,w,x,y,z,B\n2,Q2?,w,x,y,z,\n"
    questions, needs_review = parse_csv_questions(csv_text)
    assert [q["number"] for q in questions] == [1] and needs_review


def test_sample_files_parse_cleanly():
    for name in ("sample_test_hindi.txt", "sample_test_bilingual.csv"):
        questions, needs_review = parse_material_bytes((ROOT / name).read_bytes(), "", name)
        assert questions and not needs_review, name


# --- admin sync --------------------------------------------------------------


def _admin_transport(materials, files):
    def handler(request: httpx.Request):
        if request.url.path == "/api/materials":
            return httpx.Response(200, json=materials)
        if str(request.url) in files:
            return httpx.Response(200, content=files[str(request.url)])
        return httpx.Response(404)

    return httpx.MockTransport(handler)


def test_sync_imports_and_holds_back_incomplete_files(store):
    good = (ROOT / "sample_test_bilingual.csv").read_bytes()
    bad = b"number,question,a,b,c,d,answer\n1,Q?,w,x,y,z,\n2,Q2?,w,x,y,z,A\n"
    materials = [
        {"id": "m1", "title": "Good", "category": "Exam Test", "published": True, "updated": 5,
         "file": {"url": "/files/good.csv", "name": "good.csv", "type": "text/csv"}},
        {"id": "m2", "title": "Bad", "category": "Exam Test", "published": True, "updated": 5,
         "file": {"url": "/files/bad.csv", "name": "bad.csv"}},
        {"id": "m3", "title": "Evil", "category": "Exam Test", "published": True, "updated": 5,
         "file": {"url": "http://169.254.169.254/latest", "name": "x.csv"}},
        {"id": "m4", "title": "Notes", "category": "Notes", "published": True,
         "file": {"url": "/files/good.csv", "name": "good.csv"}},
    ]
    files = {"http://admin.local/files/good.csv": good, "http://admin.local/files/bad.csv": bad}
    http = httpx.Client(transport=_admin_transport(materials, files))

    result = store.sync_from_admin("http://admin.local", http=http)
    assert result.synced == 2 and sorted(result.needs_review) == ["m2", "m3"]
    assert [t.id for t in store.list_tests()] == ["m1"]  # m2 saved but unpublished, m3 never fetched
    assert store.tests["m2"]["is_published"] is False

    again = store.sync_from_admin("http://admin.local", http=http)
    assert again.skipped == 2  # unchanged versions are not downloaded again


def test_mock_test_and_test_pass_are_separate_from_exam_test(client, store):
    content = (ROOT / "sample_test_bilingual.csv").read_bytes()
    sections = {"exam": "Exam Test", "mock": "Mock Test", "test-pass": "Test Pass"}
    materials = [{"id": s, "title": c, "category": c, "published": True, "updated": 5,
                  "file": {"url": "/f.csv", "name": "f.csv", "type": "text/csv"}} for s, c in sections.items()]

    def sync():
        store.sync_from_admin("http://admin.local", http=httpx.Client(
            transport=_admin_transport(materials, {"http://admin.local/f.csv": content})))

    def ids(section):
        return [t["id"] for t in client.get(f"/api/exam-test/tests?section={section}", headers=AUTH).json()]

    def taken(section):
        return client.get(f"/api/exam-test/progress?section={section}", headers=AUTH).json()["tests_taken"]

    sync()
    assert [ids(s) for s in sections] == [["exam"], ["mock"], ["test-pass"]]
    assert [t["id"] for t in client.get("/api/exam-test/tests", headers=AUTH).json()] == ["exam"]
    attempt = _start(client, "mock")
    client.post(f"/api/exam-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {}}, headers=AUTH)
    assert [taken(s) for s in sections] == [0, 1, 0]
    assert client.get("/api/exam-test/tests?section=other", headers=AUTH).status_code == 422

    materials[1].update(category="Test Pass", updated=6)  # moved in the Admin Panel
    sync()
    assert ids("mock") == [] and sorted(ids("test-pass")) == ["mock", "test-pass"]


# --- PDF files from the Admin Panel -----------------------------------------
# tests/fixtures/*.pdf were printed from a browser (like a teacher's Word/Chrome
# export): sample_test_hindi.pdf is sample_test_hindi.txt as a PDF.

FIXTURES = ROOT / "tests" / "fixtures"

try:
    import pymupdf  # noqa: F401
    HAVE_PYMUPDF = True
except ImportError:
    HAVE_PYMUPDF = False


def test_english_pdf_is_extracted():
    qs, review = parse_material_bytes((FIXTURES / "sample_test_english.pdf").read_bytes(), "application/pdf", "t.pdf")
    assert not review and [q["correct_option"] for q in qs] == ["B", "C", "A"]
    assert qs[1]["text_en"].endswith("second line in the PDF page to test continuation lines.")
    assert qs[0]["options_en"]["B"] == "New Delhi"


def test_hindi_pdf_is_exact_or_held_back():
    qs, review = parse_material_bytes((FIXTURES / "sample_test_hindi.pdf").read_bytes(), "application/pdf", "t.pdf")
    expected, _ = parse_material_bytes((ROOT / "sample_test_hindi.txt").read_bytes(), "text/plain", "t.txt")
    if HAVE_PYMUPDF:
        assert not review and qs == expected  # word-for-word the same as the source text
    else:
        assert review  # pypdf scrambles Hindi: never published automatically
    assert all("\x00" not in q["text_hi"] for q in qs)  # Postgres cannot store NUL


def test_garbled_text_detection():
    from exam_test.pdf_parser import clean_extracted_text, looks_garbled

    assert looks_garbled("यिद िकसी चालक")  # vowel sign at word start
    assert looks_garbled("तार म\x00 प्रवाहित")
    assert not looks_garbled("यदि किसी चालक तार में प्रवाहित विद्युत धारा क्या")
    assert clean_extracted_text("क्याा प्रभाव पड़ेेगा") == "क्या प्रभाव पड़ेगा"


def test_sync_imports_pdf_from_admin(store):
    pdf = (FIXTURES / "sample_test_english.pdf").read_bytes()
    materials = [{"id": "pdf1", "title": "GK PDF", "category": "Exam Test", "published": True, "updated": 1,
                  "file": {"url": "/uploads/gk.pdf", "name": "gk.pdf", "type": "application/pdf"}}]
    http = httpx.Client(transport=_admin_transport(materials, {"http://admin.local/uploads/gk.pdf": pdf}))
    result = store.sync_from_admin("http://admin.local", http=http)
    assert result.synced == 1 and result.needs_review == []
    assert [(t.id, t.question_count) for t in store.list_tests()] == [("pdf1", 3)]


def test_student_can_pick_any_of_many_tests(client):
    for i, title in enumerate(["GK Test (हिंदी)", "GK Test (English)", "Science Test"], start=1):
        _create(client, dict(TEST_PAYLOAD, id=f"t{i}", title=title))
    tests = client.get("/api/exam-test/tests", headers=AUTH).json()
    assert [t["title"] for t in tests] == ["Science Test", "GK Test (English)", "GK Test (हिंदी)"]  # newest first

    # Pick the second test in the list, then another one, then the same one again.
    for test_id in ("t2", "t3", "t2"):
        attempt = _start(client, test_id)
        assert attempt["test_id"] == test_id
        r = client.post(f"/api/exam-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {"1": "B"}}, headers=AUTH)
        assert r.status_code == 200 and r.json()["score"] == 1


def test_doubled_hindi_marks_are_cleaned():
    from exam_test.pdf_parser import clean_extracted_text

    # Seen from PyMuPDF on a real Hindi PDF: anusvara printed twice.
    assert clean_extracted_text("त्र्यंंबकेश्वर") == "त्र्यंबकेश्वर"
    assert clean_extracted_text("हँँसना, प्रातःः") == "हँसना, प्रातः"


def test_progress_lists_finished_tests(client):
    _create(client)
    attempt = _start(client)
    assert client.get("/api/exam-test/progress", headers=AUTH).json()["tests_taken"] == 0
    r = client.post(f"/api/exam-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {}}, headers=AUTH).json()
    p = client.get("/api/exam-test/progress", headers=AUTH).json()
    assert (p["tests_taken"], p["recent"][0]["title"], p["recent"][0]["total_questions"]) == (1, r["title"], r["total_questions"])
    assert client.get("/api/exam-test/progress").status_code == 401
