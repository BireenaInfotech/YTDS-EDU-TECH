"""Offline tests for the Downloads API (in-memory store, fake Admin Panel, mocked auth).

Run with: python -m pytest tests/test_downloads.py -v
"""

import os

os.environ.setdefault("SUPABASE_URL", "https://mock.supabase.co")
os.environ.setdefault("SUPABASE_KEY", "mock_key")
os.environ.setdefault("SUPABASE_SERVICE_ROLE_KEY", "mock_service_role_key")

from typing import Optional
from urllib.parse import quote

import httpx
import pytest
from fastapi import Header, HTTPException
from fastapi.testclient import TestClient

from app.main import app
from app.routes.auth import get_user_token
from downloads import routes, store as store_module
from downloads.routes import get_download_store
from downloads.store import InMemoryDownloadStore, content_disposition, safe_file_name

AUTH = {"Authorization": "Bearer t"}
PDF = b"%PDF-1.7 " + b"x" * 200_000  # more than one chunk


def material(mid, category="Free PDFs", published=True, name="notes.pdf", ctype="application/pdf", url=None):
    return {"id": mid, "title": f"Title {mid}", "category": category, "published": published,
            "file": {"url": url or f"/api/materials/{mid}/file", "name": name, "type": ctype}}


class FakeAdmin:
    def __init__(self):
        self.materials = [material("free"), material("notes", "Study Notes"), material("sci", "Science"),
                          material("paid", "Paid PDFs"), material("exam", "Exam Test"), material("book", "Book Test"),
                          material("draft", published=False), material("evil", url="http://evil.test/x.pdf")]
        self.file = lambda: httpx.Response(200, content=PDF)
        self.requests = []

    def __call__(self, request):
        self.requests.append(str(request.url))
        return httpx.Response(200, json=self.materials) if request.url.path == "/api/materials" else self.file()


@pytest.fixture
def admin(monkeypatch):
    fake = FakeAdmin()
    monkeypatch.setenv("ADMIN_API_URL", "http://admin.test/")
    monkeypatch.setattr(store_module, "_new_client", lambda: httpx.Client(transport=httpx.MockTransport(fake)))
    return fake


@pytest.fixture
def store():
    return InMemoryDownloadStore()


@pytest.fixture
def client(store, admin):
    current = {"user": "student-1"}

    def fake_user_token(authorization: Optional[str] = Header(None)):
        if not authorization:
            raise HTTPException(401, "Missing authorization header")
        return current["user"], "token"

    app.dependency_overrides[get_download_store] = lambda: store
    app.dependency_overrides[get_user_token] = fake_user_token
    routes._download_limiter.reset()
    c = TestClient(app)
    c.current = current
    yield c
    app.dependency_overrides.clear()


def get_file(client, mid):
    return client.get(f"/api/downloads/materials/{mid}/file", headers=AUTH)


def history(client):
    return [row["material_id"] for row in client.get("/api/downloads/history", headers=AUTH).json()]


@pytest.mark.parametrize("path", ["materials", "materials/free/file", "history"])
def test_login_is_required(client, admin, path):
    assert client.get(f"/api/downloads/{path}").status_code == 401
    assert admin.requests == []


def test_list_has_only_downloadable_published_files(client):
    items = client.get("/api/downloads/materials", headers=AUTH).json()
    assert [i["id"] for i in items] == ["free", "notes", "sci", "evil"]
    items = client.get("/api/downloads/materials?category=Study Notes", headers=AUTH).json()
    assert items == [{"id": "notes", "title": "Title notes", "category": "Study Notes",
                      "file_name": "notes.pdf", "file_type": "application/pdf"}]
    assert client.get("/api/downloads/materials?category=Exam Test", headers=AUTH).status_code == 422


def test_download_sends_the_whole_file_as_an_attachment(client):
    r = get_file(client, "free")
    assert r.status_code == 200 and r.content == PDF
    assert r.headers["content-type"] == "application/pdf"
    assert r.headers["content-length"] == str(len(PDF))
    assert r.headers["content-disposition"].startswith('attachment; filename="notes.pdf"')
    assert r.headers["x-content-type-options"] == "nosniff"


@pytest.mark.parametrize("mid,status", [("paid", 403), ("exam", 404), ("book", 404), ("draft", 404),
                                        ("missing", 404), ("evil", 404)])
def test_files_that_may_not_be_downloaded(client, admin, mid, status):
    assert get_file(client, mid).status_code == status
    assert admin.requests == ["http://admin.test/api/materials"]  # the file itself was never fetched
    assert history(client) == []


def test_history_is_per_student_newest_first_without_duplicates(client):
    for mid in ("free", "notes", "free"):
        assert get_file(client, mid).status_code == 200
    assert history(client) == ["free", "notes"]
    client.current["user"] = "student-2"
    assert history(client) == []


def test_interrupted_download_is_not_in_history(client, admin):
    def broken():
        yield b"%PDF-"
        raise httpx.ReadError("connection lost")

    admin.file = lambda: httpx.Response(200, content=broken())
    with pytest.raises(httpx.ReadError):
        get_file(client, "free")
    assert history(client) == []


def test_too_large_file(client, admin, monkeypatch):
    monkeypatch.setattr(store_module, "MAX_DOWNLOAD_BYTES", 1000)
    assert get_file(client, "free").status_code == 413
    admin.file = lambda: httpx.Response(200, content=iter([PDF]))  # size not announced
    with pytest.raises(RuntimeError):
        get_file(client, "free")
    assert history(client) == []


def test_download_works_even_if_history_cannot_be_saved(client, store, monkeypatch):
    def fail(*_args):
        raise RuntimeError("database down")

    monkeypatch.setattr(store, "_save_download", fail)
    assert get_file(client, "free").content == PDF


def test_admin_panel_problems(client, admin, monkeypatch):
    admin.file = lambda: httpx.Response(500)
    assert get_file(client, "free").status_code == 503
    admin.file = lambda: httpx.Response(404)
    assert get_file(client, "free").status_code == 404
    admin.materials = {"unexpected": True}
    assert client.get("/api/downloads/materials", headers=AUTH).status_code == 503
    monkeypatch.setenv("ADMIN_API_URL", "")
    assert client.get("/api/downloads/materials", headers=AUTH).status_code == 503
    assert client.get("/api/downloads/history", headers=AUTH).status_code == 200  # needs no Admin Panel


def test_download_limit_is_per_student(client):
    for _ in range(30):
        assert get_file(client, "free").status_code == 200
    assert get_file(client, "free").status_code == 429
    client.current["user"] = "student-2"
    assert get_file(client, "free").status_code == 200


def test_unknown_file_type_is_sent_as_plain_bytes(client, admin):
    admin.materials = [material("free", name="x.html", ctype="text/html")]
    assert get_file(client, "free").headers["content-type"] == "application/octet-stream"


def test_file_names_are_safe_and_keep_hindi():
    assert safe_file_name("../../etc/pass\r\nwd.pdf", "T") == "etc_pass_wd.pdf"
    assert safe_file_name("", "Title") == "Title"
    assert safe_file_name("..", "///") == "download"
    assert safe_file_name("a" * 300 + ".pdf", "T") == "a" * 120 + ".pdf"
    header = content_disposition("विज्ञान नोट्स.pdf")
    header.encode("ascii")  # HTTP headers cannot carry Hindi directly
    assert header.endswith("filename*=UTF-8''" + quote("विज्ञान नोट्स.pdf", safe=""))
