"""Offline tests for the Book Test API (in-memory store, fake Groq, mocked auth).

Run with: python -m pytest tests/test_book_test.py -v
"""

import os

os.environ.setdefault("SUPABASE_URL", "https://mock.supabase.co")
os.environ.setdefault("SUPABASE_KEY", "mock_key")
os.environ.setdefault("SUPABASE_SERVICE_ROLE_KEY", "mock_service_role_key")

import json
import re
from datetime import datetime, timedelta, timezone
from typing import Optional

import httpx
import pytest
from fastapi import Header, HTTPException
from fastapi.testclient import TestClient

from app.main import app
from app.routes.auth import get_user_token
from book_test import generator, routes
from book_test.generator import validate_questions
from book_test.routes import get_book_store
from book_test.store import InMemoryBookStore
from book_test.text import chunk_text

STUDENT = "11111111-1111-1111-1111-111111111111"
OTHER = "22222222-2222-2222-2222-222222222222"
ADMIN_KEY = "test-admin-key-123"
AUTH = {"Authorization": "Bearer t"}
ADMIN = {"X-Admin-Key": ADMIN_KEY}

# A 12-chapter "book": every chapter is one paragraph of ~600 characters.
BOOK = "\n\n".join(
    f"Chapter {n}. " + " ".join(f"Fact {n}.{i}: the river number {n} flows through valley {i} and feeds lake {n * i}." for i in range(1, 9))
    for n in range(1, 13)
).encode()


class FakeGroq:
    """Answers like Groq's chat API: valid questions plus a few broken ones."""

    def __init__(self):
        self.calls = []
        self.status = 200

    def __call__(self, request: httpx.Request) -> httpx.Response:
        if self.status != 200:
            return httpx.Response(self.status, json={"error": "x"})
        body = json.loads(request.content)
        self.calls.append(body)
        hindi = "Hindi" in body["messages"][0]["content"]
        user = body["messages"][1]["content"]
        want = int(re.search(r"Write (\d+) MCQs", user).group(1))
        excerpts = re.findall(r"<excerpt (\d+)>\n(Chapter \d+)", user)
        qs = []
        for k in range(want):
            no, chapter = excerpts[k % len(excerpts)]
            tag = f"{chapter} #{len(self.calls)}-{k}"
            text = f"प्रश्न {tag}: नदी किस घाटी से बहती है?" if hindi else f"Question {tag}: which valley does the river flow through?"
            opts = {"A": "घाटी 1", "B": "घाटी 2", "C": "घाटी 3", "D": "घाटी 4"} if hindi else {"A": "Valley 1", "B": "Valley 2", "C": "Valley 3", "D": "Valley 4"}
            qs.append({"excerpt": int(no), "question": text, "options": opts, "answer": "B"})
        # Broken ones the validator must drop:
        qs.append({"excerpt": 1, "question": "Only three options here?", "options": {"A": "x", "B": "y", "C": "z"}, "answer": "A"})
        qs.append({"excerpt": 1, "question": "Same option twice, is it?", "options": {"A": "x", "B": "x", "C": "y", "D": "z"}, "answer": "A"})
        qs.append({"excerpt": 1, "question": "Answer letter is invalid?", "options": {"A": "w", "B": "x", "C": "y", "D": "z"}, "answer": "E"})
        content = json.dumps({"questions": qs}, ensure_ascii=False)
        return httpx.Response(200, json={"choices": [{"message": {"content": content}}]})


@pytest.fixture
def groq(monkeypatch):
    fake = FakeGroq()
    monkeypatch.setenv("GROQ_API_KEY", "test-groq-key")
    monkeypatch.setattr(generator, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(fake)))
    return fake


@pytest.fixture
def store():
    return InMemoryBookStore()


@pytest.fixture
def client(store, monkeypatch, groq):
    current = {"user": STUDENT}

    def fake_user_token(authorization: Optional[str] = Header(None)):
        if not authorization:
            raise HTTPException(401, "Missing authorization header")
        return current["user"], "token"

    app.dependency_overrides[get_book_store] = lambda: store
    app.dependency_overrides[get_user_token] = fake_user_token
    monkeypatch.setenv("EXAM_ADMIN_API_KEY", ADMIN_KEY)
    routes._start_limiter.reset()
    c = TestClient(app)
    c.current = current
    yield c
    app.dependency_overrides.clear()


def _upload(client, book_id="river-book", title="Rivers of India", content=BOOK, name="rivers.txt", ctype="text/plain"):
    r = client.post("/api/book-test/books", headers=ADMIN, data={"id": book_id, "title": title},
                    files={"file": (name, content, ctype)})
    assert r.status_code == 201, r.text
    return r.json()


def _start(client, book_id="river-book", lang="en"):
    r = client.post(f"/api/book-test/books/{book_id}/attempts?lang={lang}", headers=AUTH)
    assert r.status_code == 201, r.text
    return r.json()


# --- admin -------------------------------------------------------------------


def test_upload_requires_admin_key(client):
    r = client.post("/api/book-test/books", data={"title": "x"}, files={"file": ("b.txt", BOOK, "text/plain")})
    assert r.status_code == 401
    r = client.post("/api/book-test/books", headers=AUTH, data={"title": "x"}, files={"file": ("b.txt", BOOK, "text/plain")})
    assert r.status_code == 401


def test_upload_splits_book_into_chunks(client, store):
    res = _upload(client)
    assert res["is_published"] and not res["needs_review"] and res["chunk_count"] >= 3
    assert all(len(c) <= 2600 for c in store.chunks["river-book"])


def test_scanned_or_empty_book_is_not_published(client):
    res = _upload(client, book_id="scan", content=b"   ", name="scan.txt")
    assert res["needs_review"] and not res["is_published"]
    assert client.get("/api/book-test/books", headers=AUTH).json() == []


def test_admin_pregenerate_fills_pool(client, store, groq):
    _upload(client)
    r = client.post("/api/book-test/books/river-book/generate?lang=hi&count=30", headers=ADMIN)
    assert r.status_code == 200 and r.json()["pool_size"] >= 30
    calls = len(groq.calls)
    _start(client, lang="hi")
    assert len(groq.calls) == calls  # pool already full: no AI call while the student waits


# --- student flow --------------------------------------------------------------


def test_student_endpoints_require_login(client):
    _upload(client)
    assert client.get("/api/book-test/books").status_code == 401
    assert client.post("/api/book-test/books/river-book/attempts").status_code == 401


def test_full_flow_english(client, store, groq):
    _upload(client)
    books = client.get("/api/book-test/books", headers=AUTH).json()
    assert books == [{"id": "river-book", "title": "Rivers of India", "question_count": 20, "time_limit_seconds": 1800}]

    attempt = _start(client)
    assert attempt["remaining_seconds"] == 1800 and len(attempt["questions"]) == 20
    assert [q["number"] for q in attempt["questions"]] == list(range(1, 21))
    assert "correct_option" not in json.dumps(attempt)
    assert all("Question" in q["text"] for q in attempt["questions"])
    assert len(store.questions) >= 20  # broken AI questions were dropped, valid ones saved

    answers = {str(n): "B" for n in range(1, 11)} | {str(n): "A" for n in range(11, 16)}
    r = client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": answers}, headers=AUTH)
    res = r.json()
    assert r.status_code == 200
    assert (res["score"], res["correct"], res["wrong"], res["unanswered"]) == (10, 10, 5, 5)
    assert res["title"] == "Rivers of India" and res["questions"][0]["correct_option"] == "B"

    again = client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": answers}, headers=AUTH)
    assert again.status_code == 409


def test_hindi_generation(client, groq):
    _upload(client)
    attempt = _start(client, lang="hi")
    assert "Hindi" in groq.calls[0]["messages"][0]["content"]
    assert all(re.search(r"[\u0900-\u097F]", q["text"]) for q in attempt["questions"])


def test_pool_is_reused_across_students(client, groq):
    _upload(client)
    _start(client)
    calls = len(groq.calls)
    client.current["user"] = OTHER
    _start(client)
    assert len(groq.calls) == calls


def test_questions_cover_the_whole_book(client, store, groq):
    _upload(client)
    client.post("/api/book-test/books/river-book/generate?lang=en&count=100", headers=ADMIN)
    used = {q["chunk_idx"] for q in store.questions}
    assert used == set(range(len(store.chunks["river-book"])))  # every part of the book got questions


def test_cannot_submit_someone_elses_attempt(client):
    _upload(client)
    aid = _start(client)["attempt_id"]
    client.current["user"] = OTHER
    r = client.post(f"/api/book-test/attempts/{aid}/submit", json={"answers": {"1": "B"}}, headers=AUTH)
    assert r.status_code == 404


def test_late_submit_not_counted(client, store):
    _upload(client)
    aid = _start(client)["attempt_id"]
    store.attempts[aid]["started_at"] = (datetime.now(timezone.utc) - timedelta(seconds=1800 + 31)).isoformat()
    res = client.post(f"/api/book-test/attempts/{aid}/submit", json={"answers": {"1": "B"}}, headers=AUTH).json()
    assert res["status"] == "timed_out" and res["score"] == 0


def test_groq_busy_gives_clear_error(client, groq):
    _upload(client)
    groq.status = 429
    r = client.post("/api/book-test/books/river-book/attempts?lang=en", headers=AUTH)
    assert r.status_code == 503 and "try again" in r.json()["detail"]


def test_missing_groq_key(client, monkeypatch):
    _upload(client)
    monkeypatch.delenv("GROQ_API_KEY")
    r = client.post("/api/book-test/books/river-book/attempts?lang=en", headers=AUTH)
    assert r.status_code == 503 and "GROQ_API_KEY" in r.json()["detail"]


def test_start_rate_limit(client):
    _upload(client)
    for _ in range(10):
        _start(client)
    r = client.post("/api/book-test/books/river-book/attempts?lang=en", headers=AUTH)
    assert r.status_code == 429


def test_unknown_book(client):
    assert client.post("/api/book-test/books/nope/attempts", headers=AUTH).status_code == 404


# --- validation and text --------------------------------------------------------


def test_validator_rejects_bad_questions():
    good = {"question": "What flows through valley 2?", "options": {"A": "a", "B": "b", "C": "c", "D": "d"}, "answer": "c", "excerpt": 2}
    raw = {"questions": [
        good,
        dict(good),  # duplicate
        dict(good, question="नदी किस घाटी से बहती है?"),  # wrong language for "en"
        dict(good, question="Short?"),
        dict(good, question="Missing options entirely?", options=None),
        "not a dict",
    ]}
    rows = validate_questions(raw, "en", [7, 8])
    assert len(rows) == 1 and rows[0]["correct_option"] == "C" and rows[0]["chunk_idx"] == 8
    assert validate_questions({"questions": [good]}, "hi", [0]) == []  # English text for a Hindi test
    assert validate_questions("garbage", "en", [0]) == []


def test_chunking_keeps_hindi_sentences():
    text = "\n\n".join("यह एक वाक्य है। " * 60 for _ in range(3))
    chunks = chunk_text(text, 1000)
    assert chunks and all(len(c) <= 1000 for c in chunks)
    assert all(c.endswith("।") for c in chunks[:-1])


def test_chunking_never_drops_the_end_of_the_book():
    paras = ["P%d " % i + "word " * 80 for i in range(8)] + ["The last short page of the book."]
    text = "\n\n".join(paras)
    chunks = chunk_text(text, 1200)
    joined = "\n".join(chunks)
    assert "The last short page of the book." in joined
    assert all(f"P{i} " in joined for i in range(8))
    assert all(len(c) >= 400 for c in chunks)


def test_broken_json_from_groq_is_salvaged(client, monkeypatch):
    """Real Groq once returned 25 questions with one garbled in the middle
    (400 json_validate_failed): the good questions must still be used."""
    good = [{"excerpt": 1, "question": f"Question {i}: which valley does river {i} flow through?",
             "options": {"A": "V1", "B": "V2", "C": "V3", "D": "V4"}, "answer": "A"} for i in range(24)]
    text = json.dumps({"questions": good})
    broken = text[: len(text) // 2] + '{"excerpt":1,"question" "missing colon"},' + text[len(text) // 2:]

    def groq_400(request):
        return httpx.Response(400, json={"error": {"code": "json_validate_failed", "failed_generation": broken}})

    monkeypatch.setattr(generator, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(groq_400)))
    _upload(client)
    attempt = _start(client)
    assert len(attempt["questions"]) == 20


def test_second_try_when_first_answer_is_useless(client, monkeypatch, groq):
    calls = {"n": 0}

    def flaky(request):
        calls["n"] += 1
        if calls["n"] == 1:
            return httpx.Response(200, json={"choices": [{"message": {"content": "not json at all"}}]})
        return groq(request)

    monkeypatch.setattr(generator, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(flaky)))
    _upload(client)
    assert len(_start(client)["questions"]) == 20
    assert calls["n"] >= 2


def test_questions_pointing_at_the_excerpt_are_dropped():
    base = {"options": {"A": "a", "B": "b", "C": "c", "D": "d"}, "answer": "A", "excerpt": 1}
    raw = {"questions": [
        dict(base, question="Which river is NOT mentioned as forming a delta in the passage?"),
        dict(base, question="What is the length of the Ganga as mentioned in the text?"),
        dict(base, question="What is the approximate length of the Ganga river?"),
    ]}
    assert [q["text"] for q in validate_questions(raw, "en", [0])] == ["What is the approximate length of the Ganga river?"]
    hi = {"questions": [dict(base, question="गद्यांश के अनुसार गंगा कितनी लंबी है?"),
                        dict(base, question="गंगा नदी की लंबाई कितनी है?")]}
    assert [q["text"] for q in validate_questions(hi, "hi", [0])] == ["गंगा नदी की लंबाई कितनी है?"]
