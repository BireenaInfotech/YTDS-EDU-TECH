"""Bring published Exam Test / Book Test files over from the Admin Panel.

Runs in the background while the server is up, every ADMIN_SYNC_SECONDS
(0 or unset = off). Unchanged files are skipped, so a run is normally one
small request to the Admin Panel.
"""

import logging
import os
import threading
from typing import Callable, Dict, Optional

from fastapi import HTTPException

logger = logging.getLogger(__name__)

MIN_SECONDS = 15


def _sync_jobs() -> Dict[str, Callable]:
    from book_test.routes import get_book_store
    from exam_test.routes import get_exam_store

    return {
        "Exam Test": lambda url: get_exam_store().sync_from_admin(url),
        "Book Test": lambda url: get_book_store().sync_from_admin(url),
    }


class AdminSync:
    def __init__(self, admin_url: str, seconds: int, jobs: Optional[Dict[str, Callable]] = None) -> None:
        self.admin_url = admin_url
        self.seconds = max(seconds, MIN_SECONDS)
        self._jobs = jobs
        self._stop = threading.Event()
        self._last_error: Dict[str, str] = {}

    def run_once(self) -> None:
        """Never raises: one failing job must not stop the other or the server."""
        for name, job in (self._jobs or _sync_jobs()).items():
            try:
                result = job(self.admin_url)
            except Exception as exc:
                message = str(exc.detail) if isinstance(exc, HTTPException) else repr(exc)
                # The Admin Panel may be off for hours: log a problem once.
                if self._last_error.get(name) != message:
                    logger.warning("%s sync from the Admin Panel failed: %s", name, message)
                self._last_error[name] = message
                continue
            if self._last_error.pop(name, None):
                logger.info("%s sync from the Admin Panel works again", name)
            logger.debug("%s sync: %s", name, result)

    def _loop(self) -> None:
        while not self._stop.is_set():
            self.run_once()
            self._stop.wait(self.seconds)

    def start(self) -> None:
        logger.info("Syncing with the Admin Panel every %s seconds", self.seconds)
        threading.Thread(target=self._loop, name="admin-sync", daemon=True).start()

    def stop(self) -> None:
        self._stop.set()


def from_env() -> Optional[AdminSync]:
    url = os.environ.get("ADMIN_API_URL", "").strip()
    try:
        seconds = int(os.environ.get("ADMIN_SYNC_SECONDS", "") or 0)
    except ValueError:
        logger.warning("ADMIN_SYNC_SECONDS is not a number: automatic sync is off")
        return None
    return AdminSync(url, seconds) if url and seconds > 0 else None
