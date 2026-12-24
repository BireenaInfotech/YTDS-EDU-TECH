-- Dedicated table for pending registrations
CREATE TABLE IF NOT EXISTS public.pending_registrations (
    email TEXT PRIMARY KEY,
    full_name TEXT NOT NULL,
    mobile_number TEXT NOT NULL,
    district TEXT NOT NULL,
    state TEXT NOT NULL,
    auth_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Enable RLS (Strictly block all access; only backend with service_role can access)
ALTER TABLE public.pending_registrations ENABLE ROW LEVEL SECURITY;

-- No policies needed for the backend/service_role to access (as it bypasses RLS).
-- This prevents any client (anon or authenticated) from ever reading/writing this table.

-- Add index for expiry
CREATE INDEX IF NOT EXISTS idx_pending_registrations_expires_at ON public.pending_registrations(expires_at);

-- Function for reliable cleanup (intended to be called by a CRON job / Supabase Database Webhook)
-- Since Supabase does not have a built-in scheduler, we suggest adding a pg_cron task.
-- Example: SELECT cron.schedule('delete-old-pending', '0 * * * *', 'DELETE FROM public.pending_registrations WHERE expires_at < NOW()');
