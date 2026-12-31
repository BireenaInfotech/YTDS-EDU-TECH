"""Help & Support API, mounted by app.main under /api/support.

Every endpoint needs the student's Bearer token from /auth. The student is
always taken from that token; the app never sends a user id.
"""

from functools import lru_cache
from typing import Annotated, List

from fastapi import APIRouter, Depends, HTTPException

from app.rate_limiting import InMemoryRateLimiter
from exam_test.routes import get_student_id

from .store import SupabaseSupportStore, SupportMessage, SupportMessageIn, SupportService

router = APIRouter(prefix="/api/support", tags=["Help & Support"])

StudentId = Annotated[str, Depends(get_student_id)]

# At most 5 messages per student per hour.
_message_limiter = InMemoryRateLimiter(window_seconds=3600, max_attempts=5)


@lru_cache(maxsize=1)
def get_support_store() -> SupportService:
    return SupabaseSupportStore()


Store = Annotated[SupportService, Depends(get_support_store)]


@router.post("/messages", response_model=SupportMessage, status_code=201)
def send_message(data: SupportMessageIn, student_id: StudentId, store: Store):
    """Send a message to the team."""
    try:
        _message_limiter.check(f"support:{student_id}")
    except RuntimeError:
        raise HTTPException(429, "You have sent several messages. Please wait an hour and try again.")
    return store.send(student_id, data)


@router.get("/messages", response_model=List[SupportMessage])
def my_messages(student_id: StudentId, store: Store):
    """This student's messages with the replies, newest first."""
    return store.my_messages(student_id)
