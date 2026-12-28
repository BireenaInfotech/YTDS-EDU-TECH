"""Turn an uploaded book file into text chunks that fit one AI request."""

import re
from typing import List, Tuple

from exam_test.pdf_parser import _pdf_text, clean_extracted_text, looks_garbled

# Roughly one page of text. Hindi uses several tokens per character, so keep
# chunks modest; BOOK_CHUNK_CHARS can tune this.
DEFAULT_CHUNK_CHARS = 2500
MIN_CHUNK_CHARS = 400  # shorter chunks (title pages, index) are not worth a question
MAX_CHUNKS = 2000


def extract_book_text(content: bytes, content_type: str, filename: str) -> Tuple[str, bool]:
    """Return (text, needs_review). needs_review is True if the text is missing
    (scanned book) or scrambled (Hindi PDF without PyMuPDF)."""
    ctype = (content_type or "").lower()
    name = (filename or "").lower()
    if ctype == "application/pdf" or name.endswith(".pdf"):
        try:
            raw = _pdf_text(content)
        except Exception:
            return "", True
    elif ctype.startswith("text/") or name.endswith((".txt", ".md")):
        raw = content.decode("utf-8-sig", errors="replace")
    else:
        return "", True
    text = clean_extracted_text(raw)
    needs_review = looks_garbled(raw) or looks_garbled(text) or len(text.strip()) < MIN_CHUNK_CHARS
    return text, needs_review


def chunk_text(text: str, chunk_chars: int = DEFAULT_CHUNK_CHARS) -> List[str]:
    """Split on paragraph / sentence boundaries into chunks of about chunk_chars."""
    text = re.sub(r"[ \t]+", " ", text)
    paragraphs = [p.strip() for p in re.split(r"\n\s*\n|\n(?=[A-Z0-9\u0900-\u097F])", text) if p.strip()]

    chunks: List[str] = []
    current = ""
    for para in paragraphs:
        while len(para) > chunk_chars:  # very long paragraph: cut at a sentence end
            cut = max(para.rfind(sep, 0, chunk_chars) for sep in (". ", "। ", "? ", "! "))
            cut = cut + 1 if cut > chunk_chars // 2 else chunk_chars
            piece, para = para[:cut].strip(), para[cut:].strip()
            if current:
                chunks.append(current)
                current = ""
            chunks.append(piece)
        if len(current) + len(para) + 1 > chunk_chars and current:
            chunks.append(current)
            current = para
        else:
            current = f"{current}\n{para}" if current else para
    if current:
        chunks.append(current)

    # Never drop text: a short piece (often the end of the book) is joined to
    # the piece before it. Only a book that is short as a whole is rejected.
    merged: List[str] = []
    for c in chunks:
        if merged and len(c) < MIN_CHUNK_CHARS:
            merged[-1] = f"{merged[-1]}\n{c}"
        elif merged and len(merged[-1]) < MIN_CHUNK_CHARS:
            merged[-1] = f"{merged[-1]}\n{c}"
        else:
            merged.append(c)
    return [c for c in merged if len(c) >= MIN_CHUNK_CHARS][:MAX_CHUNKS]
