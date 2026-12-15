create table if not exists repo (
  id bigint generated always as identity primary key,
  name text not null unique,
  capture_public_key text not null
);
create table if not exists agent_session (
  id bigint generated always as identity primary key,
  repo_id bigint not null references repo,
  external_id text not null,
  agent text not null,
  started_at timestamptz not null default now(),
  last_batch_hash text not null,
  context_epoch int not null default 0,
  last_seq bigint not null default 0,
  unique (repo_id, external_id)
);
create table if not exists capture_batch (
  hash text primary key,
  session_id bigint not null references agent_session,
  received_at timestamptz not null default now()
);
create table if not exists context_item (
  id bigint generated always as identity primary key,
  kind text not null,
  raw_hash text not null,
  norm_hash text not null,
  locator text not null,
  locator_hash text not null,
  text text not null,
  hidden_chars int not null,
  ai_risk text,
  ai_reason text,
  ai_source text,
  first_seen timestamptz not null default now(),
  unique (raw_hash, locator_hash)
);
create index if not exists context_item_norm on context_item (norm_hash);
create index if not exists context_item_locator on context_item (locator_hash);
create table if not exists context_read (
  session_id bigint not null references agent_session,
  seq bigint not null,
  item_id bigint not null references context_item,
  context_epoch int not null,
  read_at timestamptz not null,
  primary key (session_id, seq)
);
create index if not exists context_read_item on context_read (item_id);
create table if not exists agent_edit (
  id bigint generated always as identity primary key,
  repo_id bigint not null references repo,
  session_id bigint not null references agent_session,
  seq bigint not null,
  file_path text not null,
  context_epoch int not null,
  edited_at timestamptz not null,
  unique (session_id, seq)
);
create table if not exists agent_edit_line (
  edit_id bigint not null references agent_edit,
  line_hash text not null,
  primary key (edit_id, line_hash)
);
create index if not exists agent_edit_line_hash on agent_edit_line (line_hash);
create table if not exists git_commit (
  id bigint generated always as identity primary key,
  repo_id bigint not null references repo,
  sha text not null,
  patch_id text,
  subject text not null,
  on_main boolean not null default false,
  unique (repo_id, sha)
);
create index if not exists git_commit_patch on git_commit (repo_id, patch_id);
create table if not exists hunk (
  id bigint generated always as identity primary key,
  commit_id bigint not null references git_commit,
  hunk_hash text not null,
  file_path text not null,
  start_line int not null,
  diff text not null
);
create index if not exists hunk_commit on hunk (commit_id);
create index if not exists hunk_hash_idx on hunk (hunk_hash);
create table if not exists influence (
  hunk_id bigint not null references hunk,
  item_id bigint not null references context_item,
  label text not null check (label in ('READ', 'IN_CONTEXT', 'POSSIBLY_INFLUENCED')),
  matched_token text,
  primary key (hunk_id, item_id)
);
create index if not exists influence_item on influence (item_id);
create table if not exists pull_request (
  repo_id bigint not null references repo,
  number int not null,
  head_sha text not null,
  title text not null,
  files text[] not null,
  commit_shas text[] not null,
  state text not null,
  reasons text[] not null,
  reviewer text,
  approval_reason text,
  updated_at timestamptz not null default now(),
  primary key (repo_id, number, head_sha)
);
create table if not exists advisory (
  body_hash text primary key,
  advisory_id text not null,
  body text not null,
  raw_hash text not null,
  norm_hash text not null,
  locator_hash text not null,
  severity text not null,
  issued_by text not null,
  issued_at text not null,
  status text not null check (status in ('PENDING', 'VALID', 'PROOF_FAILED'))
);
create table if not exists advisory_signature (
  body_hash text not null references advisory,
  org_id text not null,
  signature text not null,
  log_index bigint,
  proof_ok boolean not null default false,
  primary key (body_hash, org_id)
);
create table if not exists outbox (
  id bigint generated always as identity primary key,
  payload text not null,
  attempts int not null default 0,
  next_attempt_at timestamptz not null default now(),
  sent_at timestamptz
);
create index if not exists outbox_unsent on outbox (next_attempt_at) where sent_at is null;
create table if not exists log_leaf (
  idx bigint primary key,
  leaf_hash text not null
);
create table if not exists recall_report (
  id bigint generated always as identity primary key,
  body_hash text not null references advisory,
  trigger text not null check (trigger in ('LOCAL_FLAG', 'PARTNER_ADVISORY')),
  created_at timestamptz not null default now(),
  duration_ms bigint not null default 0,
  unique (body_hash)
);
create table if not exists recall_finding (
  report_id bigint not null references recall_report,
  hunk_id bigint not null references hunk,
  item_id bigint not null references context_item,
  label text not null,
  matched_token text,
  match_type text not null check (match_type in ('EXACT', 'NORMALISED', 'LOCATOR')),
  primary key (report_id, hunk_id, item_id)
);
