create table if not exists log_entry (
  idx bigint primary key,
  org_id text not null,
  signature text not null,
  body text not null,
  leaf_hash text not null unique,
  added_at timestamptz not null default now()
);
