-- YTDS EDU TECH: Exam Test tables (Exam Test -> Practice Test).
-- Run once in Supabase -> SQL Editor. Safe to run again.
--
-- Security model: RLS is ON with no policies, and anon/authenticated have no
-- grants. Only the backend (service_role) can read or write these tables, so
-- the Android app can never read the answer key directly; it goes through the
-- /api/exam-test endpoints, which check the student's token.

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
    user_id uuid not null references auth.users(id) on delete cascade,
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

-- An earlier version created exam_attempts.user_id as nullable text with no
-- link to the student. Convert it (only rows with a valid user id survive).
do $$
begin
    if exists (
        select 1 from information_schema.columns
        where table_schema = 'public' and table_name = 'exam_attempts'
          and column_name = 'user_id' and data_type = 'text'
    ) then
        delete from public.exam_attempts
        where user_id is null
           or not exists (select 1 from auth.users u where u.id::text = lower(user_id));
        alter table public.exam_attempts alter column user_id type uuid using user_id::uuid;
        alter table public.exam_attempts alter column user_id set not null;
        alter table public.exam_attempts
            add constraint exam_attempts_user_id_fkey
            foreign key (user_id) references auth.users(id) on delete cascade;
    end if;
end $$;

create index if not exists idx_exam_questions_test_id on public.exam_questions(test_id, number);
create index if not exists idx_exam_attempts_test_id on public.exam_attempts(test_id);
create index if not exists idx_exam_attempts_user_id on public.exam_attempts(user_id);

alter table public.exam_tests enable row level security;
alter table public.exam_questions enable row level security;
alter table public.exam_attempts enable row level security;

revoke all on table public.exam_tests, public.exam_questions, public.exam_attempts from anon, authenticated;
grant all on table public.exam_tests, public.exam_questions, public.exam_attempts to service_role;

-- Save a test and replace its questions in one transaction, so a student
-- never loads a test whose questions are half replaced.
create or replace function public.exam_save_test(p_test jsonb, p_questions jsonb)
returns void
language plpgsql
set search_path = public
as $$
declare
    v_id text := p_test->>'id';
begin
    if v_id is null or v_id = '' then
        raise exception 'test id is required';
    end if;

    insert into public.exam_tests
        (id, title, category, source_file_url, time_limit_seconds, is_published, needs_review, updated_at)
    values (
        v_id,
        p_test->>'title',
        coalesce(p_test->>'category', 'Exam Test'),
        p_test->>'source_file_url',
        coalesce((p_test->>'time_limit_seconds')::int, 2400),
        coalesce((p_test->>'is_published')::boolean, true),
        coalesce((p_test->>'needs_review')::boolean, false),
        coalesce((p_test->>'updated_at')::bigint, 0)
    )
    on conflict (id) do update set
        title = excluded.title,
        category = excluded.category,
        source_file_url = excluded.source_file_url,
        time_limit_seconds = excluded.time_limit_seconds,
        is_published = excluded.is_published,
        needs_review = excluded.needs_review,
        updated_at = excluded.updated_at;

    delete from public.exam_questions where test_id = v_id;

    insert into public.exam_questions
        (test_id, number, text_hi, text_en, options_hi, options_en, correct_option)
    select
        v_id,
        (q->>'number')::int,
        coalesce(q->>'text_hi', ''),
        coalesce(q->>'text_en', ''),
        coalesce(q->'options_hi', '{}'::jsonb),
        coalesce(q->'options_en', '{}'::jsonb),
        q->>'correct_option'
    from jsonb_array_elements(coalesce(p_questions, '[]'::jsonb)) as q;
end;
$$;

revoke all on function public.exam_save_test(jsonb, jsonb) from public, anon, authenticated;
grant execute on function public.exam_save_test(jsonb, jsonb) to service_role;

notify pgrst, 'reload schema';
