-- Final Migration SQL for YTDS EDU TECH Phase 2.4

-- 1. Student Profiles Table
CREATE TABLE IF NOT EXISTS public.student_profiles (
    id UUID REFERENCES auth.users(id) ON DELETE CASCADE PRIMARY KEY,
    full_name TEXT NOT NULL,
    email TEXT UNIQUE NOT NULL,
    mobile_number TEXT UNIQUE,
    district TEXT NOT NULL,
    state TEXT NOT NULL,
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Enable RLS on student_profiles
ALTER TABLE public.student_profiles ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Users can view own profile" ON public.student_profiles;
DROP POLICY IF EXISTS "Users can update own profile" ON public.student_profiles;

CREATE POLICY "Users can view own profile"
ON public.student_profiles
FOR SELECT
TO authenticated
USING (auth.uid() = id);

CREATE POLICY "Users can update own profile"
ON public.student_profiles
FOR UPDATE
TO authenticated
USING (auth.uid() = id)
WITH CHECK (auth.uid() = id);


-- 2. Pending Registrations Table
CREATE TABLE IF NOT EXISTS public.pending_registrations (
    email TEXT PRIMARY KEY,
    full_name TEXT NOT NULL,
    mobile_number TEXT NOT NULL UNIQUE,
    district TEXT NOT NULL,
    state TEXT NOT NULL,
    auth_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Enable RLS (Completely blocks all anon/authenticated access; admin service_role bypasses RLS)
ALTER TABLE public.pending_registrations ENABLE ROW LEVEL SECURITY;

CREATE INDEX IF NOT EXISTS idx_pending_registrations_expires_at ON public.pending_registrations(expires_at);


-- 3. Completion records (durable retry-safe OTP verification completion)
--
-- Tracks in-flight OTP verification completions so that if Supabase Auth
-- verify_otp succeeds but the student_profiles upsert fails (OTP consumed,
-- no profile), a subsequent retry can resume profile creation idempotently
-- instead of leaving the account stuck.
CREATE TABLE IF NOT EXISTS public.completion_records (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    profile_data JSONB NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending',  -- pending | completed | failed
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Enable RLS; only the service-role backend touches this table.
ALTER TABLE public.completion_records ENABLE ROW LEVEL SECURITY;

CREATE INDEX IF NOT EXISTS idx_completion_records_status
    ON public.completion_records(status);
CREATE INDEX IF NOT EXISTS idx_completion_records_email
    ON public.completion_records(email);
