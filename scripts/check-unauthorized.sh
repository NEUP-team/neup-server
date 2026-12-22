#!/usr/bin/env bash
# 서버가 켜져 있고 로그인 없는 요청을 401로 막는지 확인합니다.
set -euo pipefail

readonly BASE_URL="$1"
readonly MAX_ATTEMPTS=30
readonly RETRY_DELAY_SECONDS=3

status=000
for _ in $(seq "$MAX_ATTEMPTS"); do
  status=$(curl --silent --output /dev/null --max-time 10 --write-out '%{http_code}' \
    "$BASE_URL/api/v1/users/me" || true)
  if [[ "$status" == 401 ]]; then
    echo "로그인 없는 요청을 401로 막는 것을 확인했습니다."
    exit 0
  fi
  sleep "$RETRY_DELAY_SECONDS"
done

echo "로그인 없는 요청의 응답이 401이 아닙니다: $status" >&2
exit 1
