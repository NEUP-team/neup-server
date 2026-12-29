alter table hidden_contents add column violated_rule varchar(20);
alter table flagged_contents add column violated_rule varchar(20);
alter table user_violations add column violated_rule varchar(20);
alter table user_sanctions add column violated_rule varchar(20);

alter table hidden_contents add constraint ck_hidden_contents_violated_rule check (
    violated_rule in (
        'SEXUAL', 'ILLEGAL', 'ABUSE', 'SUBJECT_BASHING', 'PERSONAL_INFO', 'RIGHTS_VIOLATION', 'FALSE_INFO', 'SPAM'
    )
);
alter table flagged_contents add constraint ck_flagged_contents_violated_rule check (
    violated_rule in (
        'SEXUAL', 'ILLEGAL', 'ABUSE', 'SUBJECT_BASHING', 'PERSONAL_INFO', 'RIGHTS_VIOLATION', 'FALSE_INFO', 'SPAM'
    )
);
alter table user_violations add constraint ck_user_violations_violated_rule check (
    violated_rule in (
        'SEXUAL', 'ILLEGAL', 'ABUSE', 'SUBJECT_BASHING', 'PERSONAL_INFO', 'RIGHTS_VIOLATION', 'FALSE_INFO', 'SPAM'
    )
);
alter table user_sanctions add constraint ck_user_sanctions_violated_rule check (
    violated_rule in (
        'SEXUAL', 'ILLEGAL', 'ABUSE', 'SUBJECT_BASHING', 'PERSONAL_INFO', 'RIGHTS_VIOLATION', 'FALSE_INFO', 'SPAM'
    )
);

comment on column hidden_contents.violated_rule is '어긴 규칙(약관 제8조). status를 REMOVED로 바꾸기 전에 고름. SEXUAL: 음란, ILLEGAL: 불법, ABUSE: 욕설·비하·괴롭힘, SUBJECT_BASHING: 최애 깎아내리기, PERSONAL_INFO: 개인정보, RIGHTS_VIOLATION: 명예·저작권 침해, FALSE_INFO: 거짓 정보, SPAM: 광고·도배. SEXUAL과 ILLEGAL은 바로 이용 정지';
comment on column flagged_contents.violated_rule is '어긴 규칙(약관 제8조). status를 REMOVED로 바꾸기 전에 고름. SEXUAL: 음란, ILLEGAL: 불법, ABUSE: 욕설·비하·괴롭힘, SUBJECT_BASHING: 최애 깎아내리기, PERSONAL_INFO: 개인정보, RIGHTS_VIOLATION: 명예·저작권 침해, FALSE_INFO: 거짓 정보, SPAM: 광고·도배. SEXUAL과 ILLEGAL은 바로 이용 정지';
comment on column hidden_contents.is_sexual_or_illegal is 'violated_rule로 정해지므로 직접 고치지 않음';
comment on column flagged_contents.is_sexual_or_illegal is 'violated_rule로 정해지므로 직접 고치지 않음';
comment on column user_violations.violated_rule is '어긴 규칙. 비어 있으면 규칙을 고르는 칸이 생기기 전에 내린 것';
comment on column user_sanctions.violated_rule is '지금 단계로 올린 위반이 어긴 규칙';

-- 이유를 알리지 못하는 제재가 생기지 않게, 규칙을 고르지 않으면 내리지 못하게 합니다. 이 칸이 생기기 전에 내린 줄은 다른 칸을 고칠 수 있게 둡니다.
create function check_violated_rule() returns trigger language plpgsql as $$
declare
    was_removed boolean := tg_op = 'UPDATE' and old.status = 'REMOVED';
begin
    if new.status = 'REMOVED' and new.violated_rule is null
        and (not was_removed or old.violated_rule is not null) then
        raise exception '어긴 규칙(violated_rule)을 먼저 골라야 내릴 수 있습니다.' using errcode = 'check_violation';
    end if;
    if new.violated_rule is not null then
        new.is_sexual_or_illegal := new.violated_rule in ('SEXUAL', 'ILLEGAL');
    end if;
    return new;
end
$$;

create or replace function set_hidden_content_decided_at() returns trigger language plpgsql as $$
begin
    if tg_op = 'INSERT' or new.status <> old.status then
        new.decided_at := case when new.status = 'HIDDEN' then null else now() end;
    end if;
    if tg_op = 'UPDATE' and new.status <> old.status and new.status <> 'REMOVED' then
        new.is_sexual_or_illegal := false;
        new.violated_rule := null;
    end if;
    return new;
end
$$;

create or replace function set_flagged_content_decided_at() returns trigger language plpgsql as $$
begin
    if new.status <> old.status then
        new.decided_at := case when new.status = 'WAITING' then null else now() end;
        if new.status <> 'REMOVED' then
            new.is_sexual_or_illegal := false;
            new.violated_rule := null;
        end if;
    end if;
    return new;
end
$$;

-- 같은 때 도는 트리거는 이름 순서라, 되살리며 규칙을 지우는 decided_at 트리거보다 뒤에 돕니다.
create trigger trg_hidden_contents_violated_rule
    before insert or update of status, is_sexual_or_illegal, violated_rule on hidden_contents
    for each row execute function check_violated_rule();

create trigger trg_flagged_contents_violated_rule
    before insert or update of status, is_sexual_or_illegal, violated_rule on flagged_contents
    for each row execute function check_violated_rule();

create or replace function calculate_user_sanction(target_user_id bigint) returns integer language plpgsql as $$
declare
    violation user_violations;
    current_level integer := 0;
    last_raised_at timestamp with time zone;
    suspended_until timestamp with time zone;
    first_banned_at timestamp with time zone;
    level_rule varchar(20);
    banned_rule varchar(20);
begin
    for violation in
        select * from user_violations
        where user_id = target_user_id and canceled_at is null
        order by created_at, id
    loop
        if violation.is_sexual_or_illegal then
            if first_banned_at is null then
                first_banned_at := violation.created_at;
                banned_rule := violation.violated_rule;
            end if;
        elsif last_raised_at is null or violation.written_at > last_raised_at then
            -- 안내를 받기 전에 쓴 글을 나중에 함께 내렸다고 바로 다음 단계로 넘어가지 않게 합니다.
            current_level := current_level + 1;
            last_raised_at := violation.created_at;
            if current_level <= 2 then
                level_rule := violation.violated_rule;
            end if;
            if current_level = 2 then
                suspended_until := violation.created_at + interval '7 days';
            elsif current_level = 3 and first_banned_at is null then
                first_banned_at := violation.created_at;
                banned_rule := violation.violated_rule;
            end if;
        end if;
    end loop;

    if first_banned_at is not null then
        current_level := 3;
        level_rule := banned_rule;
    end if;
    update user_sanctions
    set level = current_level, write_suspended_until = suspended_until, banned_at = first_banned_at,
        violated_rule = level_rule
    where user_id = target_user_id;
    return current_level;
end
$$;

drop trigger trg_user_violations_apply on user_violations;
create trigger trg_user_violations_apply
    after insert or update of is_sexual_or_illegal, violated_rule, canceled_at or delete on user_violations
    for each row execute function apply_user_violation();

create or replace function apply_hidden_content_violation() returns trigger language plpgsql as $$
declare
    target hidden_contents := case when tg_op = 'DELETE' then old else new end;
    was_removed boolean := tg_op = 'UPDATE' and old.status = 'REMOVED';
begin
    if tg_op <> 'DELETE' and target.status = 'REMOVED' then
        -- 이미 내린 줄에서 규칙만 고칠 때는, 운영자가 취소해 준 위반을 되살리지 않습니다.
        insert into user_violations (
            user_id, post_id, comment_id, is_sexual_or_illegal, violated_rule, written_at
        )
        select case when target.comment_id is null then p.author_id else c.author_id end,
            p.id, target.comment_id, target.is_sexual_or_illegal, target.violated_rule,
            case when target.comment_id is null then coalesce(p.edited_at, p.created_at) else c.created_at end
        from posts p
        left join post_comments c on c.id = target.comment_id
        where p.id = target.post_id and (target.comment_id is null or c.id is not null)
        on conflict (post_id, comment_id) do update
        set is_sexual_or_illegal = excluded.is_sexual_or_illegal,
            violated_rule = excluded.violated_rule,
            written_at = excluded.written_at,
            created_at = case
                when was_removed or user_violations.canceled_at is null then user_violations.created_at
                else now()
            end,
            canceled_at = case when was_removed then user_violations.canceled_at end;
        return null;
    end if;

    -- 글이 영구로 지워지며 함께 지워지는 줄이면 되살린 것이 아니므로 위반을 그대로 둡니다.
    update user_violations set canceled_at = now()
    where post_id = target.post_id and comment_id is not distinct from target.comment_id and canceled_at is null
      and exists (select 1 from posts where id = target.post_id);
    return null;
end
$$;

drop trigger trg_hidden_contents_violation on hidden_contents;
create trigger trg_hidden_contents_violation
    after insert or update of status, is_sexual_or_illegal, violated_rule or delete on hidden_contents
    for each row execute function apply_hidden_content_violation();

create or replace function apply_flagged_content() returns trigger language plpgsql as $$
begin
    if new.status = 'REMOVED' and (
        old.status <> 'REMOVED'
        or new.is_sexual_or_illegal <> old.is_sexual_or_illegal
        or new.violated_rule is distinct from old.violated_rule
    ) then
        insert into hidden_contents (
            target_type, post_id, comment_id, target_user_id, status, content_snapshot, is_sexual_or_illegal,
            violated_rule
        )
        select new.target_type, new.post_id, new.comment_id, coalesce(c.author_id, p.author_id), 'REMOVED',
            new.content_snapshot, new.is_sexual_or_illegal, new.violated_rule
        from posts p
        left join post_comments c on c.id = new.comment_id
        where p.id = new.post_id
        on conflict (post_id, comment_id) do update
        set status = 'REMOVED', is_sexual_or_illegal = excluded.is_sexual_or_illegal,
            violated_rule = excluded.violated_rule;
    elsif new.status = 'KEPT' and old.status = 'REMOVED' then
        update hidden_contents set status = 'RESTORED'
        where post_id = new.post_id and comment_id is not distinct from new.comment_id and status = 'REMOVED';
    end if;
    return null;
end
$$;

drop trigger trg_flagged_contents_apply on flagged_contents;
create trigger trg_flagged_contents_apply
    after update of status, is_sexual_or_illegal, violated_rule on flagged_contents
    for each row execute function apply_flagged_content();
