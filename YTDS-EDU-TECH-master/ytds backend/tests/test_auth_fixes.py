"""
Regression tests for the auth/OTP fixes (offline, fully mocked).

Run with: python -m pytest tests/test_auth_fixes.py -v
"""

import os
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from unittest.mock import MagicMock, patch

os.environ["SUPABASE_URL"] = "https://mock.supabase.co"
os.environ["SUPABASE_KEY"] = "mock_key"
os.environ["SUPABASE_SERVICE_ROLE_KEY"] = "mock_service_role_key"

import pytest
from fastapi.testclient import TestClient

from app.main import app
from app.rate_limiting import InMemoryRateLimiter, get_rate_limiter, set_rate_limiter

client = TestClient(app)

EMAIL = "student@example.com"
UUID = "11111111-1111-1111-1111-111111111111"
PAYLOAD = {
    "full_name": "Test Student",
    "mobile_number": "9876543210",
    "email": EMAIL,
    "district": "Bengaluru",
    "state": "Karnataka",
    "password": "Password123!",
    "confirm_password": "Password123!",
}
PROFILE = {
    "id": UUID,
    "full_name": "Test Student",
    "email": EMAIL,
    "mobile_number": "9876543210",
    "district": "Bengaluru",
    "state": "Karnataka",
}


@pytest.fixture(autouse=True)
def _fresh_limiter():
    original = get_rate_limiter()
    set_rate_limiter(InMemoryRateLimiter(window_seconds=60, max_attempts=5))
    yield
    set_rate_limiter(original)


def _ts(hours):
    return (datetime.now(timezone.utc) + timedelta(hours=hours)).isoformat()


def _pending(email=EMAIL, hours=1, mobile="9876543210"):
    return {
        "email": email,
        "full_name": "Test Student",
        "mobile_number": mobile,
        "district": "Bengaluru",
        "state": "Karnataka",
        "auth_id": UUID,
        "expires_at": _ts(hours),
    }


class FakeTable:
    """Records calls; select().eq(col, val) filters ``rows`` by column."""

    def __init__(self, rows=None):
        self.rows = list(rows or [])
        self.upserts, self.updates, self.deletes = [], [], []
        self._mode, self._payload = None, None

    def select(self, *_a, **_k):
        self._mode = "select"
        return self

    def upsert(self, payload, **_k):
        self.upserts.append(payload)
        self._mode = "upsert"
        return self

    def update(self, payload):
        self._mode, self._payload = "update", payload
        return self

    def delete(self):
        self._mode = "delete"
        return self

    def eq(self, col, val):
        if self._mode == "select":
            self._filtered = [r for r in self.rows if r.get(col) == val]
        elif self._mode == "update":
            self.updates.append((col, val, self._payload))
        elif self._mode == "delete":
            self.deletes.append((col, val))
            self.rows = [r for r in self.rows if r.get(col) != val]
        return self

    def limit(self, _n):
        return self

    def execute(self):
        data = getattr(self, "_filtered", []) if self._mode == "select" else []
        self._filtered = []
        return MagicMock(data=data)


def _admin(tables):
    admin = MagicMock()
    cache = {name: FakeTable(rows) for name, rows in tables.items()}
    admin.table.side_effect = lambda name: cache.setdefault(name, FakeTable())
    created = MagicMock()
    created.user.id = UUID
    admin.auth.admin.create_user.return_value = created
    admin.auth.admin.list_users.return_value = []
    admin.cache = cache
    return admin


def _auth_ok():
    session = MagicMock(access_token="at", refresh_token="rt", expires_in=3600)
    user = MagicMock(id=UUID, email=EMAIL)
    return MagicMock(session=session, user=user)


def _sup(otp_error=None, verify=None):
    sup = MagicMock()
    if otp_error:
        sup.auth.sign_in_with_otp.side_effect = Exception(otp_error)
    if verify == "fail":
        sup.auth.verify_otp.side_effect = Exception("Token has expired or is invalid")
    else:
        sup.auth.verify_otp.return_value = _auth_ok()
    return sup


@contextmanager
def _patched(admin, sup):
    with patch("app.routes.auth.get_admin_supabase", return_value=admin), patch(
        "app.routes.auth.get_supabase", return_value=sup
    ):
        yield


# --- Input normalisation ---------------------------------------------------

def test_email_is_lowercased_before_lookup_and_otp():
    admin, sup = _admin({}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/register", json={**PAYLOAD, "email": "  Student@Example.COM "})
    assert r.status_code == 200, r.text
    assert admin.cache["pending_registrations"].upserts[0]["email"] == EMAIL
    sent = sup.auth.sign_in_with_otp.call_args[0][0]
    assert sent["email"] == EMAIL


def test_mobile_with_country_code_is_normalised():
    admin, sup = _admin({}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/register", json={**PAYLOAD, "mobile_number": "+91 98765-43210"})
    assert r.status_code == 200, r.text
    assert admin.cache["pending_registrations"].upserts[0]["mobile_number"] == "9876543210"


@pytest.mark.parametrize("mobile", ["98765abcde", "12345", "98765432101234"])
def test_invalid_mobile_rejected(mobile):
    r = client.post("/auth/register", json={**PAYLOAD, "mobile_number": mobile})
    assert r.status_code == 422


@pytest.mark.parametrize("otp,status", [("12345678", 200), (" 123456 ", 200), ("12ab56", 422), ("12345", 422)])
def test_otp_format(otp, status):
    admin, sup = _admin({"pending_registrations": [_pending()]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/verify-otp", json={"email": EMAIL, "otp": otp})
    assert r.status_code == status, r.text


# --- Registration ----------------------------------------------------------

def test_supabase_resend_cooldown_returns_429_and_keeps_pending_row():
    """Double-tapping Register must not delete the row the first code belongs to."""
    admin = _admin({})
    sup = _sup(otp_error="For security purposes, you can only request this after 42 seconds.")
    with _patched(admin, sup):
        r = client.post("/auth/register", json=PAYLOAD)
    assert r.status_code == 429, r.text
    assert admin.cache["pending_registrations"].deletes == []


def test_expired_pending_row_does_not_block_mobile_forever():
    stale = _pending(email="someone@else.com", hours=-2)
    admin, sup = _admin({"pending_registrations": [stale]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/register", json=PAYLOAD)
    assert r.status_code == 200, r.text
    assert ("email", "someone@else.com") in admin.cache["pending_registrations"].deletes


def test_active_pending_row_for_other_email_still_blocks_mobile():
    other = _pending(email="someone@else.com", hours=1)
    admin, sup = _admin({"pending_registrations": [other]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/register", json=PAYLOAD)
    assert r.status_code == 400
    assert "pending registration" in r.json()["detail"]


def test_register_then_verify_have_separate_rate_limits():
    admin, sup = _admin({}), _sup(verify="fail")
    with _patched(admin, sup):
        assert client.post("/auth/register", json=PAYLOAD).status_code == 200
        admin.cache["pending_registrations"].rows = [_pending()]
        for _ in range(5):
            r = client.post("/auth/verify-otp", json={"email": EMAIL, "otp": "000000"})
            assert r.status_code == 401, r.text
        r = client.post("/auth/verify-otp", json={"email": EMAIL, "otp": "000000"})
        assert r.status_code == 429


def test_verify_otp_returns_full_profile_and_session():
    admin, sup = _admin({"pending_registrations": [_pending()]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/verify-otp", json={"email": EMAIL, "otp": "123456"})
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["session"]["refresh_token"] == "rt"
    assert body["profile"] == PROFILE
    assert body["user"]["id"] == UUID


# --- Login -----------------------------------------------------------------

def test_send_login_otp_unknown_email_404_and_no_email_sent():
    admin, sup = _admin({}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/send-login-otp", json={"email": EMAIL})
    assert r.status_code == 404
    sup.auth.sign_in_with_otp.assert_not_called()


def test_login_returns_profile_for_android_session_storage():
    admin, sup = _admin({"student_profiles": [PROFILE]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/verify-login-otp", json={"email": EMAIL, "otp": "123456"})
    assert r.status_code == 200, r.text
    assert r.json()["profile"]["full_name"] == "Test Student"


def test_login_with_unfinished_registration_completes_profile():
    admin, sup = _admin({"pending_registrations": [_pending()]}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/verify-login-otp", json={"email": EMAIL, "otp": "123456"})
    assert r.status_code == 200, r.text
    assert admin.cache["student_profiles"].upserts[0]["id"] == UUID
    assert ("email", EMAIL) in admin.cache["pending_registrations"].deletes


def test_login_without_profile_or_pending_is_403():
    admin, sup = _admin({}), _sup()
    with _patched(admin, sup):
        r = client.post("/auth/verify-login-otp", json={"email": EMAIL, "otp": "123456"})
    assert r.status_code == 403


# --- Session ---------------------------------------------------------------

def test_refresh_token_success():
    sup = MagicMock()
    sup.auth.refresh_session.return_value = _auth_ok()
    with patch("app.routes.auth.get_supabase", return_value=sup):
        r = client.post("/auth/refresh-token", json={"refresh_token": "rt"})
    assert r.status_code == 200, r.text
    assert r.json()["session"]["access_token"] == "at"


def test_refresh_token_invalid():
    sup = MagicMock()
    sup.auth.refresh_session.side_effect = Exception("Invalid Refresh Token")
    with patch("app.routes.auth.get_supabase", return_value=sup):
        r = client.post("/auth/refresh-token", json={"refresh_token": "bad"})
    assert r.status_code == 401


def test_profile_lowercase_bearer_scheme_accepted():
    sup = MagicMock()
    sup.auth.get_user.return_value = MagicMock(user=MagicMock(id=UUID))
    sup.table.return_value.select.return_value.eq.return_value.limit.return_value.execute.return_value = MagicMock(
        data=[PROFILE]
    )
    with patch("app.routes.auth.get_supabase", return_value=sup):
        r = client.get("/auth/profile", headers={"Authorization": "bearer tok"})
    assert r.status_code == 200, r.text


# --- Profile update & logout ------------------------------------------------

def _user_sup(update_rows=None, update_error=None):
    sup = MagicMock()
    sup.auth.get_user.return_value = MagicMock(user=MagicMock(id=UUID))
    update = sup.table.return_value.update
    if update_error:
        update.return_value.eq.return_value.execute.side_effect = Exception(update_error)
    else:
        update.return_value.eq.return_value.execute.return_value = MagicMock(data=update_rows or [])
    return sup


def test_update_profile_changes_only_allowed_fields_with_user_token():
    sup = _user_sup(update_rows=[{**PROFILE, "district": "Mysuru"}])
    admin = _admin({"student_profiles": [PROFILE]})
    with _patched(admin, sup):
        r = client.patch(
            "/auth/profile",
            headers={"Authorization": "Bearer tok"},
            json={"district": " Mysuru ", "email": "hacker@x.com", "id": "other"},
        )
    assert r.status_code == 200, r.text
    sup.postgrest.auth.assert_called_once_with("tok")
    sent = sup.table.return_value.update.call_args[0][0]
    assert sent["district"] == "Mysuru"
    assert "email" not in sent and "id" not in sent
    sup.table.return_value.update.return_value.eq.assert_called_once_with("id", UUID)


def test_update_profile_rejects_mobile_of_another_student():
    other = {**PROFILE, "id": "22222222-2222-2222-2222-222222222222", "mobile_number": "9123456789"}
    admin, sup = _admin({"student_profiles": [PROFILE, other]}), _user_sup()
    with _patched(admin, sup):
        r = client.patch(
            "/auth/profile", headers={"Authorization": "Bearer tok"}, json={"mobile_number": "9123456789"}
        )
    assert r.status_code == 400
    sup.table.return_value.update.assert_not_called()


def test_update_profile_requires_token_and_fields():
    assert client.patch("/auth/profile", json={"district": "X"}).status_code == 401
    admin, sup = _admin({}), _user_sup()
    with _patched(admin, sup):
        r = client.patch("/auth/profile", headers={"Authorization": "Bearer tok"}, json={})
    assert r.status_code == 400


def test_update_profile_db_unique_violation_is_400():
    admin, sup = _admin({}), _user_sup(update_error='duplicate key value violates unique constraint (23505)')
    with _patched(admin, sup):
        r = client.patch(
            "/auth/profile", headers={"Authorization": "Bearer tok"}, json={"mobile_number": "9123456789"}
        )
    assert r.status_code == 400


def test_logout_revokes_session_server_side():
    admin, sup = _admin({}), _user_sup()
    with _patched(admin, sup):
        r = client.post("/auth/logout", headers={"Authorization": "Bearer tok"})
    assert r.status_code == 200
    admin.auth.admin.sign_out.assert_called_once_with("tok", "local")


def test_logout_succeeds_even_if_supabase_signout_fails():
    admin, sup = _admin({}), _user_sup()
    admin.auth.admin.sign_out.side_effect = Exception("network")
    with _patched(admin, sup):
        r = client.post("/auth/logout", headers={"Authorization": "Bearer tok"})
    assert r.status_code == 200
