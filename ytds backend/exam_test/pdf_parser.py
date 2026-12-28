"""Turn an uploaded question file (PDF, CSV or plain text) into MCQ rows.

A question is only kept when it has its text, all four options (A-D) and a
valid answer. Anything incomplete is dropped and the file is flagged
``needs_review``: a missing answer is never guessed, because a guessed answer
would mark students' correct choices as wrong.
"""

import csv
import io
import re
from typing import Any, Dict, List, Optional, Tuple

from .models import OPTION_LETTERS

QUESTION_RE = re.compile(
    r"^\s*(?:Q(?:uestion)?\s*\.?\s*|प्रश्न\s*)?(\d+)\s*[.):\-]\s*(.+)$",
    re.IGNORECASE,
)
OPTION_RE = re.compile(r"^\s*\(?([A-Da-d])\)?\s*[.):\-]\s*(.+)$")
ANSWER_RE = re.compile(
    r"^\s*(?:Ans(?:wer)?|Correct(?:\s+Answer)?|उत्तर)\s*[:.\-]?\s*\(?([A-Da-d])\)?\s*$",
    re.IGNORECASE,
)
DEVANAGARI_RE = re.compile(r"[\u0900-\u097F]")
# The same vowel sign or mark twice in a row ("क्याा", "त्र्यंंबक") never occurs
# in real Hindi; some PDF extractors emit it for one glyph. Covers the vowel
# signs and chandrabindu / anusvara / visarga / nukta.
DOUBLED_MATRA_RE = re.compile(r"([\u0901-\u0903\u093C\u093E-\u094C])\1+")
# A vowel sign at the start of a word ("िकसी" for "किसी") means the extractor
# returned glyphs in visual order: the text is scrambled.
WORD_START_MATRA_RE = re.compile(r"(?:^|[^\u0900-\u097F])[\u093E-\u094C\u0901-\u0903\u093C]", re.MULTILINE)


def clean_extracted_text(text: str) -> str:
    return DOUBLED_MATRA_RE.sub(r"\1", text.replace("\x00", "").replace("\ufffd", ""))


def looks_garbled(text: str) -> bool:
    """True if PDF text extraction clearly mangled the text (common with Hindi)."""
    return "\x00" in text or "\ufffd" in text or bool(WORD_START_MATRA_RE.search(text))


def _pdf_text(content: bytes) -> str:
    """Text of a PDF. Uses PyMuPDF when it is installed (it keeps Hindi
    conjuncts and vowel order intact), else pypdf (fine for English, but it
    usually scrambles Hindi; that is caught by looks_garbled)."""
    try:
        import pymupdf
    except ImportError:
        pymupdf = None
    if pymupdf is not None:
        with pymupdf.open(stream=content, filetype="pdf") as doc:
            return "\n".join(page.get_text() for page in doc)

    from pypdf import PdfReader

    reader = PdfReader(io.BytesIO(content))
    return "\n".join((page.extract_text() or "") for page in reader.pages)


def _is_hindi(text: str) -> bool:
    return bool(DEVANAGARI_RE.search(text))


def _build_question(number: int, text: str, options: Dict[str, str], correct_option: str) -> Dict[str, Any]:
    clean_text = clean_extracted_text(text).strip()
    clean_opts = {k: clean_extracted_text(options.get(k, "")).strip() for k in OPTION_LETTERS}
    is_hi = _is_hindi(clean_text) or any(_is_hindi(v) for v in clean_opts.values())
    return {
        "number": number,
        "text_hi": clean_text if is_hi else "",
        "text_en": "" if is_hi else clean_text,
        "options_hi": clean_opts if is_hi else {},
        "options_en": {} if is_hi else clean_opts,
        "correct_option": correct_option,
    }


def parse_text_questions(raw_text: str) -> Tuple[List[Dict[str, Any]], bool]:
    """Parse numbered MCQs with options A-D and an answer line from text."""
    questions: List[Dict[str, Any]] = []
    seen_numbers: set = set()
    needs_review = False

    current_num: Optional[int] = None
    current_text_lines: List[str] = []
    current_options: Dict[str, str] = {}
    current_option_key: Optional[str] = None
    current_answer: Optional[str] = None

    def flush() -> None:
        nonlocal needs_review
        if current_num is None:
            return
        text = " ".join(current_text_lines).strip()
        complete = (
            text
            and all(current_options.get(k, "").strip() for k in OPTION_LETTERS)
            and current_answer in OPTION_LETTERS
            and current_num not in seen_numbers
        )
        if not complete:
            needs_review = True
            return
        seen_numbers.add(current_num)
        questions.append(_build_question(current_num, text, current_options, current_answer))

    for raw_line in raw_text.splitlines():
        line = raw_line.strip()
        if not line:
            continue

        ans_match = ANSWER_RE.match(line)
        if ans_match and current_num is not None:
            current_answer = ans_match.group(1).upper()
            current_option_key = None
            continue

        opt_match = OPTION_RE.match(line)
        if opt_match and current_num is not None:
            key = opt_match.group(1).upper()
            current_options[key] = opt_match.group(2).strip()
            current_option_key = key
            continue

        q_match = QUESTION_RE.match(line)
        if q_match:
            flush()
            current_num = int(q_match.group(1))
            current_text_lines = [q_match.group(2).strip()]
            current_options = {}
            current_option_key = None
            current_answer = None
            continue

        if current_num is not None:
            if current_option_key is not None:
                current_options[current_option_key] += " " + line
            else:
                current_text_lines.append(line)

    flush()
    if not questions:
        needs_review = True
    return questions, needs_review


def parse_csv_questions(raw_text: str) -> Tuple[List[Dict[str, Any]], bool]:
    """Parse bilingual or single-language MCQs from a CSV file."""
    reader = csv.DictReader(io.StringIO(raw_text))
    questions: List[Dict[str, Any]] = []
    seen_numbers: set = set()
    needs_review = False

    for idx, row in enumerate(reader, start=1):
        norm = {k.strip().lower(): clean_extracted_text(v or "").strip() for k, v in row.items() if k}
        try:
            num = int(norm.get("number") or idx)
        except ValueError:
            needs_review = True
            continue

        text_hi = norm.get("text_hi") or norm.get("question_hi") or ""
        text_en = norm.get("text_en") or norm.get("question_en") or norm.get("question") or ""
        options_hi = {k: norm.get(f"option_{k.lower()}_hi") or "" for k in OPTION_LETTERS}
        options_en = {
            k: norm.get(f"option_{k.lower()}_en") or norm.get(f"option_{k.lower()}") or norm.get(k.lower()) or ""
            for k in OPTION_LETTERS
        }
        ans = (norm.get("correct_option") or norm.get("answer") or "").upper()

        hi_ok = bool(text_hi) and all(options_hi.values())
        en_ok = bool(text_en) and all(options_en.values())
        if ans not in OPTION_LETTERS or not (hi_ok or en_ok) or num < 1 or num in seen_numbers:
            needs_review = True
            continue

        seen_numbers.add(num)
        questions.append({
            "number": num,
            "text_hi": text_hi if hi_ok else "",
            "text_en": text_en if en_ok else "",
            "options_hi": options_hi if hi_ok else {},
            "options_en": options_en if en_ok else {},
            "correct_option": ans,
        })

    if not questions:
        needs_review = True
    return questions, needs_review


def parse_material_bytes(content: bytes, content_type: str, filename: str) -> Tuple[List[Dict[str, Any]], bool]:
    """Extract MCQ questions from a PDF, CSV, or UTF-8 text/markdown file."""
    content_type = (content_type or "").lower()
    lower_name = (filename or "").lower()
    if content_type == "application/pdf" or lower_name.endswith(".pdf"):
        try:
            raw = _pdf_text(content)
        except Exception:
            return [], True
        # Scanned (image-only) PDFs have no text: no questions, needs review.
        questions, needs_review = parse_text_questions(clean_extracted_text(raw))
        if looks_garbled(raw) or looks_garbled(clean_extracted_text(raw)):
            # Never publish scrambled question text; an admin must check it.
            needs_review = True
        return questions, needs_review

    if content_type == "text/csv" or lower_name.endswith(".csv"):
        return parse_csv_questions(content.decode("utf-8-sig", errors="replace"))

    if content_type.startswith("text/") or lower_name.endswith((".txt", ".md")):
        return parse_text_questions(content.decode("utf-8-sig", errors="replace"))

    return [], True
