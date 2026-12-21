alter table refresh_tokens add column used_at timestamp with time zone;

create index idx_refresh_tokens_used_at on refresh_tokens (used_at);
