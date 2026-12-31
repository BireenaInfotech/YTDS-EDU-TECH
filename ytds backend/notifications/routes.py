"""Notifications API, mounted by app.main under /api/notifications.

Needs the student's Bearer token from /auth: support replies are private.
"""

import os
from functools import lru_cache
from typing import Annotated, List

from fastapi import APIRouter, Depends

from exam_test.routes import get_student_id

from .store import Notification, NotificationService, SupabaseNotificationStore

router = APIRouter(prefix="/api/notifications", tags=["Notifications"])


@lru_cache(maxsize=1)
def get_notification_store() -> NotificationService:
    return SupabaseNotificationStore()


@router.get("", response_model=List[Notification])
def my_notifications(
    student_id: Annotated[str, Depends(get_student_id)],
    store: Annotated[NotificationService, Depends(get_notification_store)],
):
    """The last 30 days, newest first (max 50)."""
    return store.list_for(student_id, os.environ.get("ADMIN_API_URL", "").strip())
