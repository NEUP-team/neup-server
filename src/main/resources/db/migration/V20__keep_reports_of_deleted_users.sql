-- 신고한 사람이 완전히 지워져도 신고 수가 줄지 않게, 신고는 남기고 신고한 사람만 비웁니다.
alter table reports alter column reporter_id drop not null;
alter table reports drop constraint reports_reporter_id_fkey;
alter table reports add constraint reports_reporter_id_fkey
    foreign key (reporter_id) references users (id) on delete set null;

comment on column reports.reporter_id is '신고한 사람. 탈퇴해 완전히 지워졌으면 비어 있음';

create index idx_posts_deleted_at on posts (deleted_at) where deleted_at is not null;
create index idx_users_withdrawn_at on users (withdrawn_at) where withdrawn_at is not null;
