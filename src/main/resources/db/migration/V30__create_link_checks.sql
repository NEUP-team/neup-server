-- 서버가 여러 대여도 한도를 함께 세도록 DB에 둡니다. 날짜는 한국 시각입니다.
create table link_check_user_usages (
    user_id bigint not null references users (id) on delete cascade,
    used_on date not null,
    links integer not null,
    primary key (user_id, used_on)
);

create index idx_link_check_user_usages_used_on on link_check_user_usages (used_on);

create table link_check_usages (
    used_on date primary key,
    links integer not null
);

comment on column link_check_usages.links is '그날 Google Web Risk에 물어본 주소 수';
comment on column blocked_contents.reasons is '걸린 금칙어 종류, Google 점수, AI 판단, 위험한 링크 의심 종류';
comment on column flagged_contents.reasons is '걸린 이유. 확인하기 전에 고쳐 다시 걸리면 앞 이유도 함께 남음';
comment on column flagged_contents.is_fully_checked is 'false면 금칙어, Google, AI, 링크 검사 중 하나라도 하지 못하고 올린 것';
