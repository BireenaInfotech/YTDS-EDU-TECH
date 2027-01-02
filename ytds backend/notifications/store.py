"""Builds the notification list of one student.

Nothing is stored per student. The list is put together from three places each
time the app asks:
  1. announcements       - written by the team in Supabase
  2. published materials - read from the Admin Panel
  3. support replies     - only this student's own
The app remembers on the phone which ones were already seen.
"""

import logging
import time
from typing import Any, Dict, List, Literal, Optional

import httpx
from fastapi import HTTPException
from postgrest.exceptions import APIError
from pydantic import BaseModel

from support.store import to_ms

logger = logging.getLogger(__name__)

MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000  # 30 days
LIST_LIMIT = 50


class Notification(BaseModel):
    id: str
    kind: Literal["announcement", "material", "reply"]
    title: str
    body: str = ""
    # Only for "material": the category the app opens.
    category: Optional[str] = None
    created_ms: int


def _new_client() -> httpx.Client:
    """HTTP client for the Admin Panel (tests replace this with a mock transport)."""
    return httpx.Client(timeout=5.0, follow_redirects=False)


class NotificationService:
    """Business rules. Subclasses provide storage."""

    # --- storage interface -------------------------------------------------

    def _announcements(self) -> List[Dict[str, Any]]:
        """Published announcements, newest first."""
    def _replies(self, user_id: str) -> List[Dict[str, Any]]:
        """The student's answered support messages, latest reply first."""

    # --- student endpoint --------------------------------------------------

    def list_for(self, user_id: str, admin_url: str) -> List[Notification]:
        try:
            items = [self._from_announcement(row) for row in self._announcements()]
            items += [self._from_reply(row) for row in self._replies(user_id)]
        except APIError as exc:
            logger.error("Could not read notifications (was support_notifications_setup.sql run?): %s", exc.message)
            raise HTTPException(503, "Notifications are not available right now. Please try again later.") from exc
        items += self._from_materials(admin_url)

        oldest = int(time.time() * 1000) - MAX_AGE_MS
        recent = [item for item in items if item.created_ms >= oldest]
        return sorted(recent, key=lambda item: item.created_ms, reverse=True)[:LIST_LIMIT]

    # --- the three sources -------------------------------------------------

    @staticmethod
    def _from_announcement(row: Dict[str, Any]) -> Notification:
        return Notification(id=f"announcement-{row['id']}", kind="announcement", title=row["title"],
                            body=row.get("body") or "", created_ms=to_ms(row["created_at"]))

    @staticmethod
    def _from_reply(row: Dict[str, Any]) -> Notification:
        return Notification(id=f"reply-{row['id']}", kind="reply", title=row["subject"],
                            body=row["reply"], created_ms=to_ms(row["replied_at"]))

    @staticmethod
    def _from_materials(admin_url: str) -> List[Notification]:
        """New files. If the Admin Panel is off, the other notifications still arrive."""
        if not admin_url:
            return []
        try:
            with _new_client() as http:
                response = http.get(f"{admin_url.rstrip('/')}/api/materials")
                response.raise_for_status()
                materials = response.json()
        except (httpx.HTTPError, ValueError) as exc:
            logger.warning("Could not read materials for notifications: %s", exc)
            return []
        return [
            Notification(id=f"material-{m['id']}", kind="material", title=str(m["title"]).strip()[:200],
                         category=str(m["category"]), created_ms=m["updated"])
            for m in (materials if isinstance(materials, list) else [])
            if isinstance(m, dict) and m.get("published") and m.get("id") and m.get("title")
            and m.get("category") and isinstance(m.get("updated"), int)
        ]


class SupabaseNotificationStore(NotificationService):
    def __init__(self, client=None) -> None:
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    def _announcements(self):
        return (self.db.table("announcements").select("id, title, body, created_at")
                .eq("published", True).order("created_at", desc=True).limit(LIST_LIMIT).execute().data or [])

    def _replies(self, user_id):
        return (self.db.table("support_messages").select("id, subject, reply, replied_at")
                .eq("user_id", user_id).not_.is_("replied_at", "null")
                .order("replied_at", desc=True).limit(LIST_LIMIT).execute().data or [])


class InMemoryNotificationStore(NotificationService):
    """Storage for tests."""

    def __init__(self) -> None:
        self.announcements: List[Dict[str, Any]] = []
        self.replies: Dict[str, List[Dict[str, Any]]] = {}

    def _announcements(self):
        return self.announcements

    def _replies(self, user_id):
        return self.replies.get(user_id, [])
