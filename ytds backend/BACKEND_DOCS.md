# YTDS EDU TECH — Backend Authentication Documentation

**Project:** YTDS EDU TECH Backend  
**Framework:** FastAPI + Python 3.14  
**Auth/DB:** Supabase Auth + PostgreSQL (auth.users, student_profiles, pending_registrations)  
**Auth mechanism:** Email OTP only — registration, login, resend  
**Mobile number:** Profile field only — never an OTP target, never used for authentication  

---

## Table of Contents

1. [Architecture Overview](#architecture-overview)
2. [Client Separation: Anon vs Service Role](#client-separation)
3. [Request Flow Sequences](#request-flow-sequences)
4. [Environment Variables](#environment-variables)
5. [Database Schema](#database-schema)
6. [Migrations](#migrations)
7. [Local Setup](#local-setup)
8. [Testing](#testing)
9. [Security Considerations](#security-considerations)
10. [Known Limitations](#known-limitations)
11. [API Contract](#api-contract)

---

## Architecture Overview

The backend is a FastAPI application (`app/main.py`) with a single auth router
(`app/routes/auth.py`) mounted under the `/auth` prefix.

```
GET  /                               -> home route (health)
GET  /health                         -> {"status": "healthy"}
POST /auth/register                  -> email-OTP registration (creates pending registration)
POST /auth/resend-otp                -> resend email OTP (extends pending expiry)
POST /auth/verify-otp                -> verify registration OTP (creates profile + session)
POST /auth/send-login-otp            -> send email OTP for login
POST /auth/verify-login-otp          -> verify login OTP (returns session)
GET  /auth/profile                   -> fetch own profile (RLS-enforced via bearer token)
```

### Key design decisions

- **Email OTP is the only verification channel.** Mobile is stored as profile info only. No SMS, WhatsApp, or phone-based auth anywhere in the codebase.
- **`should_create_user: false` on all `sign_in_with_otp` calls.** OTP delivery never auto-creates an Auth user; registration explicitly creates the Auth user first via `admin.create_user` with `email_confirm: false`.
- **No password overwrite on existing Auth users.** `admin.update_user_by_id` with `password` is never called, preventing account takeover of an existing unconfirmed user without email-ownership proof.
- **Fail-loud OTP delivery.** SMTP/OTP send failures return `500` and clean up the pending registration — never silently swallowed.
- **RLS enforcement.** Profile reads forward the user's bearer token to PostgREST (`postgrest.auth(token)`) so `auth.uid() = id` policies apply at the database layer.

---

## Client Separation: Anon vs Service Role

`app/supabase_client.py` provides two factory functions:

| Function | Key used | Bypasses RLS | Purpose |
|----------|----------|--------------|---------|
| `get_supabase()` | `SUPABASE_KEY` (anon) | No | User-scoped operations: `auth.get_user`, `verify_otp`, `sign_in_with_otp`, profile reads with RLS |
| `get_admin_supabase()` | `SUPABASE_SERVICE_ROLE_KEY` | Yes | Backend-only operations: `admin.create_user`, table upserts/deletes on `student_profiles`/`pending_registrations`, `admin.list_users` |

The service-role key is **never** returned to clients and must never be embedded in frontend/mobile code.

---

## Request Flow Sequences

### Registration (email OTP)

```
Client ──POST /auth/register──> Backend
Backend ──check rate limit──> (pluggable: in-memory default per email, 5/60s; swap for Redis-backed via set_rate_limiter)
Backend ──select student_profiles──> Supabase (service_role)
  → if profile exists → 400 "Email already registered"
Backend ──select pending_registrations (mobile)──> Supabase
  → if mobile pending with different email → 400
Backend ──admin.create_user(email, password, email_confirm:false)──> Supabase Auth
  → if "already registered" → list_users, resolve auth_id (NO password overwrite)
Backend ──upsert pending_registrations (1h TTL)──> Supabase (service_role)
Backend ──sign_in_with_otp(email, should_create_user:false)──> Supabase Auth (anon)
  → SMTP failure → delete pending row → 500 "Failed to send verification email"
Backend ──200──> Client
```

### Verify OTP (registration completion)

```
Client ──POST /auth/verify-otp──> Backend
Backend ──select pending_registration──> Supabase
  → none + profile exists → verify OTP, issue session, return profile_complete:true
  → none + no profile → 400 "No pending registration"
  → exists but expired → delete row → 400 "Registration session expired"
Backend ──verify_otp(email, token, type:"email")──> Supabase Auth (anon)
  → invalid → 401
Backend ──upsert completion_records (status:'pending')──> Supabase (service_role)
Backend ──upsert student_profiles (on_conflict:"id")──> Supabase (service_role)
  → if upsert fails → 500, completion intent stays 'pending' for retry
Backend ──update completion_records status:'completed'──> Supabase (service_role)
Backend ──delete pending_registration──> Supabase (service_role)
Backend ──200 + session──> Client
```

### Login (email OTP)

```
Client ──POST /auth/send-login-otp──> Backend
Backend ──sign_in_with_otp(email, should_create_user:false)──> Supabase Auth
  → failure → 400 "Unable to send login OTP"
Backend ──200──> Client

Client ──POST /auth/verify-login-otp──> Backend
Backend ──verify_otp(email, token, type:"email")──> Supabase Auth
  → invalid → 401
Backend ──200 + session──> Client
```

### Profile retrieval

```
Client ──GET /auth/profile (Authorization: Bearer <token>)──> Backend
Backend ──auth.get_user(token)──> Supabase Auth (anon)
  → invalid → 401
Backend ──postgrest.auth(token)──> Supabase (anon, RLS enforced)
Backend ──select student_profiles where id = user_id──> Supabase (RLS: auth.uid()=id)
  → not found → 404
Backend ──200 + profile──> Client
```

---

## Environment Variables

Create a `.env` in the backend root:

```
SUPABASE_URL=https://<project-ref>.supabase.co
SUPABASE_KEY=<anon/public key>
SUPABASE_SERVICE_ROLE_KEY=<service-role key — backend only>
```

| Variable | Required | Notes |
|----------|----------|-------|
| `SUPABASE_URL` | Yes | Supabase project URL |
| `SUPABASE_KEY` | Yes | Anon (public) key — safe for client config but used server-side here |
| `SUPABASE_SERVICE_ROLE_KEY` | Yes | Service-role key — **never** exposed to clients |

These are loaded by `app/config.py` via `python-dotenv` and validated at import time; missing keys raise `RuntimeError`.

---

## Database Schema

### `auth.users` (Supabase-managed)

Standard Supabase Auth table. Relevant columns used by the backend:
- `id` (uuid, PK) — referenced by `student_profiles.id` and `pending_registrations.auth_id`
- `email` (varchar)
- `encrypted_password` (varchar)
- `email_confirmed_at` (timestamptz, null for unconfirmed users)
- `created_at`, `updated_at` (timestamptz)

### `public.student_profiles`

| Column | Type | Constraints |
|--------|------|-------------|
| id | UUID | PK, FK → auth.users(id) ON DELETE CASCADE |
| full_name | TEXT | NOT NULL |
| email | TEXT | UNIQUE, NOT NULL |
| mobile_number | TEXT | UNIQUE |
| district | TEXT | NOT NULL |
| state | TEXT | NOT NULL |
| created_at | TIMESTAMPTZ | DEFAULT NOW() |
| updated_at | TIMESTAMPTZ | DEFAULT NOW() |

**RLS policies:**
- `Users can view own profile` — SELECT where `auth.uid() = id`
- `Users can update own profile` — UPDATE where `auth.uid() = id`

### `public.pending_registrations`

| Column | Type | Constraints |
|--------|------|-------------|
| email | TEXT | PK |
| full_name | TEXT | NOT NULL |
| mobile_number | TEXT | UNIQUE, NOT NULL |
| district | TEXT | NOT NULL |
| state | TEXT | NOT NULL |
| auth_id | UUID | NOT NULL, FK → auth.users(id) ON DELETE CASCADE |
| expires_at | TIMESTAMPTZ | NOT NULL |
| created_at | TIMESTAMPTZ | DEFAULT NOW() |

**RLS:** Enabled, no client policies — service-role backend access only.

---

## Migrations

Migration files are located in the backend root:

| File | Purpose |
|------|---------|
| `migration.sql` | Original `student_profiles` creation + RLS + `updated_at` trigger |
| `update_migration.sql` | Adds `mobile_number`, `district`, `state` columns |
| `complete_migration.sql` | Full `student_profiles` + `pending_registrations` + RLS + cleanup trigger |
| `pending_registrations_migration.sql` | Standalone `pending_registrations` table + RLS + cleanup index |
| `final_migration.sql` | **Authoritative final migration** — both tables, RLS policies, indexes |

**Apply `final_migration.sql`** in the Supabase SQL Editor. It is idempotent (`CREATE TABLE IF NOT EXISTS`, `DROP POLICY IF EXISTS`).

### Suggested pg_cron cleanup (optional but recommended)

Pending registrations are cleaned up by the backend on expiry checks and OTP delivery failures, but a scheduled cleanup keeps the table tidy:

```sql
-- Enable pg_cron extension (run once in Supabase SQL Editor)
CREATE EXTENSION IF NOT EXISTS pg_cron;

-- Schedule hourly deletion of expired pending registrations
SELECT cron.schedule(
  'delete-expired-pending-registrations',
  '0 * * * *',
  'DELETE FROM public.pending_registrations WHERE expires_at < NOW()'
);
```

Verify pg_cron availability:

```sql
SELECT * FROM pg_available_extensions WHERE name = 'pg_cron';
```

---

## Local Setup

1. Install dependencies:
   ```bash
   pip install fastapi uvicorn supabase python-dotenv pydantic pytest httpx python-multipart
   ```
2. Create `.env` with your Supabase credentials.
3. Apply `final_migration.sql` in the Supabase SQL Editor.
4. Run the server:
   ```bash
   uvicorn app.main:app --reload
   ```
5. API docs available at `http://localhost:8000/docs`.

---

## Testing

Test files live in `tests/`:

| File | Description |
|------|-------------|
| `test_auth.py` | Home route + password mismatch |
| `test_auth_phase2.py` | Home route, password mismatch, missing auth header |
| `test_auth_mocked.py` | **29 fully mocked offline tests** — all auth flows, security behaviors, rate limiting |
| `test_auth_resend.py` | Resend OTP mocked tests (no pending, invalid email) |
| `test_auth_review.py` | **12 focused offline tests** for the 8-item auth review — pluggable rate limiting (item 1), list_users pagination (item 2), durable completion_records retry (item 3), expired-pending cleanup safety (item 5) |
| `test_auth_live.py` | 12 live Supabase integration tests (requires network, `live_integration` marker) |

### Run offline (recommended)

```bash
python -m pytest -m "not live_integration" -v
```

**Expected:** `48 passed, 12 deselected` (36 original + 12 new focused review tests)

### Run live tests

Requires network access to the real Supabase project and valid credentials in `.env`:

```bash
python -m pytest tests/test_auth_live.py -m live_integration -v
```

**Never** claim a live test passed unless it actually ran against Supabase and returned success.

---

## Security Considerations

| Concern | Mitigation |
|---------|------------|
| Phone/SMS OTP | Not supported anywhere; mobile is profile-only |
| Account takeover via password overwrite | `admin.update_user_by_id` with `password` never called for existing users |
| Silent SMTP failure | Fail-loud: 500 + pending row cleanup |
| Rate abuse | In-memory per-email sliding window, 5 attempts/60s, HTTP 429 |
| Cross-user profile access | RLS `auth.uid() = id` enforced via `postgrest.auth(token)` |
| Service-role key exposure | Server-only; never in responses or client config |
| Expired pending registrations | Strict timezone-aware expiry check; row deleted on expiry |
| Idempotent re-verification | Profile upsert `on_conflict="id"` allows safe retries |
| OTP type | Strict `type="email"` on all `verify_otp` calls |

---

## Known Limitations

- Rate limiting is pluggable (`app/rate_limiting.py`). The default is an in-memory sliding window that resets on server restart and is not shared across multiple worker processes. For production multi-worker deploys, swap in a Redis-backed limiter via `app.rate_limiting.set_rate_limiter(RedisRateLimiter(...))`. The Redis limiter fails open when Redis is unavailable.
- `completion_records` table added via `final_migration.sql` — enables durable, retry-safe completion if `verify_otp` succeeds but the `student_profiles` upsert fails.
- `test_auth_live.py` requires network access and real Supabase credentials; it is deselected by default via the `live_integration` marker.
- Pending-registration cleanup relies on backend-side checks plus optional pg_cron; no native Supabase scheduler is used by default.
- Android frontend is **not** modified in this phase; Kotlin/Retrofit integration happens after the API contract is finalized.
- **Do not claim production readiness merely because mocked tests pass.** Mocked tests exercise behavior offline; live Supabase integration tests (`test_auth_live.py`) must be run separately against real credentials.

---

## API Contract

See [`API_CONTRACT.md`](API_CONTRACT.md) for the complete endpoint reference, request/response JSON, auth requirements, OTP expiry rules, session structure, and error codes.
