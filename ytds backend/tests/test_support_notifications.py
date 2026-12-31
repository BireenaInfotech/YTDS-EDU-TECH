"""Offline tests for Help & Support and Notifications (in-memory stores, fake Admin Panel, mocked auth).

Run with: python -m pytest tests/test_support_notifications.py -v
"""

import os

os.environ.setdefault("SUPABASE_URL", "https://mock.supabase.co")
os.environ.setdefault("SUPABASE_KEY", "mock_key")
os.environ.setdefault("SUPABASE_SERVICE_ROLE_KEY", "mock_service_role_key")

import time
from datetime import datetime, timezone
from typing import Optional

import httpx
import pytest
from fastapi import Header, HTTPException
from fastapi.testclient import TestClient
from postgrest.exceptions import APIError

from app.main import app
from app.routes.auth import get_user_token
from notifications import store as notification_module
from notifications.routes import get_notification_store
from notifications.store import InMemoryNotificationStore, MAX_AGE_MS
from support import routes as support_routes
from support.routes import get_support_store
from support.store import InMemorySupportStore, to_ms

AUTH = {"Authorization": "Bearer t"}
GOOD = {"subject": "Login", "message": "OTP नहीं आया"}
NOW = int(time.time() * 1000)


@pytest.fixture
def support():
    return InMemorySupportStore()


@pytest.fixture
def notices():
    return InMemoryNotificationStore()


@pytest.fixture
def client(support, notices, monkeypatch):
    current = {"user": "student-1", "admin": lambda _request: httpx.Response(200, json=[])}

    def fake_user_token(authorization: Optional[str] = Header(None)):
        if not authorization:
            raise HTTPException(401, "Missing authorization header")
        return current["user"], "token"

    monkeypatch.setenv("ADMIN_API_URL", "http://admin.test/")
    monkeypatch.setattr(notification_module, "_new_client", lambda: httpx.Client(
        transport=httpx.MockTransport(lambda request: current["admin"](request))))
    app.dependency_overrides[get_support_store] = lambda: support
    app.dependency_overrides[get_notification_store] = lambda: notices
    app.dependency_overrides[get_user_token] = fake_user_token
    support_routes._message_limiter.reset()
    c = TestClient(app)
    c.current = current
    yield c
    app.dependency_overrides.clear()


def send(client, **changes):
    return client.post("/api/support/messages", json={**GOOD, **changes}, headers=AUTH)


def notifications(client):
    r = client.get("/api/notifications", headers=AUTH)
    assert r.status_code == 200, r.text
    return r.json()


def test_login_is_required(client, support):
    assert client.post("/api/support/messages", json=GOOD).status_code == 401
    assert client.get("/api/support/messages").status_code == 401
    assert client.get("/api/notifications").status_code == 401
    assert support.rows == []


# --- Help & Support ----------------------------------------------------------


def test_message_is_saved_for_the_student_from_the_token(client, support):
    r = send(client, subject="  Login  ", user_id="someone-else")
    assert r.status_code == 201
    assert r.json()["subject"] == "Login" and r.json()["reply"] is None
    assert support.rows[0]["user_id"] == "student-1" and support.rows[0]["message"] == "OTP नहीं आया"


@pytest.mark.parametrize("changes", [{"subject": "   "}, {"message": ""}, {"subject": "x" * 121}, {"message": "x" * 2001}])
def test_empty_or_too_long_messages_are_refused(client, support, changes):
    assert send(client, **changes).status_code == 422
    assert support.rows == []


def test_students_see_only_their_own_messages_newest_first(client):
    send(client, subject="first")
    send(client, subject="second")
    assert [m["subject"] for m in client.get("/api/support/messages", headers=AUTH).json()] == ["second", "first"]
    client.current["user"] = "student-2"
    assert client.get("/api/support/messages", headers=AUTH).json() == []


def test_message_limit_is_per_student(client):
    assert [send(client).status_code for _ in range(6)] == [201] * 5 + [429]
    client.current["user"] = "student-2"
    assert send(client).status_code == 201


# --- Notifications -------------------------------------------------------------


def test_list_joins_all_sources_newest_first(client, notices):
    notices.announcements = [{"id": "a", "title": "Holiday", "body": None, "created_at": to_time(NOW - 3000)}]
    notices.replies = {"student-1": [{"id": "r", "subject": "Login", "reply": "Fixed", "replied_at": to_time(NOW - 1000)}]}
    client.current["admin"] = lambda _r: httpx.Response(200, json=[
        {"id": "m", "title": "Algebra", "category": "Free PDFs", "published": True, "updated": NOW - 2000},
        {"id": "d", "title": "Draft", "category": "Free PDFs", "published": False, "updated": NOW},
        {"id": "broken"}, "broken"])
    items = notifications(client)
    assert [(i["id"], i["kind"], i["category"]) for i in items] == [
        ("reply-r", "reply", None), ("material-m", "material", "Free PDFs"), ("announcement-a", "announcement", None)]
    client.current["user"] = "student-2"
    assert "reply-r" not in [i["id"] for i in notifications(client)]  # replies are private


def test_old_notifications_are_left_out(client, notices):
    notices.announcements = [{"id": "old", "title": "Old", "body": "", "created_at": to_time(NOW - MAX_AGE_MS - 60_000)}]
    assert notifications(client) == []


def test_admin_panel_problems_do_not_hide_the_rest(client, notices, monkeypatch):
    notices.announcements = [{"id": "a", "title": "News", "body": "", "created_at": to_time(NOW)}]

    def down(_request):
        raise httpx.ConnectError("off")

    for answer in (down, lambda _r: httpx.Response(500), lambda _r: httpx.Response(200, json={"x": 1})):
        client.current["admin"] = answer
        assert [i["id"] for i in notifications(client)] == ["announcement-a"]
    monkeypatch.setenv("ADMIN_API_URL", "")
    assert len(notifications(client)) == 1


def test_missing_tables_give_503(client, support, notices, monkeypatch):
    def fail(*_args):
        raise APIError({"message": "table not found", "code": "PGRST205", "hint": None, "details": None})

    monkeypatch.setattr(support, "_insert", fail)
    monkeypatch.setattr(support, "_messages", fail)
    monkeypatch.setattr(notices, "_announcements", fail)
    assert send(client).status_code == 503
    assert client.get("/api/support/messages", headers=AUTH).status_code == 503
    assert client.get("/api/notifications", headers=AUTH).status_code == 503


def to_time(ms):
    return datetime.fromtimestamp(ms / 1000, timezone.utc).isoformat()


def test_time_conversion():
    assert to_ms("2026-12-31T00:00:00+00:00") == to_ms("2026-12-31T00:00:00Z") == 1798675200000
    assert to_ms(None) is None
