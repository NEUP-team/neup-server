-- 닉네임 없이 가입한 계정에만 임의 닉네임을 붙입니다. 이미 정한 닉네임은 바꾸지 않습니다.
do $$
declare
    adjectives constant text[] := array[
        '포근한', '느긋한', '다정한', '씩씩한', '수줍은', '용감한', '상냥한', '명랑한', '차분한', '엉뚱한'
    ];
    nouns constant text[] := array[
        '수달', '고래', '여우', '토끼', '다람쥐', '고양이', '강아지', '펭귄', '부엉이', '거북이'
    ];
    target_id bigint;
    is_filled boolean;
begin
    for target_id in select id from users where nickname is null loop
        is_filled := false;
        for attempt in 1..20 loop
            begin
                update users
                set nickname = adjectives[1 + floor(random() * 10)::int]
                        || nouns[1 + floor(random() * 10)::int]
                        || (1000 + floor(random() * 9000)::int),
                    has_temporary_nickname = true
                where id = target_id and nickname is null;
                is_filled := true;
                exit;
            exception when unique_violation then
                -- 다른 사람이 쓰는 닉네임을 뽑았으므로 다시 만듭니다.
            end;
        end loop;
        if not is_filled then
            raise exception '겹치지 않는 임의 닉네임을 만들지 못했습니다.';
        end if;
    end loop;
end
$$;
