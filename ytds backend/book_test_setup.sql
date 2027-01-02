-- YTDS EDU TECH: Book Test tables (Book Test -> Practice Test).
-- Run once in Supabase -> SQL Editor, after exam_test_setup.sql. Safe to run again.
--
-- Same security model as Exam Test: RLS on, no policies, no grants for
-- anon/authenticated. Only the backend (service_role) can touch these tables.

create table if not exists public.book_sources (
    id text primary key,
    title text not null,
    source_file_url text,
    is_published boolean not null default true,
    needs_review boolean not null default false,
    chunk_count integer not null default 0,
    updated_at bigint not null default 0,
    created_at timestamptz not null default now()
);

-- The book's text, split into ~1-page pieces that fit one AI request.
create table if not exists public.book_chunks (
    book_id text not null references public.book_sources(id) on delete cascade,
    idx integer not null,
    text text not null,
    primary key (book_id, idx)
);

-- AI-generated questions, reused across students (a pool per book and language).
create table if not exists public.book_questions (
    id uuid primary key default gen_random_uuid(),
    book_id text not null references public.book_sources(id) on delete cascade,
    lang text not null check (lang in ('hi', 'en')),
    chunk_idx integer not null,
    text text not null,
    options jsonb not null,
    correct_option text not null check (correct_option in ('A', 'B', 'C', 'D')),
    fingerprint text not null,
    created_at timestamptz not null default now(),
    unique (book_id, lang, fingerprint)
);

create table if not exists public.book_attempts (
    id uuid primary key default gen_random_uuid(),
    book_id text not null references public.book_sources(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    lang text not null check (lang in ('hi', 'en')),
    question_ids jsonb not null default '[]'::jsonb,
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

-- Book poster, or first PDF page, as a small base64 image. Optional per book.
create table if not exists public.book_covers (
    book_id text primary key references public.book_sources(id) on delete cascade,
    image_base64 text not null,
    version bigint not null default 0
);
alter table public.book_covers add column if not exists version bigint not null default 0;

create index if not exists idx_book_questions_pool on public.book_questions(book_id, lang);
create index if not exists idx_book_attempts_user on public.book_attempts(user_id);

alter table public.book_sources enable row level security;
alter table public.book_chunks enable row level security;
alter table public.book_questions enable row level security;
alter table public.book_attempts enable row level security;
alter table public.book_covers enable row level security;

revoke all on table public.book_sources, public.book_chunks, public.book_questions, public.book_attempts, public.book_covers
    from anon, authenticated;
grant all on table public.book_sources, public.book_chunks, public.book_questions, public.book_attempts, public.book_covers
    to service_role;

-- Save a book and replace its text in one transaction. A changed book's old
-- questions may no longer match the text, so they are retired (chunk_idx = -1):
-- new tests never use them, but a test already in progress can still be
-- scored. The fingerprint is changed so the same question can be made again.
create or replace function public.book_save_source(p_book jsonb, p_chunks jsonb)
returns void
language plpgsql
set search_path = public
as $$
declare
    v_id text := p_book->>'id';
begin
    if v_id is null or v_id = '' then
        raise exception 'book id is required';
    end if;

    insert into public.book_sources
        (id, title, source_file_url, is_published, needs_review, chunk_count, updated_at)
    values (
        v_id,
        p_book->>'title',
        p_book->>'source_file_url',
        coalesce((p_book->>'is_published')::boolean, true),
        coalesce((p_book->>'needs_review')::boolean, false),
        coalesce((p_book->>'chunk_count')::int, 0),
        coalesce((p_book->>'updated_at')::bigint, 0)
    )
    on conflict (id) do update set
        title = excluded.title,
        source_file_url = excluded.source_file_url,
        is_published = excluded.is_published,
        needs_review = excluded.needs_review,
        chunk_count = excluded.chunk_count,
        updated_at = excluded.updated_at;

    delete from public.book_chunks where book_id = v_id;
    update public.book_questions
        set chunk_idx = -1, fingerprint = fingerprint || ':' || id::text
        where book_id = v_id and chunk_idx >= 0;

    insert into public.book_chunks (book_id, idx, text)
    select v_id, (c.ordinality - 1)::int, c.value
    from jsonb_array_elements_text(coalesce(p_chunks, '[]'::jsonb)) with ordinality as c(value, ordinality);
end;
$$;

revoke all on function public.book_save_source(jsonb, jsonb) from public, anon, authenticated;
grant execute on function public.book_save_source(jsonb, jsonb) to service_role;

notify pgrst, 'reload schema';
