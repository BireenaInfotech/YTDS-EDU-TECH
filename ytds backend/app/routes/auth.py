"""Authentication routes for the YTDS EDU TECH backend.

Flows (email OTP only; the mobile number is profile data, never an OTP target):

  Registration:  POST /auth/register  ->  POST /auth/verify-otp
  Login:         POST /auth/send-login-otp  ->  POST /auth/verify-login-otp
  Resend code:   POST /auth/resend-otp   (works for both flows)
  Session:       POST /auth/refresh-token, POST /auth/logout
  Profile:       GET /auth/profile, PATCH /auth/profile

Every successful OTP verification returns the same shape, so the Android app
can store the session with one code path:

    {"success": true, "message": "...", "profile_complete": true,
     "session": {...}, "profile": {...}, "user": {...}}
"""

import logging
import re
from datetime import datetime, timedelta, timezone
from typing import Annotated, Optional

from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import AfterValidator, BaseModel, BeforeValidator, EmailStr, Field, field_validator

from app.rate_limiting import InMemoryRateLimiter, get_rate_limiter
from app.supabase_client import get_admin_supabase, get_supabase

logger = logging.getLogger(__name__)

router = APIRouter()

PENDING_TTL = timedelta(hours=1)

# ---------------------------------------------------------------------------
# Rate limiting
#
# Pluggable: the default is the in-memory sliding-window limiter (fine for a
# single worker / offline tests). For multi-worker deploys swap in a Redis
# limiter via ``app.rate_limiting.set_rate_limiter(...)``. The limiter is looked
# up on every call so ``set_rate_limiter`` takes effect immediately.
#
# Keys are scoped per action ("register:<email>", "verify:<email>", ...) so that
# registering once does not eat into the attempts a student has for typing the
# code, and vice versa.
# ---------------------------------------------------------------------------


def _get_rate_limiter():
    return get_rate_limiter()


# Aliases used by the offline test suite's isolation fixture.
_default_limiter = get_rate_limiter()
if isinstance(_default_limiter, InMemoryRateLimiter):
    _rate_limit_records = _default_limiter._records
    _rate_limit_lock = _default_limiter._lock
else:  # pragma: no cover
    _rate_limit_records = None  # type: ignore[assignment]
    _rate_limit_lock = None  # type: ignore[assignment]


def _check_rate_limit(action: str, email: str) -> None:
    """Raise HTTP 429 if this action for this email is over its limit."""
    try:
        _get_rate_limiter().check(f"{action}:{email}")
    except RuntimeError as exc:
        raise HTTPException(status_code=429, detail=str(exc))


# ---------------------------------------------------------------------------
# Input normalisation
# ---------------------------------------------------------------------------


def _normalize_email(value: str) -> str:
    # Supabase Auth stores emails in lower case. Without this, "Ravi@Gmail.com"
    # would never match the stored auth user / profile row.
    return value.strip().lower()


def _normalize_mobile(value):
    if not isinstance(value, str):
        return value
    digits = re.sub(r"[\s\-()]", "", value)
    if digits.startswith("+91"):
        digits = digits[3:]
    elif len(digits) == 12 and digits.startswith("91"):
        digits = digits[2:]
    elif len(digits) == 11 and digits.startswith("0"):
        digits = digits[1:]
    return digits


def _strip(value):
    return value.strip() if isinstance(value, str) else value


Email = Annotated[EmailStr, AfterValidator(_normalize_email)]
# Supabase email OTPs are 6 digits by default; projects can configure up to 10.
OtpCode = Annotated[str, BeforeValidator(_strip), Field(pattern=r"^\d{6,10}$")]
Mobile = Annotated[str, BeforeValidator(_normalize_mobile), Field(pattern=r"^\d{10}$")]
Text = Annotated[str, BeforeValidator(_strip), Field(min_length=1, max_length=100)]


# ---------------------------------------------------------------------------
# Request models
# ---------------------------------------------------------------------------


class RegisterRequest(BaseModel):
    full_name: Text
    mobile_number: Mobile
    email: Email
    district: Text
    state: Text
    # Supabase (bcrypt) rejects passwords longer than 72 bytes.
    password: str = Field(..., min_length=8, max_length=72)
    confirm_password: str

    @field_validator("confirm_password")
    @classmethod
    def passwords_match(cls, v: str, info) -> str:
        values = info.data
        if "password" in values and v != values["password"]:
            raise ValueError("passwords do not match")
        return v


class EmailRequest(BaseModel):
    email: Email


class VerifyOTPRequest(BaseModel):
    email: Email
    otp: OtpCode


class RefreshTokenRequest(BaseModel):
    refresh_token: str = Field(..., min_length=1)


class UpdateProfileRequest(BaseModel):
    """Fields a student may change. Email is the login identity and is not editable here."""

    full_name: Optional[Text] = None
    mobile_number: Optional[Mobile] = None
    district: Optional[Text] = None
    state: Optional[Text] = None


# Names kept for backwards compatibility with existing imports/tests.
SendLoginOTPRequest = EmailRequest
VerifyLoginOTPRequest = VerifyOTPRequest


# ---------------------------------------------------------------------------
# Security dependency
# ---------------------------------------------------------------------------


def get_user_token(authorization: Optional[str] = Header(None)) -> tuple[str, str]:
    """Validate the Bearer token with Supabase Auth; return (user_id, token)."""
    if not authorization:
        raise HTTPException(status_code=401, detail="Missing authorization header")
    scheme, _, token = authorization.partition(" ")
    token = token.strip()
    if scheme.lower() != "bearer" or not token:
        raise HTTPException(status_code=401, detail="Invalid authorization header format")

    try:
        user_response = get_supabase().auth.get_user(token)
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid or expired token")
    if not user_response or not user_response.user:
        raise HTTPException(status_code=401, detail="Invalid or expired token")
    return str(user_response.user.id), token


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


class OtpSendError(Exception):
    """Supabase could not send the email code (SMTP, unknown user, ...)."""


def _send_email_otp(email: str) -> None:
    """Ask Supabase to email a one-time code. Never creates a new Auth user.

    Raises HTTP 429 when Supabase's own resend cooldown is hit (it allows one
    email per address roughly every 60 seconds), OtpSendError otherwise.
    """
    try:
        get_supabase().auth.sign_in_with_otp(
            {"email": email, "options": {"should_create_user": False}}
        )
    except Exception as e:
        msg = str(e).lower()
        if "rate limit" in msg or ("after" in msg and "second" in msg):
            raise HTTPException(
                status_code=429,
                detail="A code was sent recently. Please wait a minute before requesting another.",
            )
        logger.error("OTP email could not be sent: %s", e)
        raise OtpSendError(str(e)) from e


def _verify_email_otp(email: str, otp: str):
    """Verify the code with Supabase. Returns the auth response or None."""
    try:
        response = get_supabase().auth.verify_otp(
            # type "email" accepts both the signup-confirmation code (first
            # login of an unconfirmed user) and the normal sign-in code.
            {"email": email, "token": otp, "type": "email"}
        )
    except Exception as e:
        logger.info("OTP verification rejected: %s", e)
        return None
    if not response or not response.session or not response.user:
        return None
    return response


def _session_payload(session) -> dict:
    return {
        "access_token": session.access_token,
        "refresh_token": session.refresh_token,
        "expires_in": session.expires_in,
    }


def _public_profile(row: dict) -> dict:
    keys = ("id", "full_name", "email", "mobile_number", "district", "state")
    return {k: row.get(k) for k in keys}


def _auth_success(message: str, auth_response, profile: dict) -> dict:
    return {
        "success": True,
        "message": message,
        "profile_complete": True,
        "session": _session_payload(auth_response.session),
        "profile": _public_profile(profile),
        "user": {"id": str(auth_response.user.id), "email": auth_response.user.email},
    }


def _parse_ts(value) -> datetime:
    if isinstance(value, str):
        value = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value


def _is_expired(pending_row: dict) -> bool:
    return datetime.now(timezone.utc) > _parse_ts(pending_row["expires_at"])


def _get_pending(admin, email: str) -> Optional[dict]:
    res = admin.table("pending_registrations").select("*").eq("email", email).execute()
    return res.data[0] if res.data else None


def _delete_pending(admin, email: str) -> None:
    # Only ever deletes the pending_registrations row; never touches auth.users.
    admin.table("pending_registrations").delete().eq("email", email).execute()


def _get_profile_by(admin, column: str, value: str) -> Optional[dict]:
    res = admin.table("student_profiles").select("*").eq(column, value).execute()
    return res.data[0] if res.data else None


def _extract_users(result) -> list:
    """Normalise ``admin.list_users()`` output (list or object with .data)."""
    if result is None:
        return []
    data = getattr(result, "data", None)
    if data is not None:
        return list(data)
    if isinstance(result, (list, tuple)):
        return list(result)
    return []


def _resolve_auth_id_by_email(admin_supabase, email: str) -> Optional[str]:
    """Find an existing Auth user's id by email (paginated). Read-only."""
    page, page_size, safety_cap = 1, 500, 50
    while page <= safety_cap:
        try:
            result = admin_supabase.auth.admin.list_users(page=page, per_page=page_size)
        except TypeError:
            result = admin_supabase.auth.admin.list_users()
        users = _extract_users(result)
        for user in users:
            user_email = getattr(user, "email", None)
            if isinstance(user_email, str) and user_email.lower() == email:
                user_id = getattr(user, "id", None)
                return str(user_id) if user_id else None
        if len(users) < page_size:
            break
        page += 1
    return None


def _finalize_registration(admin, auth_id: str, email: str, reg: dict) -> dict:
    """Create the student profile from a pending registration (idempotent).

    A completion_records intent is written first so that, if the profile write
    fails after the OTP was already consumed, a retry can resume.
    """
    profile_data = {
        "id": auth_id,
        "full_name": reg["full_name"],
        "email": email,
        "mobile_number": reg["mobile_number"],
        "district": reg["district"],
        "state": reg["state"],
    }

    try:
        admin.table("completion_records").upsert(
            {"id": auth_id, "email": email, "profile_data": profile_data, "status": "pending"},
            on_conflict="id",
        ).execute()
    except Exception:
        logger.warning("Failed to write completion intent for user %s", auth_id)

    try:
        admin.table("student_profiles").upsert(profile_data, on_conflict="id").execute()
    except Exception as e:
        logger.error("Profile creation failed for user %s: %s", auth_id, e)
        raise HTTPException(
            status_code=500,
            detail="Profile creation failed. Please resend the OTP and retry.",
        )

    try:
        admin.table("completion_records").update({"status": "completed"}).eq("id", auth_id).execute()
    except Exception:
        logger.warning("Failed to mark completion complete for user %s", auth_id)

    try:
        _delete_pending(admin, email)
    except Exception:
        logger.warning("Failed to delete pending registration for user %s", auth_id)

    return profile_data


# ===========================================================================
# 1. Registration
# ===========================================================================


@router.post("/register")
def register(data: RegisterRequest):
    _check_rate_limit("register", data.email)
    admin = get_admin_supabase()

    if _get_profile_by(admin, "email", data.email):
        raise HTTPException(status_code=400, detail="Email already registered. Please login.")

    if _get_profile_by(admin, "mobile_number", data.mobile_number):
        raise HTTPException(status_code=400, detail="Mobile number already registered")

    # A mobile number held by someone else's *unfinished* registration blocks
    # this one, unless that registration has expired: then it is cleared, so an
    # abandoned signup cannot lock a mobile number forever.
    pending_mobile = (
        admin.table("pending_registrations")
        .select("email, expires_at")
        .eq("mobile_number", data.mobile_number)
        .execute()
    )
    for row in pending_mobile.data or []:
        if row["email"] == data.email:
            continue
        if _is_expired(row):
            _delete_pending(admin, row["email"])
        else:
            raise HTTPException(
                status_code=400, detail="Mobile number is pending registration with another email"
            )

    # Create the Auth user unconfirmed. If it already exists (an earlier,
    # unfinished attempt), reuse it and do NOT overwrite its password: nobody
    # has proven they own this email yet.
    try:
        created = admin.auth.admin.create_user(
            {"email": data.email, "password": data.password, "email_confirm": False}
        )
        auth_id = str(created.user.id)
    except Exception as e:
        error_msg = str(e).lower()
        if "already registered" in error_msg or "already exists" in error_msg:
            auth_id = _resolve_auth_id_by_email(admin, data.email)
            if not auth_id:
                raise HTTPException(status_code=500, detail="Registration failed")
        else:
            logger.error("Failed to create auth user: %s", e)
            raise HTTPException(status_code=500, detail="Registration failed")

    expires_at = (datetime.now(timezone.utc) + PENDING_TTL).isoformat()
    try:
        admin.table("pending_registrations").upsert(
            {
                "email": data.email,
                "full_name": data.full_name,
                "mobile_number": data.mobile_number,
                "district": data.district,
                "state": data.state,
                "auth_id": auth_id,
                "expires_at": expires_at,
            },
            on_conflict="email",
        ).execute()
    except Exception as e:
        logger.error("Failed to upsert pending registration: %s", e)
        raise HTTPException(status_code=500, detail="Failed to initiate registration")

    try:
        _send_email_otp(data.email)
    except HTTPException:
        # Supabase cooldown: a code from a moment ago is still valid, so keep
        # the pending row (deleting it would break that code).
        raise
    except OtpSendError:
        try:
            _delete_pending(admin, data.email)
        except Exception:
            pass
        raise HTTPException(status_code=500, detail="Failed to send verification email")

    return {"success": True, "message": "Verification code sent to email"}


@router.post("/resend-otp")
def resend_otp(data: EmailRequest):
    _check_rate_limit("send", data.email)
    admin = get_admin_supabase()

    pending = _get_pending(admin, data.email)
    if not pending and not _get_profile_by(admin, "email", data.email):
        raise HTTPException(status_code=404, detail="No account found for this email. Please register.")

    try:
        _send_email_otp(data.email)
    except OtpSendError:
        raise HTTPException(status_code=500, detail="Failed to resend verification code")

    # Only extend the registration window after the email actually went out.
    if pending:
        new_expires_at = (datetime.now(timezone.utc) + PENDING_TTL).isoformat()
        admin.table("pending_registrations").update({"expires_at": new_expires_at}).eq(
            "email", data.email
        ).execute()

    return {"success": True, "message": "Verification code resent successfully"}


@router.post("/verify-otp")
def verify_otp(data: VerifyOTPRequest):
    _check_rate_limit("verify", data.email)
    admin = get_admin_supabase()

    reg = _get_pending(admin, data.email)

    if reg is None:
        # Retry / double-tap case: registration already finished.
        existing = _get_profile_by(admin, "email", data.email)
        if not existing:
            raise HTTPException(status_code=400, detail="No pending registration found for this email")
        response = _verify_email_otp(data.email, data.otp)
        if response is None:
            raise HTTPException(status_code=400, detail="Registration already completed. Please login.")
        return _auth_success("Registration complete", response, existing)

    if _is_expired(reg):
        _delete_pending(admin, data.email)
        raise HTTPException(status_code=400, detail="Registration session expired. Please register again.")

    response = _verify_email_otp(data.email, data.otp)
    if response is None:
        raise HTTPException(status_code=401, detail="Invalid or expired OTP")

    auth_id = str(response.user.id)
    if reg.get("auth_id") and str(reg["auth_id"]) != auth_id:
        logger.warning("Pending auth_id differs from verified user id for a registration")

    profile = _finalize_registration(admin, auth_id, data.email, reg)
    return _auth_success("Registration complete", response, profile)


# ===========================================================================
# 2. Login
# ===========================================================================


@router.post("/send-login-otp")
def send_login_otp(data: EmailRequest):
    _check_rate_limit("send", data.email)
    admin = get_admin_supabase()

    if not _get_profile_by(admin, "email", data.email) and not _get_pending(admin, data.email):
        raise HTTPException(status_code=404, detail="No account found for this email. Please register.")

    try:
        _send_email_otp(data.email)
    except OtpSendError:
        raise HTTPException(status_code=400, detail="Unable to send login OTP. Please try again.")
    return {"success": True, "message": "Login OTP sent to email"}


@router.post("/verify-login-otp")
def verify_login_otp(data: VerifyOTPRequest):
    _check_rate_limit("verify", data.email)

    response = _verify_email_otp(data.email, data.otp)
    if response is None:
        raise HTTPException(status_code=401, detail="Invalid or expired login OTP")

    admin = get_admin_supabase()
    user_id = str(response.user.id)
    profile = _get_profile_by(admin, "id", user_id)

    if profile is None:
        # The student started registering but logged in instead of finishing:
        # the login code proves email ownership, so complete the registration.
        reg = _get_pending(admin, data.email)
        if reg and not _is_expired(reg):
            profile = _finalize_registration(admin, user_id, data.email, reg)
        else:
            raise HTTPException(
                status_code=403, detail="Registration not completed. Please register again."
            )

    return _auth_success("Login successful", response, profile)


# ===========================================================================
# 3. Session & profile
# ===========================================================================


@router.post("/refresh-token")
def refresh_token(data: RefreshTokenRequest):
    """Exchange a refresh token for a new session (access tokens last ~1 hour)."""
    try:
        response = get_supabase().auth.refresh_session(data.refresh_token)
    except Exception:
        raise HTTPException(status_code=401, detail="Session expired. Please login again.")
    if not response or not response.session:
        raise HTTPException(status_code=401, detail="Session expired. Please login again.")
    return {"success": True, "session": _session_payload(response.session)}


@router.get("/profile")
def get_profile(auth_data: tuple[str, str] = Depends(get_user_token)):
    """Return the caller's profile. The user's own token is forwarded to
    PostgREST so Row Level Security (auth.uid() = id) is enforced."""
    user_id, token = auth_data
    try:
        supabase = get_supabase()
        supabase.postgrest.auth(token)
        result = supabase.table("student_profiles").select("*").eq("id", user_id).limit(1).execute()
    except Exception as e:
        logger.error("Profile read failed: %s", e)
        raise HTTPException(status_code=500, detail="Failed to retrieve profile")

    if not result.data:
        raise HTTPException(status_code=404, detail="Profile not found")
    return {"success": True, "profile": result.data[0]}


@router.patch("/profile")
def update_profile(
    data: UpdateProfileRequest, auth_data: tuple[str, str] = Depends(get_user_token)
):
    """Update the caller's own profile. Runs with the user's token, so RLS
    ("Users can update own profile") guarantees only their own row changes."""
    user_id, token = auth_data
    changes = data.model_dump(exclude_none=True)
    if not changes:
        raise HTTPException(status_code=400, detail="Nothing to update")

    if "mobile_number" in changes:
        admin = get_admin_supabase()
        owner = _get_profile_by(admin, "mobile_number", changes["mobile_number"])
        if owner and str(owner["id"]) != user_id:
            raise HTTPException(status_code=400, detail="Mobile number already registered")
        pending = (
            admin.table("pending_registrations")
            .select("email, expires_at")
            .eq("mobile_number", changes["mobile_number"])
            .execute()
        )
        if any(not _is_expired(row) for row in pending.data or []):
            raise HTTPException(
                status_code=400, detail="Mobile number is pending registration with another email"
            )

    changes["updated_at"] = datetime.now(timezone.utc).isoformat()
    try:
        supabase = get_supabase()
        supabase.postgrest.auth(token)
        result = supabase.table("student_profiles").update(changes).eq("id", user_id).execute()
    except Exception as e:
        if "23505" in str(e) or "duplicate key" in str(e).lower():
            raise HTTPException(status_code=400, detail="Mobile number already registered")
        logger.error("Profile update failed: %s", e)
        raise HTTPException(status_code=500, detail="Failed to update profile")

    if not result.data:
        raise HTTPException(status_code=404, detail="Profile not found")
    return {"success": True, "message": "Profile updated", "profile": result.data[0]}


@router.post("/logout")
def logout(auth_data: tuple[str, str] = Depends(get_user_token)):
    """Revoke this device's session on the server, so its refresh token stops working."""
    _, token = auth_data
    try:
        get_admin_supabase().auth.admin.sign_out(token, "local")
    except Exception as e:
        # The app clears its stored session anyway; the access token expires within the hour.
        logger.warning("Server-side sign out failed: %s", e)
    return {"success": True, "message": "Logged out"}
