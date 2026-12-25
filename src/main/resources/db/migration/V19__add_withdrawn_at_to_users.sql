alter table users add column withdrawn_at timestamp with time zone;

comment on column users.withdrawn_at is '탈퇴한 시각. 직접 고치면 덕분에 빠진 사람 수와 댓글 수가 어긋나므로, 되돌릴 때는 그 사람이 다시 로그인하게 함';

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
