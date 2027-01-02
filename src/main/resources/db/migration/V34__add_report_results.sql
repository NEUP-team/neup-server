create index idx_reports_reporter_id_id on reports (reporter_id, id);

alter table reports add column status varchar(10) not null default 'WAITING';
alter table reports add column decided_at timestamp with time zone;
alter table reports add constraint ck_reports_status check (status in ('WAITING', 'KEPT', 'REMOVED'));

comment on column reports.status is '신고한 사람에게 보이는 결과. hidden_contents의 status를 정하면 함께 바뀌므로 직접 고치지 않음. WAITING: 확인 중, KEPT: 문제없음, REMOVED: 조치함';
comment on column reports.decided_at is '결과가 정해진 시각';

-- 5명보다 적게 신고된 것도 운영자가 같은 표에서 결과를 정하도록, 숨기지 않고 확인만 기다리는 상태를 더합니다.
alter table hidden_contents drop constraint ck_hidden_contents_status;
alter table hidden_contents add constraint ck_hidden_contents_status check (
    status in ('WAITING', 'HIDDEN', 'RESTORED', 'REMOVED')
);

comment on table hidden_contents is '신고된 글과 댓글마다 한 줄. WAITING과 HIDDEN이 아직 확인하지 않은 것';
comment on column hidden_contents.status is 'WAITING: 신고됐지만 숨기지 않고 확인 전, HIDDEN: 숨기고 확인 전, RESTORED: 문제없음(숨겼으면 되살림), REMOVED: 확인하고 내림(지우지 않고 계속 숨김. 쓴 사람의 제재 단계가 올라감). RESTORED나 REMOVED로 바꾸면 신고한 사람에게 결과를 알림';
comment on column hidden_contents.report_count is '마지막으로 정한 뒤의 신고 수. 숨긴 것은 자동 숨김에 센 신고만 셈';
comment on column hidden_contents.report_reasons is 'report_count에 센 신고의 사유와 수';
comment on column hidden_contents.decided_at is '문제없음으로 두거나 내린 시각. 이 시각 다음의 신고만 자동 숨김에 다시 셈';

-- 문제없다고 정한 뒤 새 신고가 와 다시 WAITING이 되어도, 이미 확인한 신고를 자동 숨김에 다시 세지 않게 decided_at을 남깁니다.
create or replace function set_hidden_content_decided_at() returns trigger language plpgsql as $$
begin
    if tg_op = 'INSERT' or new.status <> old.status then
        new.decided_at := case
            when new.status = 'HIDDEN' then null
            when new.status = 'WAITING' then new.decided_at
            else now()
        end;
    end if;
    if tg_op = 'UPDATE' and new.status <> old.status and new.status <> 'REMOVED' then
        new.is_sexual_or_illegal := false;
        new.violated_rule := null;
    end if;
    return new;
end
$$;

create or replace function apply_hidden_content() returns trigger language plpgsql as $$
declare
    target hidden_contents := case when tg_op = 'DELETE' then old else new end;
    should_hide boolean := tg_op <> 'DELETE' and target.status in ('HIDDEN', 'REMOVED');
    new_hidden_at timestamp with time zone := case when should_hide then now() end;
    recipient bigint;
begin
    if target.target_type = 'POST' then
        update posts set hidden_at = new_hidden_at
        where id = target.post_id and (hidden_at is null) = should_hide
        returning author_id into recipient;
    else
        update post_comments set hidden_at = new_hidden_at
        where id = target.comment_id and post_id = target.post_id and (hidden_at is null) = should_hide
        returning author_id into recipient;
        if recipient is not null then
            -- 탈퇴한 사람의 댓글은 탈퇴할 때 이미 댓글 수에서 뺐고, 되돌릴 때 숨기지 않은 것만 다시 더합니다.
            update posts set comment_count = comment_count + case when should_hide then -1 else 1 end
            where id = target.post_id
              and exists (select 1 from users where id = recipient and withdrawn_at is null);
        end if;
    end if;

    -- 글이 영구로 지워지며 함께 지워지는 줄이면 posts에 글이 없어 알림을 만들지 않습니다.
    insert into reactions (recipient_id, actor_id, post_id, type, comment_id, created_at)
    select recipient, recipient, p.id,
        target.target_type || case when should_hide then '_HIDDEN' else '_RESTORED' end,
        target.comment_id, now()
    from posts p
    where p.id = target.post_id and recipient is not null;
    return null;
end
$$;

alter table reactions alter column type type varchar(30);
alter table reactions add column report_id bigint references reports (id) on delete cascade;
alter table reactions add constraint uk_reactions_report_id unique (report_id);

alter table reactions drop constraint ck_reactions_type;
alter table reactions add constraint ck_reactions_type check (
    type in (
        'THANKS', 'COMMENT', 'POST_HIDDEN', 'POST_RESTORED', 'COMMENT_HIDDEN', 'COMMENT_RESTORED',
        'WARNED', 'WRITE_SUSPENDED',
        'POST_REPORT_REMOVED', 'POST_REPORT_KEPT', 'COMMENT_REPORT_REMOVED', 'COMMENT_REPORT_KEPT'
    )
);
alter table reactions add constraint ck_reactions_report check (
    (type in ('POST_REPORT_REMOVED', 'POST_REPORT_KEPT', 'COMMENT_REPORT_REMOVED', 'COMMENT_REPORT_KEPT'))
        = (report_id is not null)
);

create function report_status_of(hidden_content_status varchar) returns varchar language sql immutable as $$
    select case hidden_content_status when 'REMOVED' then 'REMOVED' when 'RESTORED' then 'KEPT' end
$$;

-- 이미 정해진 것은 알림 없이 결과만 채웁니다.
update reports r set status = report_status_of(h.status), decided_at = h.decided_at
from hidden_contents h
where h.post_id = r.post_id and h.comment_id is not distinct from r.comment_id
  and (h.status = 'REMOVED' or (h.status = 'RESTORED' and r.created_at <= h.decided_at));

-- 운영자가 결정을 고치면 새 알림을 만들지 않고 이미 보낸 알림의 결과만 바꿔, 목록과 새 소식이 늘 같은 결과를 보이게 합니다.
create function apply_report_result() returns trigger language plpgsql as $$
declare
    new_status varchar := report_status_of(new.status);
begin
    if new_status is null or (tg_op = 'UPDATE' and new.status = old.status) then
        return null;
    end if;
    with decided as (
        update reports set status = new_status, decided_at = now()
        where post_id = new.post_id and comment_id is not distinct from new.comment_id and status <> new_status
        returning id, reporter_id
    )
    insert into reactions (recipient_id, actor_id, post_id, type, report_id, created_at)
    select reporter_id, reporter_id, new.post_id, new.target_type || '_REPORT_' || new_status, id, now()
    from decided
    where reporter_id is not null
    on conflict (report_id) do update set type = excluded.type;
    return null;
end
$$;

create trigger trg_hidden_contents_report_result
    after insert or update of status on hidden_contents
    for each row execute function apply_report_result();

-- 이 기능이 생기기 전에 들어와 아직 확인하지 않은 신고도 확인 목록에 넣습니다.
insert into hidden_contents (
    target_type, post_id, comment_id, target_user_id, status, report_count, report_reasons, content_snapshot, created_at
)
select target_type, post_id, comment_id, max(target_user_id), 'WAITING', sum(reason_count),
    string_agg(reason || ' ' || reason_count, ', ' order by reason_count desc, reason),
    (array_agg(last_snapshot order by last_id desc))[1], min(first_created_at)
from (
    select r.target_type, r.post_id, r.comment_id, r.reason, max(r.target_user_id) as target_user_id,
        count(*) as reason_count, max(r.id) as last_id, min(r.created_at) as first_created_at,
        (array_agg(r.content_snapshot order by r.id desc))[1] as last_snapshot
    from reports r
    join posts p on p.id = r.post_id and p.deleted_at is null
    where r.status = 'WAITING'
    group by r.target_type, r.post_id, r.comment_id, r.reason
) by_reason
group by target_type, post_id, comment_id
on conflict (post_id, comment_id) do nothing;
