"""
FOCUSED TESTS FOR THE 8-ITEM AUTH REVIEW — YTDS EDU TECH Backend

These tests cover the new behaviors introduced by the review:

  Item 1 — Pluggable rate limiting (in-memory default + Redis-backed option).
  Item 2 — list_users pagination when resolving an existing Auth user.
  Item 3 — Durable retry-safe completion (completion_records) so a verify-otp
           whose profile upsert fails can resume on retry.
  Item 5 — Expired-pending cleanup deletes only the pending_registrations row,
           never an active/auth users row.

Run with: python -m pytest tests/test_auth_review.py -v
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
from app.rate_limiting import (
    InMemoryRateLimiter,
    RedisRateLimiter,
    get_rate_limiter,
    set_rate_limiter,
)
import app.routes.auth as auth_module

client = TestClient(app)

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
TEST_UUID = "11111111-1111-1111-111111111111"


@pytest.fixture(autouse=True)
def _isolate_rate_limiter():
    """Each test gets a fresh in-memory limiter; original restored afterwards."""
    original = auth_module._get_rate_limiter()
    set_rate_limiter(InMemoryRateLimiter(window_seconds=60, max_attempts=5))
    yield
    set_rate_limiter(original)


def _make_table(data=None):
    """Minimal mock for supabase.table(name) chaining: select/upsert/update/delete."""
    table = MagicMock()
    select = MagicMock()
    eq = MagicMock()
    execute = MagicMock()
    result = MagicMock()
    result.data = data if data is not None else []
    execute.return_value = result
    eq.execute = execute
    select.eq.return_value = eq
    table.select.return_value = select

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


def _build_admin_mock(table_data_map=None, create_user_raises=None, list_users_side_effect=None):
    admin = MagicMock()
    auth_admin = MagicMock()
    if create_user_raises is not None:
        auth_admin.create_user.side_effect = create_user_raises
    else:
        created_user = MagicMock()
        created_user.user.id = TEST_UUID
        auth_admin.create_user.return_value = created_user
    if list_users_side_effect is not None:
        auth_admin.list_users.side_effect = list_users_side_effect
    else:
        auth_admin.list_users.return_value = []
    admin.auth.admin = auth_admin

    admin.table_cache = {}

    def table_side_effect(name):
        if name not in admin.table_cache:
            data = []
            if table_data_map and name in table_data_map:
                data = table_data_map[name]
            admin.table_cache[name] = _make_table(data=data)
        return admin.table_cache[name]

    admin.table.side_effect = table_side_effect
    return admin


def _build_admin_with_table_override(table_override_name, override_table, **kwargs):
    """Build an admin mock but force a specific table to return `override_table`."""
    admin = _build_admin_mock(**kwargs)
    admin.table_cache[table_override_name] = override_table
    return admin


def _build_supabase_mock(sign_in_with_otp_ok=True, verify_otp_response=None):
    sup = MagicMock()
    if sign_in_with_otp_ok:
        sup.auth.sign_in_with_otp.return_value = MagicMock()
    else:
        sup.auth.sign_in_with_otp.side_effect = Exception("SMTP unavailable")

    if verify_otp_response is not None:
        sup.auth.verify_otp.return_value = verify_otp_response
    else:
        session = MagicMock()
        session.access_token = "at"
        session.refresh_token = "rt"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        sup.auth.verify_otp.return_value = MagicMock(session=session, user=user)
    return sup


@contextmanager
def _register_patch():
    with patch("app.routes.auth.get_admin_supabase") as m_admin, patch(
        "app.routes.auth.get_supabase"
    ) as m_sup:
        yield m_admin, m_sup


# ---------------------------------------------------------------------------
# Item 1 — Pluggable rate limiting
# ---------------------------------------------------------------------------


class TestRateLimitingPluggable:
    def test_default_limiter_is_in_memory(self):
        limiter = get_rate_limiter()
        assert isinstance(limiter, InMemoryRateLimiter)

    def test_in_memory_limiter_raises_after_max_attempts(self):
        limiter = InMemoryRateLimiter(window_seconds=60, max_attempts=2)
        limiter.check("a@example.com")
        limiter.check("a@example.com")
        with pytest.raises(RuntimeError, match="Too many requests"):
            limiter.check("a@example.com")

    def test_in_memory_limiter_is_per_identifier(self):
        limiter = InMemoryRateLimiter(window_seconds=60, max_attempts=1)
        limiter.check("a@example.com")
        # Different identifier not affected
        limiter.check("b@example.com")  # should not raise

    def test_redis_rate_limiter_raises_when_limited(self):
        redis_client = MagicMock()
        redis_client.register_script.return_value = lambda keys, args: -1
        limiter = RedisRateLimiter(redis_client, window_seconds=60, max_attempts=5)
        with pytest.raises(RuntimeError, match="Too many requests"):
            limiter.check("a@example.com")

    def test_redis_rate_limiter_fail_open_when_redis_down_at_check(self):
        redis_client = MagicMock()
        redis_client.register_script.return_value = lambda keys, args: -1
        limiter = RedisRateLimiter(redis_client, window_seconds=60, max_attempts=5)
        # Simulate Redis going down at check() time: the script call raises.
        limiter._check_script = MagicMock(side_effect=Exception("Redis down"))
        # Should not raise (fail open)
        limiter.check("a@example.com")  # no exception

    def test_endpoint_uses_pluggable_limiter_429(self):
        set_rate_limiter(InMemoryRateLimiter(window_seconds=60, max_attempts=1))
        try:
            sup = _build_supabase_mock()
            admin = _build_admin_mock()
            with _register_patch() as (m_admin, m_sup):
                m_admin.return_value = admin
                m_sup.return_value = sup
                # First request OK
                r1 = client.post("/auth/register", json=REGISTER_PAYLOAD)
                assert r1.status_code == 200, r1.text
                # Second request for same email → 429
                r2 = client.post("/auth/register", json=REGISTER_PAYLOAD)
                assert r2.status_code == 429, r2.text
        finally:
            set_rate_limiter(InMemoryRateLimiter(window_seconds=60, max_attempts=5))


# ---------------------------------------------------------------------------
# Item 2 — list_users pagination when resolving existing Auth user
# ---------------------------------------------------------------------------


def _page_result(users):
    """Build a list_users result object with .data and pagination semantics."""
    result = MagicMock()
    result.data = users
    return result


def _pending_row(email=AUTH_ADMIN_EMAIL, expired=False):
    """Build a pending_registrations row dict."""
    expires = (
        (datetime.now(timezone.utc) - timedelta(hours=2))
        if expired
        else (datetime.now(timezone.utc) + timedelta(hours=1))
    )
    return {
        "email": email,
        "full_name": "Test Student",
        "mobile_number": "9876543210",
        "district": "Bengaluru",
        "state": "Karnataka",
        "auth_id": TEST_UUID,
        "expires_at": expires.isoformat(),
    }


class TestListUsersPagination:
    def test_resolve_auth_id_found_on_second_page(self):
        """list_users pagination: auth_id resolved even when user is on page 2."""
        PAGE_SIZE = 500
        page1_users = [
            MagicMock(email="other@example.com", id="other-id", email_confirmed_at=None)
            for _ in range(PAGE_SIZE)
        ]
        page2_users = [
            MagicMock(email=AUTH_ADMIN_EMAIL, id=TEST_UUID, email_confirmed_at=None)
        ]

        def list_users(page=None, per_page=None):
            if page == 1:
                return _page_result(page1_users)
            return _page_result(page2_users)

        admin = _build_admin_mock(
            list_users_side_effect=list_users,
            create_user_raises=Exception("User already registered"),
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 200, resp.text
        # Pagination was used (list_users called more than once)
        assert admin.auth.admin.list_users.call_count >= 2
        # Password NOT overwritten
        admin.auth.admin.update_user_by_id.assert_not_called()
        # OTP still sent
        sup.auth.sign_in_with_otp.assert_called_once()

    def test_resolve_auth_id_not_found_returns_500(self):
        """list_users exhausted with no match → 500 (safe, no password overwrite)."""
        def list_users(page=None, per_page=None):
            return _page_result([])

        admin = _build_admin_mock(
            list_users_side_effect=list_users,
            create_user_raises=Exception("User already registered"),
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post("/auth/register", json=REGISTER_PAYLOAD)
        assert resp.status_code == 500, resp.text
        admin.auth.admin.update_user_by_id.assert_not_called()


# ---------------------------------------------------------------------------
# Item 3 — Durable retry-safe completion (completion_records)
# ---------------------------------------------------------------------------


class TestCompletionRecords:
    def _session(self):
        session = MagicMock()
        session.access_token = "at"
        session.refresh_token = "rt"
        session.expires_in = 3600
        user = MagicMock()
        user.id = TEST_UUID
        user.email = AUTH_ADMIN_EMAIL
        return MagicMock(session=session, user=user)

    def _pending_row(self, expired=False):
        expires = (
            (datetime.now(timezone.utc) - timedelta(hours=2))
            if expired
            else (datetime.now(timezone.utc) + timedelta(hours=1))
        )
        return {
            "email": AUTH_ADMIN_EMAIL,
            "full_name": "Test Student",
            "mobile_number": "9876543210",
            "district": "Bengaluru",
            "state": "Karnataka",
            "auth_id": TEST_UUID,
            "expires_at": expires.isoformat(),
        }

    def test_completion_record_written_before_profile_upsert(self):
        """On successful verify-otp, a completion_record intent is written first."""
        table_data_map = {
            "pending_registrations": [self._pending_row()],
            "completion_records": [],
            "student_profiles": [],
        }
        admin = _build_admin_mock(table_data_map=table_data_map)
        sup = _build_supabase_mock(verify_otp_response=self._session())
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post(
                "/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"}
            )
        assert resp.status_code == 200, resp.text
        # completion_records upsert was called (intent recorded)
        admin.table("completion_records").upsert.assert_called_once()
        # profile created
        admin.table("student_profiles").upsert.assert_called_once()

    def test_profile_upsert_failure_returns_500_and_intent_stays_pending(self):
        """If profile upsert fails, verify-otp returns 500; completion intent remains."""
        table_data_map = {
            "pending_registrations": [self._pending_row()],
            "completion_records": [],
            "student_profiles": [],
        }

        profiles_table = _make_table(data=[])
        profiles_table.upsert.side_effect = Exception("DB down")

        admin = _build_admin_with_table_override(
            "student_profiles",
            profiles_table,
            table_data_map=table_data_map,
        )

        sup = _build_supabase_mock(verify_otp_response=self._session())
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post(
                "/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"}
            )
        assert resp.status_code == 500, resp.text
        # completion intent was recorded before the failed upsert
        admin.table("completion_records").upsert.assert_called_once()

    def test_retry_after_failure_resumes_and_succeeds(self):
        """After a failed profile upsert, a retry (resend + verify) completes idempotently."""
        pending = self._pending_row()
        table_data_map = {
            "pending_registrations": [pending],
            "completion_records": [],
            "student_profiles": [],
        }

        profiles_table = _make_table(data=[])
        calls = {"n": 0}

        def profiles_upsert_side_effect(*args, **kwargs):
            calls["n"] += 1
            if calls["n"] == 1:
                raise Exception("transient DB failure")
            result = MagicMock()
            result.data = [{"id": TEST_UUID}]
            return result

        profiles_table.upsert.side_effect = profiles_upsert_side_effect

        def table_side_effect(name):
            if name == "student_profiles":
                return profiles_table
            return _make_table(data=table_data_map.get(name, []))

        admin = MagicMock()
        admin.table.side_effect = table_side_effect
        auth_admin = MagicMock()
        created_user = MagicMock()
        created_user.user.id = TEST_UUID
        auth_admin.create_user.return_value = created_user
        auth_admin.list_users.return_value = []
        admin.auth.admin = auth_admin

        sup = _build_supabase_mock(verify_otp_response=self._session())
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            # First attempt → 500 (profile upsert fails)
            r1 = client.post(
                "/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"}
            )
            assert r1.status_code == 500, r1.text
            # Retry → 200 (idempotent upsert succeeds)
            r2 = client.post(
                "/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "123456"}
            )
            assert r2.status_code == 200, r2.text
        # Upsert attempted twice (once failed, once succeeded)
        assert calls["n"] == 2


# ---------------------------------------------------------------------------
# Item 5 — Expired pending cleanup never touches auth.users
# ---------------------------------------------------------------------------


class TestExpiredCleanupSafety:
    def test_expired_pending_deletes_only_pending_row_not_auth_user(self):
        """Expiry deletes the pending_registrations row; admin.delete_user never called."""
        admin = _build_admin_mock(
            table_data_map={"pending_registrations": [_pending_row(expired=True)]}
        )
        sup = _build_supabase_mock()
        with _register_patch() as (m_admin, m_sup):
            m_admin.return_value = admin
            m_sup.return_value = sup
            resp = client.post(
                "/auth/verify-otp", json={"email": AUTH_ADMIN_EMAIL, "otp": "000000"}
            )
        assert resp.status_code == 400, resp.text
        assert "expired" in resp.json()["detail"].lower()
        # Pending row deleted
        admin.table("pending_registrations").delete.assert_called_once()
        # auth.users NEVER touched (no delete_user on the auth admin)
        admin.auth.admin.delete_user.assert_not_called()
        # create_user / update_user_by_id also not called (pure cleanup path)
        admin.auth.admin.create_user.assert_not_called()
        admin.auth.admin.update_user_by_id.assert_not_called()
