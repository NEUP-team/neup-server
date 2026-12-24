-- 이미 닉네임을 정한 사람은 기본값 그대로 직접 정한 것으로 남아, 기존 줄을 고치지 않습니다.
alter table users add column has_temporary_nickname boolean not null default false;
