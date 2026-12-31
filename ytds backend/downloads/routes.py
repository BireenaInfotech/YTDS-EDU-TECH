"""Downloads API, mounted by app.main under /api/downloads.

Every endpoint needs the student's Bearer token from /auth. The student is
always taken from that token; the app never sends a user id.
"""

import os
from functools import lru_cache
from typing import Annotated, List, Literal, Optional

from fastapi import APIRouter, Depends, HTTPException, Path, Query
from fastapi.responses import StreamingResponse

from app.rate_limiting import InMemoryRateLimiter
from exam_test.routes import get_student_id

from .store import DOWNLOAD_CATEGORIES, DownloadItem, DownloadRecord, DownloadService, SupabaseDownloadStore

router = APIRouter(prefix="/api/downloads", tags=["Downloads"])

CategoryName = Literal[DOWNLOAD_CATEGORIES]
MaterialId = Annotated[str, Path(min_length=1, max_length=100, pattern=r"^[A-Za-z0-9_\-]+$")]
StudentId = Annotated[str, Depends(get_student_id)]

# At most 30 downloads per student per 10 minutes.
_download_limiter = InMemoryRateLimiter(window_seconds=600, max_attempts=30)


@lru_cache(maxsize=1)
def get_download_store() -> DownloadService:
    return SupabaseDownloadStore()


def get_admin_url() -> str:
    url = os.environ.get("ADMIN_API_URL", "").strip()
    if not url:
        raise HTTPException(503, "Downloads are not set up on the server yet.")
    return url


Store = Annotated[DownloadService, Depends(get_download_store)]
AdminUrl = Annotated[str, Depends(get_admin_url)]


@router.get("/materials", response_model=List[DownloadItem])
def list_downloadable_files(_student: StudentId, store: Store, admin_url: AdminUrl,
                            category: Optional[CategoryName] = Query(None)):
    """Files the student can download, of one category or of all."""
    return store.list_items(admin_url, category)


@router.get("/materials/{material_id}/file", response_class=StreamingResponse)
def download_file(material_id: MaterialId, student_id: StudentId, store: Store, admin_url: AdminUrl):
    """The file itself. It is added to My Downloads once it was sent completely."""
    try:
        _download_limiter.check(f"download:{student_id}")
    except RuntimeError:
        raise HTTPException(429, "Too many downloads. Please wait a few minutes and try again.")
    download = store.open_file(admin_url, material_id, student_id)
    return StreamingResponse(download.chunks, media_type=download.media_type, headers=download.headers)


@router.get("/history", response_model=List[DownloadRecord])
def my_downloads(student_id: StudentId, store: Store):
    """My Downloads: this student's files, newest first."""
    return store.history(student_id)
