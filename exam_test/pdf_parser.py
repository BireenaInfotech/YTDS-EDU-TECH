import csv
import io
import re
from typing import Any, Dict, List, Tuple

from pypdf import PdfReader

QUESTION_RE = re.compile(
    r"^\s*(?:Q(?:uestion)?\s*\.?\s*|प्रश्न\s*)?(\d+)\s*[.):\-]\s*(.+)$",
    re.IGNORECASE,
)
OPTION_RE = re.compile(
    r"^\s*\(?([A-Da-d])\)?\s*[.):\-]\s*(.+)$"
)
ANSWER_RE = re.compile(
    r"^\s*(?:Ans(?:wer)?|Correct(?:\s+Answer)?|उत्तर)\s*[:.\-]?\s*\(?([A-Da-d])\)?\s*$",
    re.IGNORECASE,
)
DEVANAGARI_RE = re.compile(r"[\u0900-\u097F]")


def _is_hindi(text: str) -> bool:
    return bool(DEVANAGARI_RE.search(text))


def _build_question(
    number: int,
    text: str,
    options: Dict[str, str],
    correct_option: str,
) -> Dict[str, Any]:
    clean_text = text.strip()
    clean_opts = {k: options.get(k, "").strip() for k in ("A", "B", "C", "D")}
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
    """Parse numbered MCQs with 4 options (A-D) and an Answer line from UTF-8 text."""
    questions: List[Dict[str, Any]] = []
    needs_review = False

    current_num: int | None = None
    current_text_lines: List[str] = []
    current_options: Dict[str, str] = {}
    current_option_key: str | None = None
    current_answer: str | None = None

    def flush():
        nonlocal needs_review
        if current_num is None:
            return
        if len(current_options) != 4 or current_answer not in ("A", "B", "C", "D"):
            needs_review = True
        if all(k in current_options for k in ("A", "B", "C", "D")):
            ans = current_answer if current_answer in ("A", "B", "C", "D") else "A"
            questions.append(
                _build_question(
                    current_num,
                    " ".join(current_text_lines),
                    current_options,
                    ans,
                )
            )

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
    """Parse bilingual or single-language MCQs from a UTF-8 CSV file."""
    reader = csv.DictReader(io.StringIO(raw_text))
    questions: List[Dict[str, Any]] = []
    needs_review = False

    for idx, row in enumerate(reader, start=1):
        norm = {k.strip().lower(): (v or "").strip() for k, v in row.items() if k}
        num = int(norm.get("number") or idx)
        text_hi = norm.get("text_hi") or norm.get("question_hi") or ""
        text_en = norm.get("text_en") or norm.get("question_en") or norm.get("question") or ""
        if not text_hi and not text_en:
            needs_review = True
            continue

        options_hi = {
            k: norm.get(f"option_{k.lower()}_hi") or ""
            for k in ("A", "B", "C", "D")
        }
        options_en = {
            k: norm.get(f"option_{k.lower()}_en") or norm.get(f"option_{k.lower()}") or norm.get(k.lower()) or ""
            for k in ("A", "B", "C", "D")
        }
        ans = (norm.get("correct_option") or norm.get("answer") or "A").upper()
        if ans not in ("A", "B", "C", "D"):
            ans = "A"
            needs_review = True

        questions.append({
            "number": num,
            "text_hi": text_hi,
            "text_en": text_en,
            "options_hi": options_hi if any(options_hi.values()) else {},
            "options_en": options_en if any(options_en.values()) else {},
            "correct_option": ans,
        })

    if not questions:
        needs_review = True
    return questions, needs_review


def parse_material_bytes(content: bytes, content_type: str, filename: str) -> Tuple[List[Dict[str, Any]], bool]:
    """Extract MCQ questions from PDF, CSV, or UTF-8 text/markdown files."""
    lower_name = filename.lower()
    if content_type == "application/pdf" or lower_name.endswith(".pdf"):
        reader = PdfReader(io.BytesIO(content))
        text = "\n".join((page.extract_text() or "") for page in reader.pages)
        return parse_text_questions(text)

    if content_type == "text/csv" or lower_name.endswith(".csv"):
        return parse_csv_questions(content.decode("utf-8-sig", errors="replace"))

    if content_type.startswith("text/") or lower_name.endswith((".txt", ".md")):
        return parse_text_questions(content.decode("utf-8-sig", errors="replace"))

    return [], True
