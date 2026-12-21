create table post_thanks (
    post_id bigint not null references posts (id) on delete cascade,
    user_id bigint not null references users (id) on delete cascade,
    created_at timestamp with time zone not null,
    primary key (post_id, user_id)
);

create index idx_post_thanks_user_id on post_thanks (user_id);
