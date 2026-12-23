import logging
import threading
import time
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from typing import Optional

from fastapi import APIRouter, HTTPException, Depends, Header
from pydantic import BaseModel, EmailStr, Field, field_validator

from app.supabase_client import get_supabase, get_admin_supabase
from app.rate_limiting import get_rate_limiter, InMemoryRateLimiter

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

router = APIRouter()

# --- Rate Limiting ---
#
# Pluggable: the default is the in-memory sliding-window limiter (fine for
# single-worker dev / offline tests). For production multi-worker deploys, swap
# in a Redis-backed limiter via ``app.rate_limiting.set_rate_limiter(...)``
# (see app/rate_limiting.py and BACKEND_DOCs.md "Known Limitations").
#
# The limiter is resolved on every call (not cached at import time) so that
# ``set_rate_limiter`` actually takes effect for the endpoints.


def _get_rate_limiter():
    return get_rate_limiter()


# Backward-compatible module-level aliases used by the offline test suite's
# isolation fixture. These refer to the default in-memory limiter's internals
# so existing tests keep working while endpoints use the pluggable limiter.
_default_limiter = get_rate_limiter()
if isinstance(_default_limiter, InMemoryRateLimiter):
    _rate_limit_records = _default_limiter._records
    _rate_limit_lock = _default_limiter._lock
else:
    _rate_limit_records = None  # type: ignore[assignment]
    _rate_limit_lock = None  # type: ignore[assignment]


def _check_rate_limit(email: str) -> None:
    """Raise HTTPException 429 if the email is rate limited."""
    try:
        _get_rate_limiter().check(email)
    except RuntimeError as exc:
        raise HTTPException(status_code=429, detail=str(exc))


# --- Security Dependency ---
def get_user_token(authorization: str = Header(...)) -> tuple[str, str]:
    """
    Extracts and validates the Bearer token, returning (user_id, token).
    Validates the JWT against Supabase Auth so RLS can be enforced via PostgREST.
    """
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Invalid authorization header format")

    token = authorization.split(" ", 1)[1]
    try:
        supabase = get_supabase()
        user_response = supabase.auth.get_user(token)
        if not user_response or not user_response.user:
            raise HTTPException(status_code=401, detail="Invalid or expired token")
        return str(user_response.user.id), token
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=401, detail="Authentication failed")


# --- Auth-user helpers ---
def _extract_users(result) -> list:
    """Normalise the result of ``admin.list_users()`` into a list of user objects.

    The supabase client may return a plain list of user objects, or an object
    exposing ``.data``. Handle both defensively.
    """
    if result is None:
        return []
    data = getattr(result, "data", None)
    if data is not None:
        return list(data)
    if isinstance(result, (list, tuple)):
        return list(result)
    return []


def _resolve_auth_id_by_email(admin_supabase, email: str) -> Optional[str]:
    """
    Resolve an existing Auth user's id by email, paginating through
    ``admin.list_users()`` so no account is missed in large projects.

    Never overwrites a password: this only reads the id. The caller must not
    call ``admin.update_user_by_id`` with a password based on this result.
    """
    page = 1
    page_size = 500
    safety_cap = 50
    while page <= safety_cap:
        try:
            result = admin_supabase.auth.admin.list_users(page=page, per_page=page_size)
        except TypeError:
            # Older client versions don't accept pagination params.
            result = admin_supabase.auth.admin.list_users()
        users = _extract_users(result)
        for user in users:
            if getattr(user, "email", None) == email:
                return str(getattr(user, "id", None)) if getattr(user, "id", None) else None
        if len(users) < page_size:
            break
        page += 1
    return None


# --- Request Models ---
class RegisterRequest(BaseModel):
    full_name: str = Field(..., min_length=1)
    mobile_number: str = Field(..., min_length=10)
    email: EmailStr
    district: str = Field(..., min_length=1)
    state: str = Field(..., min_length=1)
    password: str = Field(..., min_length=8)
    confirm_password: str

    @field_validator("confirm_password")
    @classmethod
    def passwords_match(cls, v: str, info) -> str:
        values = info.data
        if "password" in values and v != values["password"]:
            raise ValueError("passwords do not match")
        return v


class VerifyOTPRequest(BaseModel):
    email: EmailStr
    otp: str = Field(..., min_length=6, max_length=6)


class SendLoginOTPRequest(BaseModel):
    email: EmailStr


class VerifyLoginOTPRequest(BaseModel):
    email: EmailStr
    otp: str = Field(..., min_length=6, max_length=6)


# ===========================================================================
# 1. Registration Flow (Email OTP only — mobile is profile info, never an OTP target)
# ===========================================================================

@router.post("/register")
def register(data: RegisterRequest):
    # Rate limiting per email
    _check_rate_limit(data.email)

    admin_supabase = get_admin_supabase()

    # 1. Check if already fully registered (has a profile)
    existing_profile = (
        admin_supabase.table("student_profiles").select("id").eq("email", data.email).execute()
    )
    if existing_profile.data:
        raise HTTPException(status_code=400, detail="Email already registered. Please login.")

    # 2. Check mobile uniqueness in student_profiles
    existing_mobile = (
        admin_supabase.table("student_profiles")
        .select("id")
        .eq("mobile_number", data.mobile_number)
        .execute()
    )
    if existing_mobile.data:
        raise HTTPException(status_code=400, detail="Mobile number already registered")

    # 3. Check mobile uniqueness in pending_registrations (for a DIFFERENT email)
    existing_pending_mobile = (
        admin_supabase.table("pending_registrations")
        .select("email")
        .eq("mobile_number", data.mobile_number)
        .execute()
    )
    if existing_pending_mobile.data and existing_pending_mobile.data[0]["email"] != data.email:
        raise HTTPException(
            status_code=400, detail="Mobile number is pending registration with another email"
        )

    # 4. Create auth user (unconfirmed, email OTP only).
    #    If the user already exists in Auth, do NOT overwrite their password —
    #    that would allow account takeover without proving email ownership.
    auth_id: Optional[str] = None
    try:
        auth_user_res = admin_supabase.auth.admin.create_user(
            {
                "email": data.email,
                "password": data.password,
                "email_confirm": False,
            }
        )
        auth_id = str(auth_user_res.user.id)
    except Exception as e:
        error_msg = str(e).lower()
        if "already registered" in error_msg or "already exists" in error_msg:
            # User already exists in Auth. Resolve their id by paginating
            # list_users. Never call update_user_by_id with a password here.
            auth_id = _resolve_auth_id_by_email(admin_supabase, data.email)
            if not auth_id:
                raise HTTPException(status_code=500, detail="Registration failed")
        else:
            logger.error(f"Failed to create auth user: {e}")
            raise HTTPException(status_code=500, detail="Registration failed")

    # 5. Store/Update pending registration with 1-hour expiry
    expires_at = (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()
    try:
        admin_supabase.table("pending_registrations").upsert(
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
        logger.error(f"Failed to upsert pending registration: {e}")
        raise HTTPException(status_code=500, detail="Failed to initiate registration")

    # 6. Send confirmation OTP — FAIL LOUD. Never silently swallow delivery failure.
    try:
        supabase = get_supabase()
        supabase.auth.sign_in_with_otp(
            {
                "email": str(data.email),
                "options": {"should_create_user": False},
            }
        )
    except Exception as e:
        logger.error(f"OTP delivery failed for {data.email}: {e}")
        # Clean up pending registration since OTP couldn't be sent
        try:
            admin_supabase.table("pending_registrations").delete().eq("email", data.email).execute()
        except Exception:
            pass
        raise HTTPException(status_code=500, detail="Failed to send verification email")

    return {"success": True, "message": "Verification code sent to email"}


@router.post("/resend-otp")
def resend_otp(data: SendLoginOTPRequest):
    _check_rate_limit(data.email)

    admin_supabase = get_admin_supabase()

    # Check if it's a pending registration (registration resend)
    reg_res = (
        admin_supabase.table("pending_registrations")
        .select("*")
        .eq("email", data.email)
        .execute()
    )
    is_pending_registration = bool(reg_res.data)

    # Send OTP FIRST — only extend expiry on success
    try:
        supabase = get_supabase()
        supabase.auth.sign_in_with_otp(
            {
                "email": str(data.email),
                "options": {"should_create_user": False},
            }
        )
    except Exception as e:
        logger.error(f"Resend OTP failed for {data.email}: {e}")
        raise HTTPException(status_code=500, detail="Failed to resend verification code")

    # Only extend expiry after the OTP send succeeded
    if is_pending_registration:
        new_expires_at = (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()
        admin_supabase.table("pending_registrations").update(
            {"expires_at": new_expires_at}
        ).eq("email", data.email).execute()

    return {"success": True, "message": "Verification code resent successfully"}


@router.post("/verify-otp")
def verify_otp(data: VerifyOTPRequest):
    _check_rate_limit(data.email)

    admin_supabase = get_admin_supabase()

    # 1. Fetch pending registration
    reg_res = (
        admin_supabase.table("pending_registrations")
        .select("*")
        .eq("email", data.email)
        .execute()
    )

    # If no pending registration, check if profile already exists (idempotency /
    # retry case) or if a previous verification left an incomplete completion.
    if not reg_res.data:
        existing_profile = (
            admin_supabase.table("student_profiles")
            .select("*")
            .eq("email", data.email)
            .execute()
        )
        if existing_profile.data:
            # Profile already created — try OTP verification to issue a session
            try:
                supabase = get_supabase()
                response = supabase.auth.verify_otp(
                    {
                        "email": data.email,
                        "token": data.otp,
                        "type": "email",
                    }
                )
                if response.session and response.user:
                    return {
                        "success": True,
                        "profile_complete": True,
                        "session": {
                            "access_token": response.session.access_token,
                            "refresh_token": response.session.refresh_token,
                            "expires_in": response.session.expires_in,
                        },
                        "profile": {
                            "id": existing_profile.data[0]["id"],
                            "full_name": existing_profile.data[0]["full_name"],
                            "email": data.email,
                        },
                    }
            except Exception:
                pass
            raise HTTPException(
                status_code=400, detail="Registration already completed. Please login."
            )

        raise HTTPException(
            status_code=400, detail="No pending registration found for this email"
        )

    reg = reg_res.data[0]

    # 2. Enforce strict 1-hour expiry
    expires_at_raw = reg["expires_at"]
    if isinstance(expires_at_raw, str):
        expires_at = datetime.fromisoformat(expires_at_raw.replace("Z", "+00:00"))
    else:
        expires_at = expires_at_raw
    if expires_at.tzinfo is None:
        expires_at = expires_at.replace(tzinfo=timezone.utc)

    if datetime.now(timezone.utc) > expires_at:
        # Safe cleanup: deletes ONLY the pending_registrations row for this
        # email. It never touches auth.users, so an active or unrelated Auth
        # user is never removed.
        admin_supabase.table("pending_registrations").delete().eq("email", data.email).execute()
        raise HTTPException(
            status_code=400, detail="Registration session expired. Please register again."
        )

    # 3. Verify OTP via Supabase Auth (type=email — email OTP only)
    try:
        supabase = get_supabase()
        response = supabase.auth.verify_otp(
            {
                "email": data.email,
                "token": data.otp,
                "type": "email",
            }
        )

        if not response.session or not response.user:
            raise HTTPException(status_code=401, detail="Invalid or expired OTP")

        auth_id = str(response.user.id)

        # 4. Durable retry-safe completion.
        #    Record a completion intent BEFORE mutating the profile, so that if
        #    the profile upsert fails (OTP already consumed) a later retry can
        #    resume profile creation instead of being stuck.
        profile_data = {
            "id": auth_id,
            "full_name": reg["full_name"],
            "email": data.email,
            "mobile_number": reg["mobile_number"],
            "district": reg["district"],
            "state": reg["state"],
        }

        try:
            admin_supabase.table("completion_records").upsert(
                {
                    "id": auth_id,
                    "email": data.email,
                    "profile_data": profile_data,
                    "status": "pending",
                },
                on_conflict="id",
            ).execute()
        except Exception:
            # The completion record is a recovery aid, not a hard requirement;
            # profile creation is attempted below regardless.
            logger.warning("Failed to write completion intent for user %s", auth_id)

        # 5. Retry-safe profile creation (idempotent upsert on auth id).
        try:
            admin_supabase.table("student_profiles").upsert(
                profile_data, on_conflict="id"
            ).execute()
        except Exception as e:
            logger.error(f"Profile creation failed for user {auth_id}: {e}")
            # completion_record stays "pending" — a subsequent verify-otp retry
            # (after resend) can resume profile creation idempotently.
            raise HTTPException(
                status_code=500,
                detail="Profile creation failed. Please resend the OTP and retry.",
            )

        # Mark the completion intent done.
        try:
            admin_supabase.table("completion_records").update(
                {"status": "completed"}
            ).eq("id", auth_id).execute()
        except Exception:
            logger.warning("Failed to mark completion complete for user %s", auth_id)

        # 6. Clean up pending registration ONLY after profile is created
        admin_supabase.table("pending_registrations").delete().eq("email", data.email).execute()

        return {
            "success": True,
            "profile_complete": True,
            "session": {
                "access_token": response.session.access_token,
                "refresh_token": response.session.refresh_token,
                "expires_in": response.session.expires_in,
            },
            "profile": {
                "id": auth_id,
                "full_name": reg["full_name"],
                "email": data.email,
            },
        }
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"OTP Verification Exception: {e}")
        raise HTTPException(status_code=401, detail="Verification failed or invalid OTP")


# ===========================================================================
# 2. Login Flow (Email OTP only)
# ===========================================================================

@router.post("/send-login-otp")
def send_login_otp(data: SendLoginOTPRequest):
    _check_rate_limit(data.email)

    try:
        supabase = get_supabase()
        supabase.auth.sign_in_with_otp(
            {
                "email": str(data.email),
                "options": {"should_create_user": False},
            }
        )
        return {"success": True, "message": "Login OTP sent to email"}
    except Exception:
        raise HTTPException(
            status_code=400, detail="Unable to send login OTP. Ensure account exists."
        )


@router.post("/verify-login-otp")
def verify_login_otp(data: VerifyLoginOTPRequest):
    _check_rate_limit(data.email)

    try:
        supabase = get_supabase()
        response = supabase.auth.verify_otp(
            {
                "email": str(data.email),
                "token": data.otp,
                "type": "email",
            }
        )

        if not response.session or not response.user:
            raise HTTPException(status_code=401, detail="Invalid login OTP")

        return {
            "success": True,
            "message": "Login successful",
            "user": {
                "id": str(response.user.id),
                "email": response.user.email,
            },
            "session": {
                "access_token": response.session.access_token,
                "refresh_token": response.session.refresh_token,
                "expires_in": response.session.expires_in,
            },
        }
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid or expired login OTP")


# ===========================================================================
# 3. Profile Management Endpoints (RLS Enforced via User Token)
# ===========================================================================

@router.get("/profile")
def get_profile(auth_data: tuple[str, str] = Depends(get_user_token)):
    """
    Retrieves the authenticated student's profile using their Bearer token
    so that PostgreSQL Row Level Security (RLS) is strictly enforced.
    """
    user_id, token = auth_data
    try:
        supabase = get_supabase()
        # Set the bearer token as the PostgREST Authorization header for RLS enforcement
        supabase.postgrest.auth(token)

        data = supabase.table("student_profiles").select("*").eq("id", user_id).single().execute()
        if not data.data:
            raise HTTPException(status_code=404, detail="Profile not found")
        return {"success": True, "profile": data.data}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=500, detail="Failed to retrieve profile")
