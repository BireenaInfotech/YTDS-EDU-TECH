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
        self.checks = []  # answer checks: the questions sent
        self.check = lambda asked: [{"id": q["id"], "working": "", "answer": "B"} for q in asked]
        self.status = 200

    def __call__(self, request: httpx.Request) -> httpx.Response:
        if self.status != 200:
            return httpx.Response(self.status, json={"error": "x"})
        body = json.loads(request.content)
        if body["messages"][0]["content"] == generator.CHECK_PROMPT:
            asked = body["messages"][1]["content"]
            self.checks.append(asked)
            content = json.dumps({"answers": self.check(json.loads(asked))})
            return httpx.Response(200, json={"choices": [{"message": {"content": content}}]})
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
    assert books == [{"id": "river-book", "title": "Rivers of India", "question_count": 30, "time_limit_seconds": 1800,
                      "cover_version": None, "published_on": books[0]["published_on"], "can_test": True, "langs": ["hi", "en"]}]

    attempt = _start(client)
    assert attempt["remaining_seconds"] == 1800 and len(attempt["questions"]) == 30
    assert [q["number"] for q in attempt["questions"]] == list(range(1, 31))
    assert "correct_option" not in json.dumps(attempt)
    assert all("Question" in q["text"] for q in attempt["questions"])
    assert len(store.questions) >= 30  # broken AI questions were dropped, valid ones saved

    answers = {str(n): "B" for n in range(1, 11)} | {str(n): "A" for n in range(11, 16)}
    r = client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": answers}, headers=AUTH)
    res = r.json()
    assert r.status_code == 200
    assert (res["score"], res["correct"], res["wrong"], res["unanswered"]) == (10, 10, 5, 15)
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
    """Real Groq once returned a list of questions with one garbled in the middle
    (400 json_validate_failed): the good questions must still be used."""
    good = [{"excerpt": 1, "question": f"Question {i}: which valley does river {i} flow through?",
             "options": {"A": "V1", "B": "V2", "C": "V3", "D": "V4"}, "answer": "A"} for i in range(40)]
    text = json.dumps({"questions": good})
    broken = text[: len(text) // 2] + '{"excerpt":1,"question" "missing colon"},' + text[len(text) // 2:]

    def groq_400(request):
        return httpx.Response(400, json={"error": {"code": "json_validate_failed", "failed_generation": broken}})

    monkeypatch.setattr(generator, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(groq_400)))
    _upload(client)
    attempt = _start(client)
    assert len(attempt["questions"]) == 30


def test_second_try_when_first_answer_is_useless(client, monkeypatch, groq):
    calls = {"n": 0}

    def flaky(request):
        calls["n"] += 1
        if calls["n"] == 1:
            return httpx.Response(200, json={"choices": [{"message": {"content": "not json at all"}}]})
        return groq(request)

    monkeypatch.setattr(generator, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(flaky)))
    _upload(client)
    assert len(_start(client)["questions"]) == 30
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


# --- whole-book coverage, updates, sync and covers ---------------------------------

BIG_BOOK = "\n\n".join(
    f"Chapter {n}. " + " ".join(f"Fact {n}.{i}: the river number {n} flows through valley {i} and feeds a lake." for i in range(1, 36))
    for n in range(1, 31)
).encode()


def _question_ids(store, attempt):
    return set(store.attempts[attempt["attempt_id"]]["question_ids"])


def test_repeat_tests_bring_new_questions_from_the_rest_of_the_book(client, store):
    _upload(client, content=BIG_BOOK)
    parts = len(store.chunks["river-book"])
    assert parts >= 25
    first, second = _start(client), _start(client)
    assert not _question_ids(store, first) & _question_ids(store, second)
    for user in range(4):  # several students, because of the per-student start limit
        client.current["user"] = f"student-{user}"
        for _ in range(4):
            _start(client)
    assert {q["chunk_idx"] for q in store.questions} == set(range(parts))
    assert len(store.questions) <= parts * 5 + 25  # growth stops


def test_background_top_up_failure_does_not_affect_the_student(client, store, groq):
    _upload(client, content=BIG_BOOK)
    _start(client)
    groq.status = 500
    assert len(_start(client)["questions"]) == 30


def test_start_does_not_wait_for_a_running_top_up(client, store):
    from book_test.store import _pool_lock

    _upload(client, content=BIG_BOOK)
    _start(client)
    with _pool_lock("river-book", "en"):
        _start(client)  # would hang if it waited for the lock


def test_book_updated_during_a_test_still_scores(client, store):
    _upload(client)
    attempt = _start(client)
    old_ids = _question_ids(store, attempt)
    _upload(client, content=BOOK + b"\n\nA new last chapter about lakes.")
    res = client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit",
                      json={"answers": {str(n): "B" for n in range(1, 31)}}, headers=AUTH).json()
    assert (res["score"], res["total_questions"]) == (30, 30)
    assert not old_ids & _question_ids(store, _start(client))  # retired ones are not reused


def _sync(store, materials):
    def handler(request):
        if request.url.path == "/api/materials":
            return httpx.Response(200, json=materials)
        return httpx.Response(200, content=BOOK)

    return store.sync_from_admin("http://admin.test", http=httpx.Client(transport=httpx.MockTransport(handler)))


def _material(book_id, published=True):
    return {"id": book_id, "title": book_id, "category": "Book Test", "published": published, "updated": 5,
            "file": {"url": f"/api/materials/{book_id}/file", "type": "text/plain", "name": "b.txt"}}


def test_sync_hides_and_restores_books(client, store):
    _upload(client, book_id="direct")
    assert _sync(store, [_material("a"), _material("b")])["synced"] == 2
    res = _sync(store, [_material("a", published=False)])  # a unpublished, b deleted
    assert res["unpublished"] == 2
    assert [b.id for b in store.list_books()] == ["direct"]
    _sync(store, [_material("a")])
    assert {b.id for b in store.list_books()} == {"direct", "a"}


def test_image_with_the_same_title_is_the_books_poster(client, store):
    pymupdf = pytest.importorskip("pymupdf")
    with pymupdf.open() as doc:
        doc.new_page().insert_textbox((50, 50, 550, 800), BOOK.decode()[:1500])
        pdf = doc.tobytes()
    png = pymupdf.Pixmap(pymupdf.csRGB, pymupdf.IRect(0, 0, 1280, 720)).tobytes("png")
    book = dict(_material("b"), title="Maharaja Series", file={"url": "/f/book", "type": "application/pdf", "name": "b.pdf"})
    poster = dict(_material("p"), title=" maharaja  series ", updated=9, file={"url": "/f/poster", "type": "image/png", "name": "p.png"})
    items, downloads = [book], []

    def handler(request):
        if request.url.path == "/api/materials":
            return httpx.Response(200, json=items)
        downloads.append(request.url.path)
        return httpx.Response(200, content=png if request.url.path == "/f/poster" else pdf)

    def sync():
        store.sync_from_admin("http://admin.test", http=httpx.Client(transport=httpx.MockTransport(handler)))
        cover = pymupdf.Pixmap(client.get("/api/book-test/books/b/cover", headers=AUTH).content)
        return [b.id for b in store.list_books()], cover.width > cover.height

    assert sync() == (["b"], False)  # no poster yet: first PDF page
    items.append(poster)
    assert sync() == (["b"], True)  # the poster is not listed as a book
    count = len(downloads)
    assert sync() == (["b"], True) and len(downloads) == count  # nothing downloaded again
    items.remove(poster)
    assert sync() == (["b"], False)


def test_pdf_book_gets_a_cover(client, store):
    pymupdf = pytest.importorskip("pymupdf")
    with pymupdf.open() as doc:
        for n in range(1, 4):
            doc.new_page().insert_textbox((50, 50, 550, 800), BOOK.decode()[(n - 1) * 1500:n * 1500])
        pdf = doc.tobytes()
    _upload(client, content=pdf, name="rivers.pdf", ctype="application/pdf")
    assert client.get("/api/book-test/books", headers=AUTH).json()[0]["cover_version"]
    r = client.get("/api/book-test/books/river-book/cover", headers=AUTH)
    assert r.status_code == 200 and r.headers["content-type"] == "image/jpeg" and r.content[:2] == b"\xff\xd8"
    assert client.get("/api/book-test/books/river-book/cover").status_code == 401
    _upload(client)  # replaced by a text file: the old cover must go
    assert client.get("/api/book-test/books/river-book/cover", headers=AUTH).status_code == 404


def test_same_text_keeps_the_questions(client, store):
    _upload(client)
    _start(client)
    before = [q["id"] for q in store.questions]
    _upload(client, title="New title")
    assert store.books["river-book"]["title"] == "New title"
    assert [q["id"] for q in store.questions if q["chunk_idx"] >= 0] == before


def test_automatic_sync_survives_errors_and_is_off_by_default(monkeypatch):
    from app import admin_sync

    monkeypatch.setenv("ADMIN_API_URL", "http://admin.test")
    monkeypatch.setenv("ADMIN_SYNC_SECONDS", "")
    assert admin_sync.from_env() is None
    monkeypatch.setenv("ADMIN_SYNC_SECONDS", "60")
    assert admin_sync.from_env().seconds == 60

    calls = []

    def broken(url):
        raise HTTPException(502, "Admin Panel is off")

    admin_sync.AdminSync("http://admin.test", 60, {"a": broken, "b": calls.append}).run_once()
    assert calls == ["http://admin.test"]


def test_exam_sync_hides_and_restores_tests():
    from exam_test.store import InMemoryExamStore

    text = b"1. Capital of India?\nA. Mumbai\nB. Delhi\nC. Pune\nD. Agra\nAnswer: B\n"
    items = [dict(_material("t"), category="Exam Test")]
    http = httpx.Client(transport=httpx.MockTransport(
        lambda r: httpx.Response(200, json=items) if r.url.path == "/api/materials" else httpx.Response(200, content=text)))
    exams = InMemoryExamStore()
    exams.sync_from_admin("http://admin.test", http=http)
    assert len(exams.list_tests()) == 1
    saved, items[:] = list(items), []
    exams.sync_from_admin("http://admin.test", http=http)
    assert exams.list_tests() == []
    items[:] = saved
    exams.sync_from_admin("http://admin.test", http=http)
    assert len(exams.list_tests()) == 1


@pytest.mark.parametrize("lang, text, kept", [
    ("en", "What is the kernel k(x,y) for the vectors in the previous question?", False),
    ("en", "Using the example above, what is the value of the margin?", False),
    ("hi", "पिछले प्रश्न के आधार पर सही मान क्या होगा?", False),
    ("en", "Which layer comes above the hidden layer in this network type?", True),
    ("hi", "उपरोक्त में से कौन सा ग्रह सबसे बड़ा है?", True),
])
def test_questions_that_need_another_question_are_dropped(lang, text, kept):
    opts = {k: f"विकल्प {k}" if lang == "hi" else f"Option {k}" for k in "ABCD"}
    raw = {"questions": [{"excerpt": 1, "question": text, "options": opts, "answer": "A"}]}
    assert bool(validate_questions(raw, lang, [0])) is kept


# --- Current Affairs ----------------------------------------------------------------


def _ca(book_id, **extra):
    return dict(_material(book_id), category="Current Affairs", **extra)


def _ca_list(client):
    return client.get("/api/book-test/books?section=current-affairs", headers=AUTH).json()


def test_current_affairs_is_separate_from_books(client, store):
    _sync(store, [_material("b"), _ca("n")])
    assert [b["id"] for b in client.get("/api/book-test/books", headers=AUTH).json()] == ["b"]
    item, = _ca_list(client)
    assert (item["id"], item["question_count"], item["time_limit_seconds"], item["can_test"]) == ("ca-n", 30, 1800, True)
    assert re.fullmatch(r"\d{4}-\d\d-\d\d", item["published_on"])
    attempt = _start(client, "ca-n")
    assert (len(attempt["questions"]), attempt["remaining_seconds"]) == (30, 1800)
    store.attempts[attempt["attempt_id"]]["started_at"] = (datetime.now(timezone.utc) - timedelta(seconds=1831)).isoformat()
    res = client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {"1": "B"}}, headers=AUTH)
    assert res.json()["status"] == "timed_out"
    _sync(store, [_material("b")])
    assert _ca_list(client) == []


def test_current_affairs_without_text_can_be_read_but_not_tested(client, store):
    http = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(
        200, **({"json": [_ca("scan")]} if r.url.path == "/api/materials" else {"content": b"short"}))))
    store.sync_from_admin("http://admin.test", http=http)
    item, = _ca_list(client)
    assert item["can_test"] is False
    assert client.post("/api/book-test/books/ca-scan/attempts", headers=AUTH).status_code == 404


def test_current_affairs_file_comes_only_from_the_admin_panel(client, store, monkeypatch):
    _sync(store, [_material("b"), _ca("n")])
    store.books["ca-n"]["source_file_url"] = "http://evil.test/api/materials/n/file"
    seen = []

    def handler(request):
        seen.append(str(request.url))
        return httpx.Response(200, content=b"%PDF-1.7 x")

    http = httpx.Client(transport=httpx.MockTransport(handler))
    assert store.get_file("ca-n", "http://admin.test", http=http) == (b"%PDF-1.7 x", "application/pdf")
    assert seen == ["http://admin.test/api/materials/n/file"]
    assert client.get("/api/book-test/books/b/file", headers=AUTH).status_code == 404  # books are not downloadable
    assert client.get("/api/book-test/books/ca-n/file").status_code == 401
    monkeypatch.setenv("ADMIN_API_URL", "")
    assert client.get("/api/book-test/books/ca-n/file", headers=AUTH).status_code == 503


def test_synced_ids_cannot_be_uploaded_directly(client):
    r = client.post("/api/book-test/books", headers=ADMIN, data={"id": "ca-x", "title": "x"},
                    files={"file": ("b.txt", BOOK, "text/plain")})
    assert r.status_code == 422


def test_general_knowledge_is_its_own_section(client, store):
    _sync(store, [_material("b"), _ca("n"), dict(_material("g"), category="General Knowledge")])

    def ids(section):
        return [b["id"] for b in client.get(f"/api/book-test/books?section={section}", headers=AUTH).json()]

    assert (ids("book"), ids("current-affairs"), ids("general-knowledge")) == (["b"], ["ca-n"], ["gk-g"])
    attempt = _start(client, "gk-g")
    assert (len(attempt["questions"]), attempt["remaining_seconds"]) == (30, 1800)
    r = client.post("/api/book-test/books", headers=ADMIN, data={"id": "gk-x", "title": "x"},
                    files={"file": ("b.txt", BOOK, "text/plain")})
    assert r.status_code == 422


def test_progress_is_per_section_and_per_student(client, store):
    _sync(store, [_material("b"), dict(_material("g"), category="General Knowledge")])

    def progress(section):
        return client.get(f"/api/book-test/progress?section={section}", headers=AUTH).json()

    def take(book_id, right):
        a = _start(client, book_id)
        key = {q["id"]: q["correct_option"] for q in store.questions}
        ids = store.attempts[a["attempt_id"]]["question_ids"]
        answers = {str(i + 1): key[qid] for i, qid in enumerate(ids[:right])}
        r = client.post(f"/api/book-test/attempts/{a['attempt_id']}/submit", json={"answers": answers}, headers=AUTH)
        assert r.json()["score"] == right

    assert progress("general-knowledge") == {"tests_taken": 0, "average_percent": 0, "best_percent": 0, "recent": []}
    take("gk-g", 15)
    take("gk-g", 30)
    _start(client, "gk-g")  # not submitted: not counted
    gk = progress("general-knowledge")
    assert (gk["tests_taken"], gk["average_percent"], gk["best_percent"]) == (2, 75, 100)
    assert [r["score"] for r in gk["recent"]] == [30, 15]
    assert progress("book")["tests_taken"] == 0
    client.current["user"] = OTHER
    assert progress("general-knowledge")["tests_taken"] == 0
    assert client.get("/api/book-test/progress").status_code == 401


def test_subjects_have_their_own_section_and_languages(client, store, groq):
    subjects = {"Science": "science", "Reasoning": "reasoning", "Hindi": "hindi", "English": "english"}
    _sync(store, [_material("b")] + [dict(_material(name.lower()), category=name) for name in subjects])
    langs = {}
    for section in subjects.values():
        item, = client.get(f"/api/book-test/books?section={section}", headers=AUTH).json()
        langs[section] = item["langs"]
        attempt = _start(client, item["id"], item["langs"][0])
        assert len(attempt["questions"]) == 30
        client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {}}, headers=AUTH)
        assert client.get(f"/api/book-test/progress?section={section}", headers=AUTH).json()["tests_taken"] == 1
    assert langs == {"science": ["hi", "en"], "reasoning": ["hi", "en"], "hindi": ["hi"], "english": ["en"]}
    assert [b["id"] for b in client.get("/api/book-test/books", headers=AUTH).json()] == ["b"]
    english = next(i for i in store.books if i.startswith("eng-"))
    assert client.post(f"/api/book-test/books/{english}/attempts?lang=hi", headers=AUTH).status_code == 422
    assert client.get("/api/book-test/books?section=maths", headers=AUTH).status_code == 422


@pytest.mark.parametrize("category, section, questions, seconds, readable", [
    ("Mathematics", "mathematics", 30, 1800, True),
    ("Computer Knowledge", "computer-knowledge", 30, 1800, True),
    ("Job Preparation", "job-preparation", 30, 1800, True),
    ("NCERT Test", "ncert", 30, 1800, False),
    ("Daily Quiz", "daily-quiz", 10, 600, False),
])
def test_remaining_categories(client, store, monkeypatch, category, section, questions, seconds, readable):
    monkeypatch.setenv("ADMIN_API_URL", "")  # a readable file then gives 503, any other 404
    _sync(store, [_material("b"), dict(_material("m"), category=category)])
    item, = client.get(f"/api/book-test/books?section={section}", headers=AUTH).json()
    assert item["title"] == "m"
    attempt = _start(client, item["id"])
    assert (len(attempt["questions"]), attempt["remaining_seconds"]) == (questions, seconds)
    client.post(f"/api/book-test/attempts/{attempt['attempt_id']}/submit", json={"answers": {}}, headers=AUTH)
    assert client.get(f"/api/book-test/progress?section={section}", headers=AUTH).json()["tests_taken"] == 1
    assert client.get("/api/book-test/progress?section=book", headers=AUTH).json()["tests_taken"] == 0
    assert client.get(f"/api/book-test/books/{item['id']}/file", headers=AUTH).status_code == (503 if readable else 404)


def test_maths_questions_with_a_disputed_answer_are_dropped(client, store, monkeypatch, groq):
    """The check says A for the first question of each batch; the generator said B."""
    monkeypatch.setattr(groq, "check", lambda asked: [
        {"id": q["id"], "working": "", "answer": "A" if q["id"] == 1 else "B"} for q in asked])
    _sync(store, [dict(_material("m"), category="Mathematics")])
    _start(client, "math-m")
    texts = [q["text"] for q in store._questions("math-m", "en")]
    assert texts and not [t for t in texts if "-0:" in t]
    assert "correct" not in groq.checks[0] and '"answer"' not in groq.checks[0]


def test_maths_questions_are_never_saved_unchecked(client, store, monkeypatch, groq):
    monkeypatch.setattr(groq, "check", lambda asked: None)
    _sync(store, [dict(_material("m"), category="Mathematics")])
    r = client.post("/api/book-test/books/math-m/attempts", headers=AUTH)
    assert r.status_code >= 500 and store._questions("math-m", "hi") == []


def test_section_prefixes_do_not_overlap():
    from book_test.store import SECTIONS

    prefixes = [s.id_prefix for s in SECTIONS.values() if s.id_prefix]
    assert len(prefixes) == len(SECTIONS) - 1
    assert not [(a, b) for a in prefixes for b in prefixes if a != b and a.startswith(b)]
