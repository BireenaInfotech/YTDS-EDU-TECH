-- Update the student_profiles table to include the new registration fields
ALTER TABLE public.student_profiles
ADD COLUMN IF NOT EXISTS mobile_number TEXT,
ADD COLUMN IF NOT EXISTS district TEXT,
ADD COLUMN IF NOT EXISTS state TEXT;

-- Verify RLS is enabled (it should be)
ALTER TABLE public.student_profiles ENABLE ROW LEVEL SECURITY;

-- Note: No changes needed to policies, as they already allow authenticated users access to their own rows.
