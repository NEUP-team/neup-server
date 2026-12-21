alter table users add column last_seen_reaction_id bigint not null default 0;

update users u
set last_seen_reaction_id = coalesce((select max(r.id) from reactions r where r.recipient_id = u.id), 0);
