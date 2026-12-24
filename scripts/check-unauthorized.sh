#!/usr/bin/env bash
# 서버가 켜져 있고 로그인 없는 요청을 막는지 확인합니다.
set -euo pipefail

readonly BASE_URL="$1"
readonly EXPECTED_RESPONSE="${2:-401 UNAUTHORIZED}"
readonly MAX_ATTEMPTS=30
readonly RETRY_DELAY_SECONDS=3

# 상태만 보면 서버에 닿기 전에 구글이 막은 403도 통과하므로, 서버가 준 오류 코드까지 봅니다.
response=000
for _ in $(seq "$MAX_ATTEMPTS"); do
  response=$(curl --silent --max-time 10 --write-out '\n%{http_code}' "$BASE_URL/api/v1/users/me" \
    | jq --raw-input --slurp --raw-output 'split("\n") | "\(.[-1]) \(.[0] | (fromjson? // {}) | objects | .code // "")"' || true)
  if [[ "$response" == "$EXPECTED_RESPONSE" ]]; then
    echo "로그인 없는 요청을 막는 것을 확인했습니다: $response"
    exit 0
  fi
  sleep "$RETRY_DELAY_SECONDS"
done

echo "로그인 없는 요청의 응답이 다릅니다. 기대: $EXPECTED_RESPONSE, 실제: $response" >&2
exit 1
