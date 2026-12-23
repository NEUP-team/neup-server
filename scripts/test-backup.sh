#!/usr/bin/env bash
# 백업 이미지를 임시 DB와 가짜 저장소로 돌려, 되살아나는지와 실패를 알리는지 확인합니다.
set -euo pipefail

cd "$(dirname "$0")/.."

readonly IMAGE=neup-db-backup
readonly SOURCE=neup-backup-source
readonly RESTORED=neup-backup-restored
readonly DB_PORT=55432
readonly STORAGE_PORT=58080
readonly PASSWORD=test-only-password
SAVE_DIR="$(mktemp -d)"
readonly SAVE_DIR
storage_pid=""

cleanup() {
  docker rm --force "$SOURCE" "$RESTORED" >/dev/null 2>&1 || true
  [[ -z "$storage_pid" ]] || kill "$storage_pid" || true
  rm -rf "$SAVE_DIR"
}
trap cleanup EXIT

fail() {
  echo "실패: $1" >&2
  exit 1
}

start_database() {
  docker run --detach --name "$1" --publish "$2" --env POSTGRES_PASSWORD="$PASSWORD" postgres:17-alpine >/dev/null
  for _ in $(seq 60); do
    # 처음 켤 때 잠깐 뜨는 준비용 서버는 TCP를 받지 않으므로 TCP로 확인합니다.
    if docker exec "$1" pg_isready --quiet --host=127.0.0.1; then return; fi
    sleep 0.5
  done
  fail "$1 DB가 켜지지 않았습니다."
}

query() {
  docker exec --interactive "$1" psql --username=postgres --no-psqlrc --quiet --tuples-only --no-align \
    --set=ON_ERROR_STOP=1 --command="$2"
}

run_backup() {
  docker run --rm --network host \
    --env DB_URL="jdbc:postgresql://127.0.0.1:$DB_PORT/postgres?sslmode=require&prepareThreshold=0" \
    --env DB_USERNAME=postgres --env DB_PASSWORD="$PASSWORD" --env DB_SSL_MODE=disable \
    --env BACKUP_BUCKET=backups \
    --env METADATA_URL="http://127.0.0.1:$STORAGE_PORT" --env STORAGE_URL="http://127.0.0.1:$STORAGE_PORT" \
    "$@" "$IMAGE" 2>&1
}

expect_failure() {
  local name="$1" expected="$2" output
  shift 2
  if output=$(run_backup "$@"); then fail "$name: 백업이 성공으로 끝났습니다."; fi
  grep --quiet --fixed-strings "$expected" <<<"$output" || fail "$name: 다른 이유로 실패했습니다. $output"
  if grep --quiet --fixed-strings "$PASSWORD" <<<"$output"; then fail "$name: 로그에 비밀번호가 있습니다."; fi
  echo "통과: $name"
}

docker build --quiet --tag "$IMAGE" backup >/dev/null
python3 scripts/fake-storage.py "$STORAGE_PORT" "$SAVE_DIR" &
storage_pid=$!
start_database "$SOURCE" "127.0.0.1:$DB_PORT:5432"

expect_failure "테이블이 없는 DB" "users 테이블이 없습니다"

for migration in $(printf '%s\n' src/main/resources/db/migration/V*.sql | sort --version-sort); do
  docker exec --interactive "$SOURCE" psql --username=postgres --quiet --set=ON_ERROR_STOP=1 <"$migration" >/dev/null
done
query "$SOURCE" "
  insert into users (provider, provider_user_id, nickname, created_at)
    values ('GOOGLE', '1', '늪지기', now()), ('KAKAO', '2', null, now());
  insert into posts (author_id, subject_name, category, reason, created_at)
    values (1, '한글 최애 🎤', 'IDOL', '무대에 빠졌어요', now());
  insert into refresh_tokens (user_id, token_hash, expires_at, created_at)
    values (1, 'secret-hash', now(), now());"

output=$(run_backup) || fail "정상 백업이 실패했습니다. $output"
grep --quiet "되살리기를 확인했습니다: 사용자 2명, 소개 글 1개" <<<"$output" || fail "정상 백업의 출력이 다릅니다. $output"
if grep --quiet --extended-regexp "$PASSWORD|늪지기|test-token" <<<"$output"; then fail "로그에 비밀 값이나 개인정보가 있습니다."; fi
dump=$(find "$SAVE_DIR" -name 'neup-*.dump')
[[ -s "$dump" ]] || fail "저장된 백업이 없습니다."

start_database "$RESTORED" 127.0.0.1::5432
docker exec --interactive "$RESTORED" pg_restore --username=postgres --dbname=postgres \
  --no-owner --no-privileges --clean --if-exists --exit-on-error <"$dump"
[[ "$(query "$RESTORED" "select subject_name from posts")" == "한글 최애 🎤" ]] || fail "소개 글이 되살아나지 않았습니다."
[[ "$(query "$RESTORED" "select count(*) from refresh_tokens")" == 0 ]] || fail "로그인 토큰이 백업에 들어갔습니다."
query "$RESTORED" "insert into users (provider, provider_user_id, created_at) values ('GOOGLE', '3', now())"
[[ "$(query "$RESTORED" "select max(id) from users")" == 3 ]] || fail "번호가 이어지지 않습니다."
echo "통과: 백업하고 다른 DB에 되살리기"

expect_failure "틀린 DB 비밀번호" "password authentication failed" --env DB_PASSWORD=wrong
expect_failure "암호화하지 않는 DB" "server does not support SSL" --env DB_SSL_MODE=require
expect_failure "저장소 권한 없음" "403" --env BACKUP_BUCKET=denied
expect_failure "저장 중 깨진 백업" "저장된 백업이 만든 백업과 다릅니다" --env BACKUP_BUCKET=broken

query "$SOURCE" "create schema other; create type other.mood as enum ('good'); alter table posts add column mood other.mood"
expect_failure "되살릴 수 없는 백업" "pg_restore: error"
