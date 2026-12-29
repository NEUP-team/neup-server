create table user_terms_agreements (
    user_id bigint not null references users (id) on delete cascade,
    terms_version integer not null,
    agreed_at timestamp with time zone not null,
    primary key (user_id, terms_version)
);

comment on table user_terms_agreements is '이용약관에 동의한 기록. 판마다 한 줄이고, 다시 동의해도 처음 시각을 그대로 둠';

create table user_consents (
    user_id bigint primary key references users (id) on delete cascade,
    over_14_confirmed_at timestamp with time zone not null,
    is_analytics_agreed boolean not null,
    analytics_agreed_at timestamp with time zone,
    analytics_decided_at timestamp with time zone not null,
    constraint ck_user_consents_analytics_agreed_at check (not is_analytics_agreed or analytics_agreed_at is not null)
);

comment on table user_consents is '만 14세 이상 확인과 이용 기록 선택 동의. 줄이 없으면 아직 동의 화면을 거치지 않은 사람';
comment on column user_consents.over_14_confirmed_at is '만 14세 이상이라고 처음 확인한 시각';
comment on column user_consents.analytics_agreed_at is '이용 기록에 마지막으로 동의한 시각. 나중에 꺼도 지우지 않고, 동의한 적이 없으면 비어 있음';
comment on column user_consents.analytics_decided_at is '이용 기록 동의를 마지막으로 고르거나 바꾼 시각';
