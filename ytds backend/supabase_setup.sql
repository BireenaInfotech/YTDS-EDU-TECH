-- YTDS EDU TECH: complete database setup for the auth backend.
--
-- Run once in Supabase Dashboard -> SQL Editor -> New query -> paste -> Run.
-- Safe to run again: every statement checks before creating.
-- This replaces migration.sql, update_migration.sql, pending_registrations_migration.sql,
-- complete_migration.sql and final_migration.sql.

-- 1. Student profiles (one row per verified student; id = Supabase Auth user id)
CREATE TABLE IF NOT EXISTS public.student_profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    full_name TEXT NOT NULL,
    email TEXT UNIQUE NOT NULL,
    mobile_number TEXT UNIQUE,
    district TEXT NOT NULL,
    state TEXT NOT NULL,
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

ALTER TABLE public.student_profiles ENABLE ROW LEVEL SECURITY;

-- Students can read and update only their own row (used by GET/PATCH /auth/profile).
DROP POLICY IF EXISTS "Users can view own profile" ON public.student_profiles;
CREATE POLICY "Users can view own profile"
    ON public.student_profiles FOR SELECT TO authenticated
    USING (auth.uid() = id);

DROP POLICY IF EXISTS "Users can update own profile" ON public.student_profiles;
CREATE POLICY "Users can update own profile"
    ON public.student_profiles FOR UPDATE TO authenticated
    USING (auth.uid() = id)
    WITH CHECK (auth.uid() = id);

CREATE OR REPLACE FUNCTION public.handle_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS set_student_profiles_updated_at ON public.student_profiles;
CREATE TRIGGER set_student_profiles_updated_at
    BEFORE UPDATE ON public.student_profiles
    FOR EACH ROW EXECUTE FUNCTION public.handle_updated_at();


-- 2. Pending registrations (signup waiting for the email OTP; 1-hour expiry).
--    RLS on with no policies: only the backend's service-role key can touch it.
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

ALTER TABLE public.pending_registrations ENABLE ROW LEVEL SECURITY;

CREATE INDEX IF NOT EXISTS idx_pending_registrations_expires_at
    ON public.pending_registrations(expires_at);


-- 3. Completion records (lets a failed profile creation be retried safely).
--    Backend-only, like pending_registrations.
CREATE TABLE IF NOT EXISTS public.completion_records (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    profile_data JSONB NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending',  -- pending | completed | failed
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

ALTER TABLE public.completion_records ENABLE ROW LEVEL SECURITY;

CREATE INDEX IF NOT EXISTS idx_completion_records_status ON public.completion_records(status);
CREATE INDEX IF NOT EXISTS idx_completion_records_email ON public.completion_records(email);


-- 4. Table permissions. Newer Supabase projects do not grant these automatically.
--    service_role = the backend (bypasses RLS). authenticated = a logged-in student,
--    who can only read/update their own profile row because of the RLS policies above.
--    anon (not logged in) gets nothing.
GRANT USAGE ON SCHEMA public TO service_role, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.student_profiles TO service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.pending_registrations TO service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.completion_records TO service_role;
GRANT SELECT, UPDATE ON public.student_profiles TO authenticated;
REVOKE ALL ON public.student_profiles, public.pending_registrations, public.completion_records FROM anon;


-- 5. Make the new tables visible to the API immediately.
NOTIFY pgrst, 'reload schema';
