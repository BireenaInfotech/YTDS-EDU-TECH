# YTDS EDU TECH — Backend API Contract

**Version:** 1.0  
**Framework:** FastAPI + Python  
**Auth Provider:** Supabase Auth / PostgreSQL  
**Session model:** Bearer JWT (access_token) returned after OTP verification  
**OTP channel:** Email only (registration, login, resend)  
**Mobile number:** Profile field only — never an OTP target, never used for authentication  

---

## Changes in this revision (auth/OTP fixes)

| Area | Behaviour now |
|------|---------------|
| Email | Trimmed and lower-cased before any lookup (Supabase stores emails in lower case). |
| Mobile | `+91`, leading `0`, spaces and dashes are stripped; must then be exactly 10 digits. |
| OTP | 6–10 digits (Supabase default is 6; length is configurable in the dashboard). |
| Rate limits | Counted per action (`register`, `send`, `verify`) and per email, 5 per 60 s each. |
| Supabase resend cooldown | Returned as **429** with a "please wait" message instead of 500; on `/register` the pending row is kept so the code already sent still works. |
| Expired pending rows | No longer block a mobile number for another email; they are cleared on the next registration attempt. |
| `/send-login-otp`, `/resend-otp` | **404** when the email has neither a profile nor a pending registration (no email is sent). |
| `/verify-login-otp` | Returns `profile` (plus `user` and `session`), like `/verify-otp`. If the student never finished registering but a pending row exists, the profile is created. With no profile and no pending row the response is **403**. |
| `/verify-otp` | Response now also includes `message` and `user`; `profile` includes mobile, district and state. |
| New: `POST /auth/refresh-token` | Swaps a refresh token for a new session. |
| New: `PATCH /auth/profile` | Bearer token required. Body: any of `full_name`, `mobile_number`, `district`, `state` (other fields are ignored; email cannot change). Runs with the student's token, so RLS limits it to their own row. 400 if the mobile belongs to another student. Returns `{"success", "message", "profile"}`. |
| New: `POST /auth/logout` | Bearer token required. Revokes this device's session in Supabase; always returns 200. |
| `/profile` | Missing header is **401** (was 422); `bearer` is case-insensitive; "no profile" is a real 404 (it used to surface as 500). |

### Supabase setup required for email OTP codes

Supabase emails a **link** by default, not a code. In Dashboard → Authentication → Email Templates, add `{{ .Token }}` to **both** templates:

- **Confirm signup**: used for the first code a newly registered (unconfirmed) student receives.
- **Magic Link**: used for every login code and resend after that.

Example body: `<p>Your YTDS EDU TECH verification code is: <strong>{{ .Token }}</strong></p>`

Supabase's built-in email service sends only a few emails per hour. Configure custom SMTP (Authentication → SMTP Settings) before real students use the app.

---

## Base URL
All endpoints are prefixed with `/auth`.  
Root: `GET /` → `{"success": true, "message": "Education App API is running"}`  
Health: `GET /health` → `{"status": "healthy"}`

---

## Authentication Model

- Registration: `POST /auth/register` creates an **unconfirmed** Supabase Auth user via `admin.create_user` with `email_confirm: false`, stores a `pending_registrations` row (1-hour TTL), and sends an email OTP via `sign_in_with_otp(type="email", should_create_user: false)`.
- Login: `POST /auth/send-login-otp` sends an email OTP to an existing user; `POST /auth/verify-login-otp` verifies it and returns a JWT session.
- Verification: `POST /auth/verify-otp` verifies a registration OTP via `verify_otp(type="email")`, writes a `completion_records` intent (`status='pending'`) before creating the `student_profiles` row (idempotent upsert on `auth.users.id`), then marks the intent `completed`; deletes the pending row, and returns a JWT session. If the profile upsert fails, the endpoint returns `500` and the intent stays `pending` so a retry (resend + verify) can resume profile creation idempotently.
- Profile: `GET /auth/profile` requires `Authorization: Bearer <access_token>`; token is validated via `supabase.auth.get_user` and forwarded to PostgREST so RLS enforces `auth.uid() = id`.

---

## Endpoints

### 1. POST /auth/register

**Request body**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| full_name | string | Yes | Student full name |
| mobile_number | string | Yes | 10+ digit mobile (profile only) |
| email | string (email) | Yes | Registration/login email |
| district | string | Yes | Student district |
| state | string | Yes | Student state |
| password | string | Yes | Min 8 characters |
| confirm_password | string | Yes | Must match `password` |

**Success response (200)**

```json
{
  "success": true,
  "message": "Verification code sent to email"
}
```

**Errors**

| Status | Detail | Cause |
|--------|--------|-------|
| 422 | validation error | Missing/invalid field (e.g. password mismatch, bad email, short mobile) |
| 400 | Email already registered. Please login. | `student_profiles` row exists for email |
| 400 | Mobile number already registered | `student_profiles` row exists for mobile |
| 400 | Mobile number is pending registration with another email | `pending_registrations` row with same mobile, different email |
| 500 | Failed to initiate registration | DB upsert failure |
| 500 | Failed to send verification email | SMTP/OTP delivery failure — pending row cleaned up, **never silently swallowed** |

**Security notes**

- Password is **never** overwritten for an existing unconfirmed Auth user (`admin.update_user_by_id` with `password` is not called).
- `should_create_user: false` ensures OTP is tied to the existing Auth user, not creating a duplicate.
- Rate limited: max 5 requests per email per 60 seconds (429). The limiter is pluggable — default is an in-memory sliding window (process-local); for production multi-worker deploys swap in a Redis-backed limiter via `app.rate_limiting.set_rate_limiter(...)` (see BACKEND_DOCs.md "Known Limitations").

---

### 2. POST /auth/resend-otp

**Request body**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| email | string (email) | Yes | Email to resend OTP to |

**Success response (200)**

```json
{
  "success": true,
  "message": "Verification code resent successfully"
}
```

**Behavior**

- Looks up `pending_registrations` for the email.
- Sends OTP first (`sign_in_with_otp`, email only).
- **Only on successful send** extends the pending row expiry by 1 hour.
- If no pending row exists (login resend), still sends OTP.
- Errors:
  - 422 invalid email format
  - 400 Unable to send login OTP (SMTP failure)
  - 429 rate limited (5 per 60s per email)

---

### 3. POST /auth/verify-otp

**Request body**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| email | string (email) | Yes | Registration email |
| otp | string (6 digits) | Yes | OTP code |

**Success response (200)**

```json
{
  "success": true,
  "profile_complete": true,
  "session": {
    "access_token": "...",
    "refresh_token": "...",
    "expires_in": 3600
  },
  "profile": {
    "id": "<auth user id>",
    "full_name": "...",
    "email": "..."
  }
}
```

**Behavior**

- Rejects expired pending rows (400, row deleted).
- Verifies OTP via `verify_otp(type="email")` — email OTP only.
- Creates/updates `student_profiles` with `upsert(on_conflict="id")` (idempotent).
- Deletes the pending registration row only after profile creation.
- Idempotent: if a profile already exists, verifies OTP and issues a session without error.

**Errors**

| Status | Detail | Cause |
|--------|--------|-------|
| 400 | No pending registration found for this email | No pending row, no profile |
| 400 | Registration already completed. Please login. | Profile exists but OTP invalid (login instructed) |
| 400 | Registration session expired. Please register again. | Pending row expired — cleaned up |
| 401 | Invalid or expired OTP | `verify_otp` failed / no session returned |
| 422 | Validation error | Bad email or OTP format |
| 429 | Rate limited |

---

### 4. POST /auth/send-login-otp

**Request body**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| email | string (email) | Yes | Existing user email |

**Success response (200)**

```json
{
  "success": true,
  "message": "Login OTP sent to email"
}
```

**Errors**

| Status | Detail | Cause |
|--------|--------|-------|
| 400 | Unable to send login OTP. Ensure account exists. | SMTP failure or user not found |
| 422 | Invalid email |
| 429 | Rate limited |

---

### 5. POST /auth/verify-login-otp

**Request body**

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| email | string (email) | Yes | User email |
| otp | string (6 digits) | Yes | OTP code |

**Success response (200)**

```json
{
  "success": true,
  "message": "Login successful",
  "user": { "id": "...", "email": "..." },
  "session": {
    "access_token": "...",
    "refresh_token": "...",
    "expires_in": 3600
  }
}
```

**Errors**

| Status | Detail | Cause |
|--------|--------|-------|
| 401 | Invalid login OTP / Invalid or expired login OTP | `verify_otp` failed |
| 422 | Validation error |
| 429 | Rate limited |

---

### 5b. POST /auth/refresh-token

**Request body:** `{"refresh_token": "<refresh_token from the last session>"}`

**Success (200):** `{"success": true, "session": {"access_token": "...", "refresh_token": "...", "expires_in": 3600}}`

**Errors:** 401 `Session expired. Please login again.` (the app should clear its stored session) · 422 missing field.

Access tokens expire after about 1 hour. The Android app calls this endpoint when `/auth/profile` returns 401, then retries once.

---

### 6. GET /auth/profile

**Headers**

| Header | Required | Description |
|--------|----------|-------------|
| Authorization: Bearer <access_token> | Yes | Valid Supabase session JWT |

**Success response (200)**

```json
{
  "success": true,
  "profile": {
    "id": "...",
    "full_name": "...",
    "email": "...",
    "mobile_number": "...",
    "district": "...",
    "state": "...",
    "created_at": "...",
    "updated_at": "..."
  }
}
```

**Errors**

| Status | Detail | Cause |
|--------|--------|-------|
| 422 | Missing Authorization header |
| 401 | Invalid or expired token | JWT validation failed |
| 404 | Profile not found | Token valid but no `student_profiles` row |
| 500 | Failed to retrieve profile | DB error |

**Security notes**

- RLS is enforced by forwarding the bearer token to PostgREST (`postgrest.auth(token)`) so `auth.uid() = id` policies apply.
- Clients cannot read another student's profile.

---

## Session Structure

All successful OTP verification endpoints return:

| Field | Type | Description |
|-------|------|-------------|
| access_token | string | Supabase session access token (JWT) — send as `Authorization: Bearer <token>` |
| refresh_token | string | Supabase refresh token |
| expires_in | integer | Seconds until access token expires |

---

## OTP & Expiry Rules

| Item | Value |
|------|-------|
| OTP channel | Email only |
| OTP type passed to Supabase | `"email"` |
| Pending registration TTL | 1 hour from creation |
| Resend extends TTL | Yes, +1 hour (only after successful OTP send) |
| OTP length | 6 digits |
| Rate limit | 5 requests per email per 60 seconds |
| Should create user on OTP send | `false` (registration/login never auto-creates via OTP) |

---

## Database Tables

### `student_profiles`

| Column | Type | Constraints |
|--------|------|-------------|
| id | UUID | PK, FK → auth.users(id), ON DELETE CASCADE |
| full_name | TEXT | NOT NULL |
| email | TEXT | UNIQUE, NOT NULL |
| mobile_number | TEXT | UNIQUE |
| district | TEXT | NOT NULL |
| state | TEXT | NOT NULL |
| created_at | TIMESTAMPTZ | DEFAULT NOW() |
| updated_at | TIMESTAMPTZ | DEFAULT NOW() |

**RLS policies:** `Users can view own profile` (SELECT, `auth.uid() = id`), `Users can update own profile` (UPDATE, `auth.uid() = id`).

### `pending_registrations`

| Column | Type | Constraints |
|--------|------|-------------|
| email | TEXT | PK |
| full_name | TEXT | NOT NULL |
| mobile_number | TEXT | UNIQUE, NOT NULL |
| district | TEXT | NOT NULL |
| state | TEXT | NOT NULL |
| auth_id | UUID | NOT NULL, FK → auth.users(id), ON DELETE CASCADE |
| expires_at | TIMESTAMPTZ | NOT NULL |
| created_at | TIMESTAMPTZ | DEFAULT NOW() |

**RLS:** Enabled, no client policies — only service-role backend access.

### `completion_records`

| Column | Type | Constraints |
|--------|------|-------------|
| id | UUID | PK, FK → auth.users(id), ON DELETE CASCADE |
| email | TEXT | NOT NULL |
| profile_data | JSONB | NOT NULL |
| status | TEXT | NOT NULL DEFAULT 'pending' (`pending` \| `completed` \| `failed`) |
| created_at | TIMESTAMPTZ | DEFAULT NOW() |
| updated_at | TIMESTAMPTZ | DEFAULT NOW() |

**RLS:** Enabled, service-role backend access only.

**Indexes:** `idx_completion_records_status` (status), `idx_completion_records_email` (email).

Purpose: durable retry-safe completion aid. On `verify-otp`, a `completion_records` row (`status='pending'`) is written **before** the `student_profiles` upsert. If the upsert fails, `verify-otp` returns `500` leaving the intent `pending`; a subsequent retry (resend + verify) can resume profile creation idempotently instead of leaving the account stuck. Marked `completed` after successful profile creation.

---

## Environment Variables

| Variable | Required | Description |
|----------|----------|-------------|
| SUPABASE_URL | Yes | Supabase project URL |
| SUPABASE_KEY | Yes | Supabase anon (public) key |
| SUPABASE_SERVICE_ROLE_KEY | Yes | Supabase service-role key (backend only, **never** exposed to clients) |

---

## Migration File

`final_migration.sql` — creates `student_profiles` and `pending_registrations`, enables RLS, creates indexes. Apply via Supabase SQL Editor or Supabase CLI migrations.

Suggested pg_cron cleanup (optional):

```sql
SELECT cron.schedule('delete-expired-pending', '0 * * * *',
  'DELETE FROM public.pending_registrations WHERE expires_at < NOW()');
```

---

## Security Summary

- No SMS/phone/WhatsApp OTP anywhere.
- `admin.update_user_by_id` with `password` is **never** called (prevents account takeover of unconfirmed users without email ownership proof).
- Service-role key used only server-side; never returned to clients.
- Bearer JWT validated via `supabase.auth.get_user` before any profile access.
- RLS enforced via `postgrest.auth(token)` on profile reads.
- SMTP/OTP delivery failures are **not** silently swallowed — pending row cleaned up, 500 returned.
- Rate limiting per email on register/resend/login endpoints.

---

## Exam Test → Practice Test (`/api/exam-test`)

Used only by the Android app's **Exam Test → Practice Test** screen. Run
`exam_test_setup.sql` once in Supabase before using it.

### Student endpoints (header `Authorization: Bearer <access_token>`)

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/api/exam-test/tests` | – | `[{id, title, question_count, time_limit_seconds}]` (published tests with questions only) |
| POST | `/api/exam-test/tests/{test_id}/attempts?lang=hi\|en` | – | `201 {attempt_id, test_id, title, time_limit_seconds, remaining_seconds, questions:[{number, text, options:{A,B,C,D}}]}` (no answers) |
| POST | `/api/exam-test/attempts/{attempt_id}/submit?lang=hi\|en` | `{"answers": {"1": "B", "2": "D"}}` | `{attempt_id, title, status, total_questions, attempted, correct, wrong, unanswered, score, questions:[{number, text, options, selected, correct_option, is_correct}]}` |

Rules enforced by the server:
- The attempt belongs to the student in the token; anyone else gets 404.
- One submission per attempt; a second submit gets 409.
- Answers that arrive more than 30 s after the time limit are not counted (`status: "timed_out"`).

### Admin endpoints (header `X-Admin-Key: <EXAM_ADMIN_API_KEY>`, server-to-server only)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/exam-test/tests` | Create or replace a test with its questions (`CreateTestIn`, see `exam_test/models.py`). |
| POST | `/api/exam-test/admin/sync` | Import published "Exam Test" materials from `ADMIN_API_URL/api/materials`. Files with an incomplete question are saved unpublished and listed in `needs_review`. |

Both return 503 if `EXAM_ADMIN_API_KEY` is not set. Never put that key in the
Android app or in browser code.

---

## Book Test → Practice Test (`/api/book-test`)

AI-generated MCQs (Groq) from books uploaded by the admin. Run
`book_test_setup.sql` once in Supabase, and set `GROQ_API_KEY` in `.env`.
Responses use the same shapes as Exam Test.

### Student endpoints (header `Authorization: Bearer <access_token>`)

| Method | Path | Notes |
|---|---|---|
| GET | `/api/book-test/books` | Published books: `[{id, title, question_count, time_limit_seconds, cover_version}]`. `cover_version` is null if the book has no cover. |
| GET | `/api/book-test/books/{book_id}/cover` | Poster, or first PDF page if there is no poster; 404 if none. To set a poster, publish an image in the Admin Panel in category "Book Test" with the same title as the book. |
| GET | `/api/book-test/books?section=current-affairs` | Current Affairs files, newest first. Also has `published_on` (`YYYY-MM-DD`) and `can_test` (false: read only, e.g. a scanned PDF). Tests: 30 MCQs, 30 min, same attempt endpoints. |
| GET | `/api/book-test/books?section=general-knowledge` | Also `science`, `reasoning`, `hindi`, `english`, `mathematics`, `computer-knowledge`, `job-preparation`, and the test-only `ncert` (NCERT Test) and `daily-quiz` (Daily Quiz: 10 MCQs, 10 min): files from the Admin Panel category of that name, same shape and rules as Current Affairs. `langs` lists the test languages: Hindi is `["hi"]`, English `["en"]`, others both; another `lang` gives 422. |
| GET | `/api/book-test/books/{book_id}/file` | Every section except `book`, `ncert` and `daily-quiz`: the original file as `application/pdf` or `text/plain`. 503 if the Admin Panel is off. |
| GET | `/api/book-test/progress?section=<section>` | This student's results in one section: `{tests_taken, average_percent, best_percent, recent: [{title, status, score, total_questions, submitted_on}]}` (newest 20). `/api/exam-test/progress?section=<section>` returns the same for the answer-key tests. |
| GET | `/api/exam-test/tests?section=exam\|mock\|test-pass` | Tests uploaded with their answer key in category Exam Test (default), Mock Test or Test Pass. |
| POST | `/api/book-test/books/{book_id}/attempts?lang=hi\|en` | `201` attempt (30 MCQs, 30 min, no answers). May take up to ~1 min if the AI has to write new questions. Max 10 starts per student per 10 min (429). |
| POST | `/api/book-test/attempts/{attempt_id}/submit` | `{"answers": {"1": "B"}}` → result with score and review. Same rules as Exam Test (owner only, one submit, 30 s grace). |

### Admin endpoints (header `X-Admin-Key`, server-to-server only)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/book-test/books` | `multipart/form-data`: `title`, `file` (PDF or text, ≤ 50 MB), optional `id`, `publish`. Extracts and stores the book text. Scanned/garbled books are saved unpublished (`needs_review`). |
| POST | `/api/book-test/books/{book_id}/generate?lang=hi\|en&count=40` | Pre-generate questions so students don't wait. |
| POST | `/api/book-test/admin/sync` | Import published "Book Test" materials from `ADMIN_API_URL/api/materials`, and hide synced books no longer published there. Returns `{synced, skipped, unpublished, needs_review}`. |

---

## Downloads (`/api/downloads`)

Study files the student can save on the phone, and the My Downloads list. Run
`download_setup.sql` once in Supabase, and set `ADMIN_API_URL` in `.env`.
All endpoints need `Authorization: Bearer <access_token>`.

| Method | Path | Notes |
|---|---|---|
| GET | `/api/downloads/materials?category=Free PDFs` | `[{id, title, category, file_name, file_type}]`. Without `category`: every downloadable file. Categories: Free PDFs, Study Notes, Previous Year Papers, and the subjects whose files can be read. Any other category gives 422. |
| GET | `/api/downloads/materials/{id}/file` | The file, streamed with `Content-Disposition: attachment`, and `Content-Length` when the size is known. 403 Paid PDFs, 404 unknown/unpublished/not downloadable, 413 over 50 MB, 429 over 30 downloads in 10 min, 503 Admin Panel off. |
| GET | `/api/downloads/history` | My Downloads, newest first (max 100): `[{material_id, title, category, file_name, downloaded_at}]`. A file is added after it was sent completely; downloading it again moves it to the top. |

---

## Help & Support (`/api/support`) and Notifications (`/api/notifications`)

Run `support_notifications_setup.sql` once in Supabase. All endpoints need
`Authorization: Bearer <access_token>`. Times are milliseconds since 1970 (UTC).

| Method | Path | Notes |
|---|---|---|
| POST | `/api/support/messages` | Body `{subject (1-120), message (1-2000)}`. 201 with the saved message, 422 empty/too long, 429 over 5 messages per hour. |
| GET | `/api/support/messages` | The student's own messages, newest first (max 50): `[{id, subject, message, reply, created_ms, replied_ms}]`. |
| GET | `/api/notifications` | Last 30 days, newest first (max 50): `[{id, kind, title, body, category, created_ms}]`. `kind` is `announcement`, `material` (new or updated file in the Admin Panel; `category` is set) or `reply` (support answer). If the Admin Panel is off, only `material` items are missing. |

For the team, in the Supabase Table Editor:
- **Answer a student:** `support_messages` -> fill in `reply`. `replied_at` is set automatically.
- **Send news to everyone:** add a row to `announcements` (`title`, `body`).
