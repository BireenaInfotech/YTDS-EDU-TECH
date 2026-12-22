-- Run this in your Supabase SQL Editor to create the Exam Test tables.

create table if not exists public.exam_tests (
    id text primary key,
    title text not null,
    category text not null default 'Exam Test',
    source_file_url text,
    time_limit_seconds integer not null default 2400,
    is_published boolean not null default true,
    needs_review boolean not null default false,
    updated_at bigint not null default 0,
    created_at timestamptz not null default now()
);

create table if not exists public.exam_questions (
    id uuid primary key default gen_random_uuid(),
    test_id text not null references public.exam_tests(id) on delete cascade,
    number integer not null,
    text_hi text not null default '',
    text_en text not null default '',
    options_hi jsonb not null default '{}'::jsonb,
    options_en jsonb not null default '{}'::jsonb,
    correct_option text not null check (correct_option in ('A', 'B', 'C', 'D')),
    unique (test_id, number)
);

create table if not exists public.exam_attempts (
    id uuid primary key default gen_random_uuid(),
    test_id text not null references public.exam_tests(id) on delete cascade,
    user_id text,
    started_at timestamptz not null default now(),
    submitted_at timestamptz,
    status text not null default 'in_progress' check (status in ('in_progress', 'completed', 'timed_out')),
    answers jsonb not null default '{}'::jsonb,
    total_questions integer not null default 0,
    attempted integer not null default 0,
    correct integer not null default 0,
    wrong integer not null default 0,
    unanswered integer not null default 0,
    score integer not null default 0
);

create index if not exists idx_exam_questions_test_id on public.exam_questions(test_id, number);
create index if not exists idx_exam_attempts_test_id on public.exam_attempts(test_id);

grant all on table public.exam_tests, public.exam_questions, public.exam_attempts to service_role;
