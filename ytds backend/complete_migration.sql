-- Complete migration SQL for YTDS EDU TECH Phase 2.3

-- 1. Ensure student_profiles table exists with proper constraints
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

-- Drop existing policies if any to make script safely repeatable
DROP POLICY IF EXISTS "Users can view own profile" ON public.student_profiles;
DROP POLICY IF EXISTS "Users can update own profile" ON public.student_profiles;

-- Create strict RLS policies for student_profiles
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


-- 2. Create pending_registrations table for unverified signups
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

-- Enable RLS on pending_registrations (Block all anon/authenticated access; admin/service_role bypasses RLS)
ALTER TABLE public.pending_registrations ENABLE ROW LEVEL SECURITY;

-- Drop existing policies if any
DROP POLICY IF EXISTS "Block all client access to pending registrations" ON public.pending_registrations;

-- Add index for expiry checks
CREATE INDEX IF NOT EXISTS idx_pending_registrations_expires_at ON public.pending_registrations(expires_at);


-- 3. Automatic cleanup function for expired pending registrations
CREATE OR REPLACE FUNCTION delete_expired_pending_registrations()
RETURNS TRIGGER AS $$
BEGIN
    DELETE FROM public.pending_registrations WHERE expires_at < NOW();
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trigger_cleanup_expired_pending ON public.pending_registrations;
CREATE TRIGGER trigger_cleanup_expired_pending
AFTER INSERT ON public.pending_registrations
EXECUTE FUNCTION delete_expired_pending_registrations();
