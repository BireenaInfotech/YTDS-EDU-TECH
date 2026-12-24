"""
MOCKED (OFFLINE) AUTH TESTS — YTDS EDU TECH Backend

These tests run entirely offline with a FastAPI TestClient and unittest.mock.
No Supabase network calls are made. They verify:
  - registration (email OTP only)
  - login (email OTP only)
  - resend (email OTP only)
  - profile retrieval (RLS via bearer token)
  - security behaviors: no password overwrite, idempotency, rate limiting, expiry

Run with:  python -m pytest tests/test_auth_mocked.py -v
"""

import os
import time
from contextlib import contextmanager
from unittest.mock import patch, MagicMock

# Mock environment variables before importing the app (config.py validates them)
os.environ["SUPABASE_URL"] = "https://mock.supabase.co"
os.environ["SUPABASE_KEY"] = "mock_key"
os.environ["SUPABASE_SERVICE_ROLE_KEY"] = "mock_service_role_key"

import pytest
from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)

# ---------------------------------------------------------------------------
# Helpers & fixtures
# ---------------------------------------------------------------------------

AUTH_ADMIN_EMAIL = "student@example.com"
REGISTER_PAYLOAD = {
    "full_name": "Test Student",
    "mobile_number": "9876543210",
    "email": AUTH_ADMIN_EMAIL,
    "district": "Bengaluru",
    "state": "Karnataka",
    "password": "Password123!",
    "confirm_password": "Password123!",
}

TEST_UUID = "11111111-1111-1111-1111-111111111111"


def _clear_rate_limits():
    """Reset the in-memory rate limiter between tests so tests are isolated."""
    from app.routes.auth import _rate_limit_records, _rate_limit_lock
    with _rate_limit_lock:
        _rate_limit_records.clear()


@pytest.fixture(autouse=True)
def _isolate_rate_limits():
    _clear_rate_limits()
    yield
    _clear_rate_limits()


# --- Mock client builders ---

def _make_mock_table(data=None, count=None, single=False):
    """Build a mock for supabase.table(...).select(...).eq(...).execute()."""
    table = MagicMock()
    select = MagicMock()
    eq = MagicMock()
    execute = MagicMock()
    result = MagicMock()
    result.data = data if data is not None else []
    if count is not None:
        result.count = count
    if single:
        result.data = (data or [None])[0] if data else None
    execute.return_value = result
    eq.execute = execute
    select.eq.return_value = eq
    table.select.return_value = select

    # Support upsert, update, delete chaining
    upsert_obj = MagicMock()
    upsert_obj.execute.return_value = result
    table.upsert.return_value = upsert_obj

    update_obj = MagicMock()
    update_eq = MagicMock()
    update_eq.execute.return_value = result
    update_obj.eq.return_value = update_eq
    table.update.return_value = update_obj

    delete_obj = MagicMock()
    delete_eq = MagicMock()
    delete_eq.execute.return_value = result
    delete_obj.eq.return_value = delete_eq
    table.delete.return_value = delete_obj

    return table


def _make_mock_auth_admin(create_user_raises=None, list_users_data=None):
    """Build a mock for admin_supabase.auth.admin."""
    auth_admin = MagicMock()
    if create_user_raises is not None:
        auth_admin.create_user.side_effect = create_user_raises
    else:
        created_user = MagicMock()
        created_user.user.id = TEST_UUID
        auth_admin.create_user.return_value = created_user
    if list_users_data is not None:
        user_objs = [MagicMock(email=e, email_confirmed_at=c) for e, c in list_users_data]
        auth_admin.list_users.return_value = user_objs
    else:
        auth_admin.list_users.return_value = []
    return auth_admin


def _build_admin_mock(table_data_map=None, create_user_raises=None, list_users_data=None):
    """
    Build a full admin_supabase mock with persistent per-table mocks.
    table_data_map: dict table_name -> list of rows (or None -> [])
    """
    admin = MagicMock()
    admin.auth.admin = _make_mock_auth_admin(
        create_user_raises=create_user_raises, list_users_data=list_users_data
    )

    table_cache = {}

    def table_side_effect(table_name):
        if table_name not in table_cache:
            data = []
            if table_data_map and table_name in table_data_map:
                data = table_data_map[table_name]
            table_cache[table_name] = _make_mock_table(data=data)
        return table_cache[table_name]

    admin.table.side_effect = table_side_effect
    return admin


def _build_supabase_mock(sign_in_with_otp_ok=True, verify_otp_response=None, get_user_ok=True):
    """Build a mock for the anon (user-facing) supabase client."""
    sup = MagicMock()
    if sign_in_with_otp_ok:
        sup.auth.sign_in_with_otp.return_value = MagicMock()
    else:
        sup.auth.sign_in_with_otp.side_effect = Exception("SMTP unavailable")

    if verify_otp_response is not None:
        sup.auth.verify_otp.return_value = verify_otp_response
    else:
        session = MagicMock()
        session.access_token = "access-token"
        session.refresh_token = "refresh-token"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup.auth.verify_otp.return_value = MagicMock(session=session, user=user)

    if get_user_ok:
        user_resp = MagicMock()
        user_resp.user = MagicMock()
        user_resp.user.id = TEST_UUID
        sup.auth.get_user.return_value = user_resp
    else:
        sup.auth.get_user.side_effect = Exception("invalid token")

    return sup


from contextlib import contextmanager  # noqa: E402


@contextmanager
def _register_patch():
    with patch("app.routes.auth.get_admin_supabase") as m_admin, patch(
        "app.routes.auth.get_supabase"
    ) as m_sup:
        yield m_admin, m_sup


# ---------------------------------------------------------------------------
# Registration tests
# ---------------------------------------------------------------------------

class TestRegister:
    def test_successful_registration(self):
        """Registration creates auth user, pending row, sends OTP → 200."""
        admin = _build_admin_mock()
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["success"] is True
        assert body["message"] == "Verification code sent to email"
        # auth user created
        admin.auth.admin.create_user.assert_called_once()
        # pending registration upserted
        admin.table("pending_registrations").upsert.assert_called_once()
        # OTP sent via anon client
        sup.auth.sign_in_with_otp.assert_called_once()

    def test_password_mismatch(self):
        """Mismatched passwords → 422 validation error."""
        payload = {**REGISTER_PAYLOAD, "confirm_password": "DifferentPassword!"}
        resp = client.post("/auth/register", json=payload)
        assert resp.status_code == 422

    def test_invalid_email(self):
        """Invalid email format → 422."""
        payload = {**REGISTER_PAYLOAD, "email": "not-an-email"}
        resp = client.post("/auth/register", json=payload)
        assert resp.status_code == 422

    def test_mobile_too_short(self):
        """Mobile number shorter than 10 digits → 422."""
        payload = {**REGISTER_PAYLOAD, "mobile_number": "12345"}
        resp = client.post("/auth/register", json=payload)
        assert resp.status_code == 422

    def test_duplicate_email_already_registered(self):
        """Email with an existing profile → 400."""
        admin = _build_admin_mock(
            table_data_map={
                "student_profiles": [{"id": TEST_UUID, "email": AUTH_ADMIN_EMAIL}],
            }
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 400, resp.text
        assert "already registered" in resp.json()["detail"].lower()
        # No auth user creation attempted (short-circuited at profile check)
        admin.auth.admin.create_user.assert_not_called()

    def test_duplicate_mobile_in_profiles(self):
        """Mobile already used by another profile → 400."""
        admin = _build_admin_mock(
            table_data_map={
                "student_profiles": [],
                "pending_registrations": [],
            },
        )
        # First table call (student_profiles by email) -> [], second (by mobile) -> existing
        calls = {"n": 0}

        def table_side_effect(name):
            if name == "student_profiles":
                calls["n"] += 1
                if calls["n"] == 1:
                    return _make_mock_table(data=[])  # by email
                return _make_mock_table(data=[{"id": "other-uuid"}])  # by mobile
            return _make_mock_table(data=[])
        admin.table.side_effect = table_side_effect
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 400, resp.text
        assert "mobile number" in resp.json()["detail"].lower()

    def test_otp_delivery_failure_is_not_swallowed(self):
        """SMTP failure → 500, pending registration cleaned up."""
        admin = _build_admin_mock()
        sup = _build_supabase_mock(sign_in_with_otp_ok=False)
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 500, resp.text
        assert "verification email" in resp.json()["detail"].lower()
        # Pending registration should have been deleted after SMTP failure
        admin.table("pending_registrations").delete.assert_called_once()

    def test_existing_unconfirmed_auth_account_no_password_overwrite(self):
        """Existing unconfirmed auth user → re-initiate, do NOT update password."""
        admin = _build_admin_mock(
            list_users_data=[(AUTH_ADMIN_EMAIL, None)],  # unconfirmed
        )
        # create_user raises "already registered"
        admin.auth.admin.create_user.side_effect = Exception("User already registered")
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 200, resp.text
        # auth_id resolved from list_users, not create_user
        admin.auth.admin.list_users.assert_called_once()
        # Password must NOT be overwritten: update_user_by_id must not be called
        admin.auth.admin.update_user_by_id.assert_not_called()
        # OTP still sent
        sup.auth.sign_in_with_otp.assert_called_once()

    def test_existing_confirmed_auth_account_no_password_overwrite(self):
        """Existing confirmed auth user with no profile → re-initiate, no password overwrite."""
        admin = _build_admin_mock(
            list_users_data=[(AUTH_ADMIN_EMAIL, "2026-01-01T00:00:00+00:00")],  # confirmed
        )
        admin.auth.admin.create_user.side_effect = Exception("User already registered")
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 200, resp.text
        admin.auth.admin.update_user_by_id.assert_not_called()
        sup.auth.sign_in_with_otp.assert_called_once()


# ---------------------------------------------------------------------------
# OTP verification tests
# ---------------------------------------------------------------------------

class TestVerifyOTP:
    def _pending_reg_row(self, expired=False):
        expires = (
            (datetime_now() - timedelta_seconds(3600 * 2))
            if expired
            else (datetime_now() + timedelta_seconds(3600))
        )
        return {
            "email": AUTH_ADMIN_EMAIL,
            "full_name": "Test Student",
            "mobile_number": "9876543210",
            "district": "Bengaluru",
            "state": "Karnataka",
            "auth_id": TEST_UUID,
            "expires_at": expires,
        }

    def test_invalid_otp_rejected(self):
        """Invalid OTP → 401."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [self._pending_reg_row()]}
        )
        sup = _build_supabase_mock(verify_otp_response=None)
        sup.auth.verify_otp.side_effect = Exception("invalid otp")
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "000000"})
        assert resp.status_code == 401, resp.text
        assert "invalid" in resp.json()["detail"].lower()

    def test_expired_otp_session(self):
        """Expired pending registration → 400 and row cleaned up."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [self._pending_reg_row(expired=True)]}
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "000000"})
        assert resp.status_code == 400, resp.text
        assert "expired" in resp.json()["detail"].lower()
        admin.table("pending_registrations").delete.assert_called_once()

    def test_successful_otp_verification(self):
        """Valid OTP → profile created, pending cleaned, session returned → 200."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [self._pending_reg_row()]}
        )
        session = MagicMock()
        session.access_token = "access-token"
        session.refresh_token = "refresh-token"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup = _build_supabase_mock(
            verify_otp_response=MagicMock(session=session, user=user)
        )
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"})
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["success"] is True
        assert body["profile_complete"] is True
        assert body["session"]["access_token"] == "access-token"
        assert body["profile"]["id"] == TEST_UUID
        # Pending registration deleted after profile creation
        admin.table("pending_registrations").delete.assert_called_once()

    def test_duplicate_verification_idempotent(self):
        """Verifying twice with upsert on_conflict=id → no error, one profile."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [self._pending_reg_row()]}
        )
        session = MagicMock()
        session.access_token = "at"
        session.refresh_token = "rt"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup = _build_supabase_mock(
            verify_otp_response=MagicMock(session=session, user=user)
        )
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            r1 = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"})
            r2 = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"})
        assert r1.status_code == 200, r1.text
        assert r2.status_code == 200, r2.text
        # Upsert called twice (idempotent)
        assert admin.table("student_profiles").upsert.call_count == 2

    def test_no_pending_registration_but_profile_exists(self):
        """Idempotency: profile exists, no pending reg → retry verify issues session → 200."""
        admin = _build_admin_mock(
            table_data_map={
                "pending_registrations": [],
                "student_profiles": [
                    {
                        "id": TEST_UUID,
                        "full_name": "Test Student",
                        "email": AUTH_ADMIN_EMAIL,
                        "mobile_number": "9876543210",
                        "district": "Bengaluru",
                        "state": "Karnataka",
                    }
                ],
            }
        )
        session = MagicMock()
        session.access_token = "at"
        session.refresh_token = "rt"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup = _build_supabase_mock(
            verify_otp_response=MagicMock(session=session, user=user)
        )
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"})
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["profile_complete"] is True
        assert body["profile"]["email"] == AUTH_ADMIN_EMAIL

    def test_no_pending_registration_no_profile(self):
        """No pending reg and no profile → 400."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [], "student_profiles": []}
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "000000"})
        assert resp.status_code == 400, resp.text
        assert "no pending registration" in resp.json()["detail"].lower()


# ---------------------------------------------------------------------------
# Resend OTP tests
# ---------------------------------------------------------------------------

class TestResendOTP:
    def test_successful_resend_with_pending(self):
        """Pending registration exists → OTP sent, expiry extended → 200."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [{"email": AUTH_ADMIN_EMAIL}]}
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/resend-otp", json={"email": AUTH_ADMIN_EMAIL})
        assert resp.status_code == 200, resp.text
        assert resp.json()["success"] is True
        sup.auth.sign_in_with_otp.assert_called_once()
        # Expiry extended after successful send
        admin.table("pending_registrations").update.assert_called_once()

    def test_successful_resend_without_pending(self):
        """No pending registration but a profile exists (login resend) → OTP sent → 200."""
        admin = _build_admin_mock(
            table_data_map={
                "pending_registrations": [],
                "student_profiles": [{"id": TEST_UUID, "email": AUTH_ADMIN_EMAIL}],
            }
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/resend-otp", json={"email": AUTH_ADMIN_EMAIL})
        assert resp.status_code == 200, resp.text
        sup.auth.sign_in_with_otp.assert_called_once()

    def test_resend_smtp_failure(self):
        """SMTP failure on resend → 500, expiry NOT extended."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [{"email": AUTH_ADMIN_EMAIL}]}
        )
        sup = _build_supabase_mock(sign_in_with_otp_ok=False)
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/resend-otp", json={"email": AUTH_ADMIN_EMAIL})
        assert resp.status_code == 500, resp.text
        # Expiry must NOT be extended when send failed
        admin.table("pending_registrations").update.assert_not_called()

    def test_resend_invalid_email(self):
        """Invalid email → 422."""
        resp = client.post("/auth/resend-otp", json={"email": "not-an-email"})
        assert resp.status_code == 422

    def test_resend_rate_limiting(self):
        """Too many resend attempts for same email → 429."""
        admin = _build_admin_mock(
            table_data_map={"student_profiles": [{"id": TEST_UUID, "email": AUTH_ADMIN_EMAIL}]}
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            for _ in range(6):
                resp = client.post("/auth/resend-otp", json={"email": AUTH_ADMIN_EMAIL})
            assert resp.status_code == 429, resp.text
        assert "too many requests" in resp.json()["detail"].lower()


# ---------------------------------------------------------------------------
# Login OTP tests
# ---------------------------------------------------------------------------

class TestLoginOTP:
    def test_send_login_otp_success(self):
        """send-login-otp → 200."""
        sup = _build_supabase_mock()
        admin = _build_admin_mock(table_data_map={"student_profiles": [{"id": TEST_UUID, "full_name": "Test Student", "email": AUTH_ADMIN_EMAIL}]})
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/send-login-otp", json={"email": AUTH_ADMIN_EMAIL})
        assert resp.status_code == 200, resp.text
        assert resp.json()["success"] is True

    def test_send_login_otp_failure(self):
        """send-login-otp SMTP failure → 400."""
        sup = _build_supabase_mock(sign_in_with_otp_ok=False)
        admin = _build_admin_mock(table_data_map={"student_profiles": [{"id": TEST_UUID, "full_name": "Test Student", "email": AUTH_ADMIN_EMAIL}]})
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/send-login-otp", json={"email": AUTH_ADMIN_EMAIL})
        assert resp.status_code == 400, resp.text

    def test_send_login_otp_invalid_email(self):
        resp = client.post("/auth/send-login-otp", json={"email": "not-an-email"})
        assert resp.status_code == 422

    def test_verify_login_otp_success(self):
        """Valid login OTP → session → 200."""
        session = MagicMock()
        session.access_token = "at"
        session.refresh_token = "rt"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup = _build_supabase_mock(
            verify_otp_response=MagicMock(session=session, user=user)
        )
        admin = _build_admin_mock(table_data_map={"student_profiles": [{"id": TEST_UUID, "full_name": "Test Student", "email": AUTH_ADMIN_EMAIL}]})
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post(
                "/auth/verify-login-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"}
            )
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["success"] is True
        assert body["message"] == "Login successful"
        assert body["user"]["id"] == TEST_UUID
        assert body["session"]["access_token"] == "at"
        # Android stores the session only when a profile is present
        assert body["profile"]["id"] == TEST_UUID
        assert body["profile"]["full_name"] == "Test Student"

    def test_verify_login_otp_invalid(self):
        """Invalid login OTP → 401."""
        sup = _build_supabase_mock(verify_otp_response=None)
        sup.auth.verify_otp.side_effect = Exception("invalid otp")
        with patch("app.routes.auth.get_supabase", return_value=sup):
            resp = client.post(
                "/auth/verify-login-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "000000"}
            )
        assert resp.status_code == 401, resp.text


# ---------------------------------------------------------------------------
# Profile tests (RLS via bearer token)
# ---------------------------------------------------------------------------

class TestProfile:
    def test_get_profile_unauthorized_missing_header(self):
        """No Authorization header → 401."""
        resp = client.get("/auth/profile")
        assert resp.status_code == 401

    def test_get_profile_invalid_token(self):
        """Invalid bearer token → 401."""
        sup = _build_supabase_mock(get_user_ok=False)
        with patch("app.routes.auth.get_supabase", return_value=sup):
            resp = client.get("/auth/profile", headers={"Authorization": "Bearer bad-token"})
        assert resp.status_code == 401, resp.text

    def test_get_profile_success(self):
        """Valid token + existing profile → 200 with profile data."""
        sup = _build_supabase_mock(get_user_ok=True)
        # postgrest.auth returns the client itself for chaining
        sup.postgrest.auth.return_value = sup
        sup.table.return_value.select.return_value.eq.return_value.limit.return_value.execute.return_value = (
            MagicMock(data=[{"id": TEST_UUID, "full_name": "Test Student", "email": AUTH_ADMIN_EMAIL}])
        )
        with patch("app.routes.auth.get_supabase", return_value=sup):
            resp = client.get(
                "/auth/profile", headers={"Authorization": "Bearer valid-token"}
            )
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["success"] is True
        assert body["profile"]["id"] == TEST_UUID

    def test_get_profile_not_found(self):
        """Valid token but no profile → 404."""
        sup = _build_supabase_mock(get_user_ok=True)
        sup.postgrest.auth.return_value = sup
        sup.table.return_value.select.return_value.eq.return_value.limit.return_value.execute.return_value = (
            MagicMock(data=[])
        )
        with patch("app.routes.auth.get_supabase", return_value=sup):
            resp = client.get(
                "/auth/profile", headers={"Authorization": "Bearer valid-token"}
            )
        assert resp.status_code == 404, resp.text


# ---------------------------------------------------------------------------
# Helpers for relative timestamps (avoid importing datetime at top for brevity)
# ---------------------------------------------------------------------------

from datetime import datetime, timedelta, timezone  # noqa: E402


def datetime_now():
    return datetime.now(timezone.utc)


def timedelta_seconds(seconds):
    return timedelta(seconds=seconds)
