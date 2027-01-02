-- YTDS EDU TECH: My Downloads table.
-- Run once in Supabase -> SQL Editor. Safe to run again.
--
-- Same security model as Exam Test: RLS on, no policies, no grants for
-- anon/authenticated. Only the backend (service_role) can touch this table.

-- One row per student and file: downloading a file again updates its row.
-- The file itself stays in the Admin Panel, so there is no foreign key to it.
create table if not exists public.student_downloads (
    user_id uuid not null references auth.users(id) on delete cascade,
    material_id text not null,
    title text not null,
    category text not null,
    file_name text not null,
    downloaded_at timestamptz not null default now(),
    primary key (user_id, material_id)
);

create index if not exists idx_student_downloads_recent
    on public.student_downloads(user_id, downloaded_at desc);

alter table public.student_downloads enable row level security;
revoke all on table public.student_downloads from anon, authenticated;
grant all on table public.student_downloads to service_role;

notify pgrst, 'reload schema';
