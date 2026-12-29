alter table users add column nickname_changed_at timestamp with time zone;

comment on column users.nickname_changed_at is '닉네임을 마지막으로 바꾼 시각. 처음 정한 것은 세지 않음. 비우면 바로 다시 바꿀 수 있음';
