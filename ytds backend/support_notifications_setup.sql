-- YTDS EDU TECH: Help & Support messages, and announcements for Notifications.
-- Run once in Supabase -> SQL Editor. Safe to run again.
--
-- Same security model as Exam Test: RLS on, no policies, no grants for
-- anon/authenticated. Only the backend (service_role) can touch these tables.

-- What students write in Help & Support. To answer: Supabase -> Table Editor ->
-- support_messages -> fill in "reply". The student sees it in the app.
create table if not exists public.support_messages (
    id uuid primary key default gen_random_uuid(),
    -- Points to the profile, so the Table Editor can open the student's name and email.
    user_id uuid not null references public.student_profiles(id) on delete cascade,
    subject text not null check (char_length(subject) between 1 and 120),
    message text not null check (char_length(message) between 1 and 2000),
    reply text,
    created_at timestamptz not null default now(),
    replied_at timestamptz
);

create index if not exists idx_support_messages_student
    on public.support_messages(user_id, created_at desc);

-- The team only fills in "reply"; the time is set here.
create or replace function public.set_support_replied_at()
returns trigger language plpgsql set search_path = '' as $$
begin
    if nullif(btrim(new.reply), '') is null then
        new.reply := null;
        new.replied_at := null;
    elsif new.reply is distinct from old.reply then
        new.replied_at := now();
    end if;
    return new;
end;
$$;

drop trigger if exists trg_support_replied_at on public.support_messages;
create trigger trg_support_replied_at before update on public.support_messages
    for each row execute function public.set_support_replied_at();

-- News for every student. Add a row in the Table Editor to send one.
create table if not exists public.announcements (
    id uuid primary key default gen_random_uuid(),
    title text not null check (char_length(title) between 1 and 120),
    body text not null default '',
    published boolean not null default true,
    created_at timestamptz not null default now()
);

alter table public.support_messages enable row level security;
alter table public.announcements enable row level security;
revoke all on table public.support_messages, public.announcements from anon, authenticated;
grant all on table public.support_messages, public.announcements to service_role;

notify pgrst, 'reload schema';
