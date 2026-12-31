"""Download rules and storage.

Flow:
  The app asks for the files of a category -> the backend reads the published
  materials from the Admin Panel and keeps only the ones students may download.
  The student taps Download -> the backend checks the file again, then passes
  it on from the Admin Panel piece by piece (never the whole file in memory).
  After the last piece the file is added to the student's My Downloads list.
"""

import logging
import re
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Dict, Iterator, List, Optional
from urllib.parse import quote

import httpx
from fastapi import HTTPException
from postgrest.exceptions import APIError
from pydantic import BaseModel

from book_test.store import SECTIONS
from exam_test.store import _safe_file_url

logger = logging.getLogger(__name__)

# Categories whose files may be saved: the plain file lists, and every subject
# whose files can already be read in the app. Test files are left out because
# they hold the questions (often with the answer key).
DOWNLOAD_CATEGORIES = ("Free PDFs", "Study Notes", "Previous Year Papers",
                       *(s.category for s in SECTIONS.values() if s.readable))
PAID_CATEGORY = "Paid PDFs"
MAX_DOWNLOAD_BYTES = 50 * 1024 * 1024
CHUNK_BYTES = 64 * 1024
HISTORY_LIMIT = 100


class DownloadItem(BaseModel):
    id: str
    title: str
    category: str
    file_name: str
    file_type: str


class DownloadRecord(BaseModel):
    """One row of My Downloads."""

    material_id: str
    title: str
    category: str
    file_name: str
    downloaded_at: datetime


@dataclass
class OpenDownload:
    """A file that is ready to be sent to the student."""

    chunks: Iterator[bytes]
    media_type: str
    headers: Dict[str, str]


def _new_client() -> httpx.Client:
    """HTTP client for the Admin Panel (tests replace this with a mock transport)."""
    return httpx.Client(timeout=30.0, follow_redirects=False)


def safe_file_name(name: str, title: str) -> str:
    """A name that is safe to save on a phone: no folders, no control characters."""
    for candidate in (name, title):
        clean = re.sub(r'[\x00-\x1f\x7f<>:"/\\|?*]+', "_", candidate).strip(" ._")
        if clean:
            stem, dot, extension = clean.rpartition(".")
            if dot and len(extension) <= 5:
                return f"{stem[:120]}.{extension}"
            return clean[:120]
    return "download"


def content_disposition(file_name: str) -> str:
    """Tell the app to save the file. filename* carries Hindi names; filename is
    the plain fallback for old clients."""
    fallback = re.sub(r"[^A-Za-z0-9._ -]", "_", file_name)
    return f"attachment; filename=\"{fallback}\"; filename*=UTF-8''{quote(file_name, safe='')}"


def _media_type(declared: str) -> str:
    # The file types the Admin Panel accepts.
    allowed = declared in ("application/pdf", "image/jpeg", "image/png", "image/gif", "image/webp",
                           "text/plain", "text/markdown", "text/csv")
    return declared if allowed else "application/octet-stream"


class DownloadService:
    """Business rules. Subclasses provide storage."""

    # --- storage interface -------------------------------------------------

    def _save_download(self, user_id: str, item: DownloadItem) -> None:
        """Add the file to My Downloads, or move it to the top if it is there already."""
    def _downloads(self, user_id: str) -> List[Dict[str, Any]]:
        """The student's downloads, newest first."""

    # --- student endpoints -------------------------------------------------

    def list_items(self, admin_url: str, category: Optional[str] = None) -> List[DownloadItem]:
        with _new_client() as http:
            materials = self._published_materials(http, admin_url)
        return [self._item(m) for m in materials
                if m.get("category") in DOWNLOAD_CATEGORIES and category in (None, m.get("category"))]

    def open_file(self, admin_url: str, material_id: str, user_id: str) -> OpenDownload:
        """Check the file and open it. Every error is raised here, before the
        first byte is sent, so the app gets a proper status code."""
        http = _new_client()
        response = None
        try:
            material = next((m for m in self._published_materials(http, admin_url)
                             if str(m.get("id")) == material_id), None)
            if material and material.get("category") == PAID_CATEGORY:
                raise HTTPException(403, "Paid PDFs cannot be downloaded yet.")
            url = None
            if material and material.get("category") in DOWNLOAD_CATEGORIES:
                url = _safe_file_url(admin_url.rstrip("/"), str(material["file"].get("url") or ""))
            if not url:
                raise HTTPException(404, "File not found.")

            # "identity": no compression, so Content-Length is the real file size.
            response = http.send(http.build_request("GET", url, headers={"Accept-Encoding": "identity"}), stream=True)
            if response.status_code == 404:
                raise HTTPException(404, "File not found.")
            if response.status_code != 200:
                raise HTTPException(503, "This file cannot be downloaded right now. Please try again later.")
            size = response.headers.get("content-length", "")
            if size.isdigit() and int(size) > MAX_DOWNLOAD_BYTES:
                raise HTTPException(413, "This file is too large to download.")

            item = self._item(material)
            headers = {
                "Content-Disposition": content_disposition(item.file_name),
                "X-Content-Type-Options": "nosniff",
                "Cache-Control": "private, no-store",
            }
            if size.isdigit() and "content-encoding" not in response.headers:
                headers["Content-Length"] = size  # lets the app show a progress bar
            return OpenDownload(self._stream(http, response, user_id, item), _media_type(item.file_type), headers)
        except httpx.HTTPError as exc:
            self._close(http, response)
            logger.warning("Could not open material %s: %s", material_id, exc)
            raise HTTPException(503, "This file cannot be downloaded right now. Please try again later.") from exc
        except BaseException:
            self._close(http, response)
            raise

    def history(self, user_id: str) -> List[DownloadRecord]:
        try:
            return [DownloadRecord(**row) for row in self._downloads(user_id)]
        except APIError as exc:
            logger.error("Could not read downloads (was download_setup.sql run?): %s", exc.message)
            raise HTTPException(503, "My Downloads is not available right now. Please try again later.") from exc

    # --- helpers -------------------------------------------------------------

    def _stream(self, http: httpx.Client, response: httpx.Response, user_id: str, item: DownloadItem) -> Iterator[bytes]:
        try:
            sent = 0
            for chunk in response.iter_bytes(CHUNK_BYTES):
                sent += len(chunk)
                if sent > MAX_DOWNLOAD_BYTES:
                    # The status is already sent: breaking the connection is
                    # the only way to tell the app that the file is not complete.
                    raise RuntimeError(f"Material {item.id} is larger than the download limit")
                yield chunk
            # Only reached when the whole file was passed on.
            try:
                self._save_download(user_id, item)
            except Exception:
                # The student has the file; a missing list entry must not break that.
                logger.exception("Could not add material %s to My Downloads", item.id)
        finally:
            self._close(http, response)  # also runs when the student cancels

    @staticmethod
    def _close(http: httpx.Client, response: Optional[httpx.Response]) -> None:
        if response is not None:
            response.close()
        http.close()

    @staticmethod
    def _published_materials(http: httpx.Client, admin_url: str) -> List[Dict[str, Any]]:
        try:
            response = http.get(f"{admin_url.rstrip('/')}/api/materials")
            response.raise_for_status()
            materials = response.json()
        except (httpx.HTTPError, ValueError) as exc:
            logger.warning("Could not read materials from the Admin Panel: %s", exc)
            raise HTTPException(503, "Downloads are not available right now. Please try again later.") from exc
        if not isinstance(materials, list):
            logger.warning("The Admin Panel returned an unexpected materials format")
            raise HTTPException(503, "Downloads are not available right now. Please try again later.")
        return [m for m in materials
                if isinstance(m, dict) and m.get("published") and m.get("id") and isinstance(m.get("file"), dict)]

    @staticmethod
    def _item(material: Dict[str, Any]) -> DownloadItem:
        title = str(material.get("title") or "Untitled").strip()[:200]
        return DownloadItem(
            id=str(material["id"]),
            title=title,
            category=str(material["category"]),
            file_name=safe_file_name(str(material["file"].get("name") or ""), title),
            file_type=str(material["file"].get("type") or ""),
        )


class SupabaseDownloadStore(DownloadService):
    def __init__(self, client=None) -> None:
        if client is None:
            from app.supabase_client import get_admin_supabase

            client = get_admin_supabase()
        self.db = client

    def _save_download(self, user_id, item):
        self.db.table("student_downloads").upsert({
            "user_id": user_id,
            "material_id": item.id,
            "title": item.title,
            "category": item.category,
            "file_name": item.file_name,
            "downloaded_at": datetime.now(timezone.utc).isoformat(),
        }, on_conflict="user_id,material_id").execute()

    def _downloads(self, user_id):
        return (self.db.table("student_downloads")
                .select("material_id, title, category, file_name, downloaded_at")
                .eq("user_id", user_id).order("downloaded_at", desc=True).limit(HISTORY_LIMIT).execute().data or [])


class InMemoryDownloadStore(DownloadService):
    """Storage for tests."""

    def __init__(self) -> None:
        self.rows: Dict[tuple, Dict[str, Any]] = {}

    def _save_download(self, user_id, item):
        self.rows.pop((user_id, item.id), None)
        self.rows[(user_id, item.id)] = {
            "material_id": item.id, "title": item.title, "category": item.category,
            "file_name": item.file_name, "downloaded_at": datetime.now(timezone.utc),
        }

    def _downloads(self, user_id):
        return [row for (owner, _), row in reversed(self.rows.items()) if owner == user_id][:HISTORY_LIMIT]
