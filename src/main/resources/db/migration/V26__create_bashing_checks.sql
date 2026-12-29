-- 서버가 여러 대여도 한도를 함께 세도록 DB에 둡니다. 날짜는 한국 시각입니다.
create table bashing_check_user_usages (
    user_id bigint not null references users (id) on delete cascade,
    used_on date not null,
    checks integer not null,
    primary key (user_id, used_on)
);

create index idx_bashing_check_user_usages_used_on on bashing_check_user_usages (used_on);

create table bashing_check_usages (
    used_on date primary key,
    checks integer not null
);

comment on column bashing_check_usages.checks is '그날 AI 비난 검사에 보낸 글과 댓글 수';
comment on column blocked_contents.reasons is '걸린 금칙어 종류, Google 점수, AI 비난 판단';
comment on column flagged_contents.is_fully_checked is 'false면 금칙어, Google, AI 비난 검사 중 하나라도 하지 못하고 올린 것';
