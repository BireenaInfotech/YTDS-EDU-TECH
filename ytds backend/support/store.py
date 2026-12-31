"""Help & Support storage.

Flow:
  The student sends a subject and a message -> they are saved in
  support_messages -> the team writes "reply" in the Supabase Table Editor ->
  the student sees the reply in the app (and in Notifications).
"""

import logging
import uuid
from datetime import datetime, timezone
from typing import Annotated, Any, Dict, List, Optional

from fastapi import HTTPException
from postgrest.exceptions import APIError
from pydantic import BaseModel, StringConstraints

logger = logging.getLogger(__name__)

MESSAGE_LIMIT = 50


class SupportMessageIn(BaseModel):
    """What the app sends. Spaces around the text do not count."""

    subject: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=120)]
    message: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=2000)]


class SupportMessage(BaseModel):
    id: str
    subject: str
    message: str
    reply: Optional[str] = None
    # Milliseconds since 1970 (UTC), which every Android version can read.
    created_ms: int
    replied_ms: Optional[int] = None


def to_ms(value: Any) -> Optional[int]:
    """Database time -> milliseconds."""
    if not value:
        return None
    moment = value if isinstance(value, datetime) else datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    return int(moment.timestamp() * 1000)


class SupportService:
    """Business rules. Subclasses provide storage."""

    # --- storage interface -------------------------------------------------

    def _insert(self, user_id: str, subject: str, message: str) -> Dict[str, Any]:
        """Save a message and return its row."""
    def _messages(self, user_id: str) -> List[Dict[str, Any]]:
        """The student's messages, newest first."""

    # --- student endpoints -------------------------------------------------

    def send(self, user_id: str, data: SupportMessageIn) -> SupportMessage:
        try:
            return self._to_message(self._insert(user_id, data.subject, data.message))
        except APIError as exc:
            raise self._unavailable("save", exc) from exc

    def my_messages(self, user_id: str) -> List[SupportMessage]:
        try:
            return [self._to_message(row) for row in self._messages(user_id)]
        except APIError as exc:
            raise self._unavailable("read", exc) from exc

    # --- helpers -------------------------------------------------------------

    @staticmethod
    def _to_message(row: Dict[str, Any]) -> SupportMessage:
        return SupportMessage(
            id=str(row["id"]), subject=row["subject"], message=row["message"], reply=row.get("reply"),
            created_ms=to_ms(row["created_at"]), replied_ms=to_ms(row.get("replied_at")),
        )

    @staticmethod
    def _unavailable(action: str, exc: APIError) -> HTTPException:
        logger.error("Could not %s support messages (was support_notifications_setup.sql run?): %s", action, exc.message)
        return HTTPException(503, "Help & Support is not available right now. Please try again later.")


class SupabaseSupportStore(SupportService):
    def __init__(self, client=None) -> None:
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    def _insert(self, user_id, subject, message):
        row = {"user_id": user_id, "subject": subject, "message": message}
        return self.db.table("support_messages").insert(row).execute().data[0]

    def _messages(self, user_id):
        return (self.db.table("support_messages")
                .select("id, subject, message, reply, created_at, replied_at")
                .eq("user_id", user_id).order("created_at", desc=True).limit(MESSAGE_LIMIT).execute().data or [])


class InMemorySupportStore(SupportService):
    """Storage for tests."""

    def __init__(self) -> None:
        self.rows: List[Dict[str, Any]] = []

    def _insert(self, user_id, subject, message):
        row = {"id": str(uuid.uuid4()), "user_id": user_id, "subject": subject, "message": message,
               "reply": None, "created_at": datetime.now(timezone.utc), "replied_at": None}
        self.rows.insert(0, row)
        return row

    def _messages(self, user_id):
        return [row for row in self.rows if row["user_id"] == user_id][:MESSAGE_LIMIT]
