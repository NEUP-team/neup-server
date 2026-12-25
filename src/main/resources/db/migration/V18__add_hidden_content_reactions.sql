alter table reactions drop constraint ck_reactions_type;
alter table reactions drop constraint ck_reactions_comment;
alter table reactions drop constraint ck_reactions_not_self;

alter table reactions add constraint ck_reactions_type check (
    type in ('THANKS', 'COMMENT', 'POST_HIDDEN', 'POST_RESTORED', 'COMMENT_HIDDEN', 'COMMENT_RESTORED')
);
alter table reactions add constraint ck_reactions_comment check (
    (type in ('COMMENT', 'COMMENT_HIDDEN', 'COMMENT_RESTORED')) = (comment_id is not null)
);
-- 숨김·되살림 알림은 보낸 사람이 없어 받는 사람 자신을 넣습니다.
alter table reactions add constraint ck_reactions_actor check (
    (type in ('THANKS', 'COMMENT')) = (recipient_id <> actor_id)
);

create or replace function apply_hidden_content() returns trigger language plpgsql as $$
declare
    target hidden_contents := case when tg_op = 'DELETE' then old else new end;
    should_hide boolean := tg_op <> 'DELETE' and target.status <> 'RESTORED';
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
            update posts set comment_count = comment_count + case when should_hide then -1 else 1 end
            where id = target.post_id;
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
