-- 대소문자만 다른 닉네임으로 다른 사람을 흉내 내지 못하게 합니다.
alter table users drop constraint uk_users_nickname;

create unique index uk_users_nickname_lower on users (lower(nickname));
