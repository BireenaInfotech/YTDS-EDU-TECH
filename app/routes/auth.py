
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, EmailStr, Field

from app.supabase_client import get_supabase

router = APIRouter()


# Request models
class SendOTPRequest(BaseModel):
    email: EmailStr


class VerifyOTPRequest(BaseModel):
    email: EmailStr
    otp: str = Field(
        min_length=6,
        max_length=6,
        pattern=r"^[0-9]{6}$"
    )


# Send OTP
@router.post("/send-otp")
def send_otp(data: SendOTPRequest):
    try:
        supabase = get_supabase()

        response = supabase.auth.sign_in_with_otp({
            "email": str(data.email),
            "options": {
                "should_create_user": True
            }
        })

        return {
            "success": True,
            "message": "OTP request processed successfully"
        }

    except Exception as exc:
        print("SUPABASE OTP ERROR:", repr(exc))
        raise HTTPException(
            status_code=400,
            detail="Unable to send OTP. Check backend logs."
        )

# Verify OTP
@router.post("/verify-otp")
def verify_otp(data: VerifyOTPRequest):

    try:
        supabase = get_supabase()

        response = supabase.auth.verify_otp({
            "email": str(data.email),
            "token": data.otp,
            "type": "email"
        })

        if not response.session or not response.user:
            raise HTTPException(
                status_code=401,
                detail="OTP verification failed"
            )

        return {
            "success": True,
            "message": "Login successful",
            "user": {
                "id": str(response.user.id),
                "email": response.user.email
            },
            "session": {
                "access_token": response.session.access_token,
                "refresh_token": response.session.refresh_token,
                "expires_in": response.session.expires_in
            }
        }

    except HTTPException:
        raise

    except Exception:
        raise HTTPException(
            status_code=401,
            detail="Invalid or expired OTP"
        )
