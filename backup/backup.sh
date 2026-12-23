#!/usr/bin/env bash
# 운영 DB를 비공개 저장소에 백업하고, 이 컨테이너 안의 임시 DB에 되살려 확인합니다.
set -euo pipefail

: "${DB_URL:?}" "${DB_USERNAME:?}" "${DB_PASSWORD:?}" "${BACKUP_BUCKET:?}"

readonly METADATA_URL="${METADATA_URL:-http://metadata.google.internal}"
readonly STORAGE_URL="${STORAGE_URL:-https://storage.googleapis.com}"
readonly TOKEN_PATH=computeMetadata/v1/instance/service-accounts/default/token
readonly TABLES_SQL="select tablename from pg_tables where schemaname = 'public' order by tablename"

umask 077
WORK_DIR="$(mktemp -d)"
readonly WORK_DIR
readonly DUMP_FILE="$WORK_DIR/neup.dump"
readonly CHECK_DATA_DIR="$WORK_DIR/data"

cleanup() {
  if [[ -f "$CHECK_DATA_DIR/postmaster.pid" ]]; then
    pg_ctl --pgdata="$CHECK_DATA_DIR" --mode=immediate --silent stop || true
  fi
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

# DB_URL은 서버와 같은 JDBC 주소입니다. 자바 드라이버만 아는 옵션은 psql이 거절하므로 떼어 냅니다.
database_url="${DB_URL#jdbc:}"
database_url="${database_url%%\?*}"

run_on_source() {
  PGUSER="$DB_USERNAME" PGPASSWORD="$DB_PASSWORD" PGSSLMODE="${DB_SSL_MODE:-require}" \
    PGCONNECT_TIMEOUT=15 "$@"
}

run_on_check() {
  PGHOST="$WORK_DIR" PGUSER=postgres PGDATABASE=postgres "$@"
}

echo "백업을 시작합니다."
source_tables=$(run_on_source psql --no-psqlrc --tuples-only --no-align --dbname="$database_url" --command="$TABLES_SQL")
if ! grep -qx users <<<"$source_tables"; then
  echo "운영 DB에 users 테이블이 없습니다." >&2
  exit 1
fi

# 로그인 토큰은 되살릴 필요가 없어 백업에 남기지 않습니다. 되살린 뒤에는 모두 다시 로그인합니다.
run_on_source pg_dump --dbname="$database_url" --format=custom --schema=public \
  --no-owner --no-privileges --exclude-table-data=public.refresh_tokens \
  --lock-wait-timeout=30s --file="$DUMP_FILE"

# 되살리기 확인이 메모리 부족 등으로 끝나지 못해도 백업은 남도록 먼저 올립니다.
token=$(curl --silent --show-error --fail --max-time 10 --header 'Metadata-Flavor: Google' \
  "$METADATA_URL/$TOKEN_PATH" | jq -er '.access_token')
object_name="neup-$(date -u +%Y%m%dT%H%M%SZ).dump"
uploaded_md5=$(curl --silent --show-error --fail --max-time 300 --request POST \
  --config - --header 'Content-Type: application/octet-stream' --upload-file "$DUMP_FILE" \
  "$STORAGE_URL/upload/storage/v1/b/$BACKUP_BUCKET/o?uploadType=media&ifGenerationMatch=0&name=$object_name" \
  <<<"header = \"Authorization: Bearer $token\"" | jq -er '.md5Hash')
local_md5=$(md5sum "$DUMP_FILE" | cut -d " " -f 1 | xxd -r -p | base64)
if [[ "$uploaded_md5" != "$local_md5" ]]; then
  echo "저장된 백업이 만든 백업과 다릅니다: $object_name" >&2
  exit 1
fi
echo "백업을 저장했습니다: $object_name ($(stat -c %s "$DUMP_FILE")바이트)"

initdb --pgdata="$CHECK_DATA_DIR" --username=postgres --auth=trust --encoding=UTF8 --no-sync >/dev/null
pg_ctl --pgdata="$CHECK_DATA_DIR" --silent --wait --log="$WORK_DIR/check.log" \
  --options="-c listen_addresses='' -c unix_socket_directories='$WORK_DIR' -c fsync=off" start
run_on_check pg_restore --dbname=postgres --no-owner --no-privileges --clean --if-exists --exit-on-error "$DUMP_FILE"

restored_tables=$(run_on_check psql --no-psqlrc --tuples-only --no-align --command="$TABLES_SQL")
if [[ "$restored_tables" != "$source_tables" ]]; then
  echo "되살린 DB의 테이블이 운영 DB와 다릅니다: $object_name" >&2
  exit 1
fi
restored_rows=$(run_on_check psql --no-psqlrc --tuples-only --no-align --command="select
  (select count(*) from users) || '명, 소개 글 ' || (select count(*) from posts) || '개'")
echo "되살리기를 확인했습니다: 사용자 $restored_rows"
