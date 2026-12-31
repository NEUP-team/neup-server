#!/usr/bin/env bash
# 새 버전을 사용자 요청 없이 먼저 띄워 확인하고, 통과했을 때만 요청을 넘깁니다.
set -euo pipefail

: "${GCP_PROJECT_ID:?}" "${FRONT_URL:?}" "${IMAGE:?}"

readonly MAX_INSTANCES="${MAX_INSTANCES:-2}"
readonly PROXY_REQUIRED="${PROXY_REQUIRED:-false}"
readonly PURGE_ENABLED="${PURGE_ENABLED:-false}"
readonly CONSENT_ENFORCED="${CONSENT_ENFORCED:-false}"
readonly GOOGLE_CHECK_ENABLED="${GOOGLE_CHECK_ENABLED:-false}"
readonly GOOGLE_CHECK_MAX_UNITS_PER_DAY="${GOOGLE_CHECK_MAX_UNITS_PER_DAY:-1500}"
readonly AI_CHECK_ENABLED="${AI_CHECK_ENABLED:-false}"
readonly AI_CHECK_BLOCK_ENABLED="${AI_CHECK_BLOCK_ENABLED:-false}"
readonly AI_CHECK_ORGANIZATION_ID="${AI_CHECK_ORGANIZATION_ID:-}"
readonly AI_CHECK_FEDERATION_RULE_ID="${AI_CHECK_FEDERATION_RULE_ID:-}"
readonly AI_CHECK_MAX_PER_DAY="${AI_CHECK_MAX_PER_DAY:-1000}"
readonly LINK_CHECK_ENABLED="${LINK_CHECK_ENABLED:-false}"
readonly LINK_CHECK_MAX_PER_DAY="${LINK_CHECK_MAX_PER_DAY:-3000}"
readonly SENTRY_ENVIRONMENT="${SENTRY_ENVIRONMENT:-production}"
readonly SENTRY_RELEASE="${IMAGE##*:}"

readonly SERVICE=neup-server
readonly REGION=asia-northeast3
readonly CANDIDATE_TAG=candidate
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
readonly SCRIPT_DIR
readonly SECRET_NAMES=(
  DB_URL DB_USERNAME DB_PASSWORD
  GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET
  KAKAO_CLIENT_ID KAKAO_CLIENT_SECRET
  AUTH_TOKEN_SECRET
  PROXY_SECRET
  SENTRY_DSN
)

# 프록시만 받는 서버는 직접 온 확인 요청을 403으로 막습니다.
expected_response="401 UNAUTHORIZED"
if [[ "$PROXY_REQUIRED" == true ]]; then
  expected_response="403 FORBIDDEN"
fi
readonly expected_response

# 저장소가 공개라 Actions 로그도 공개됩니다. gcloud가 출력하는 서버 주소를 가립니다.
run_gcloud() {
  gcloud "$@" --project="$GCP_PROJECT_ID" --quiet 2>&1 | sed -E 's#https://[^[:space:]]+#<주소>#g'
}

service_json() {
  gcloud run services describe "$SERVICE" --project="$GCP_PROJECT_ID" --region="$REGION" --format=json
}

secrets=""
for name in "${SECRET_NAMES[@]}"; do
  secrets+="${secrets:+,}$name=$name:latest"
done

# Supabase Session pooler의 기본 연결 상한이 15개라, 배포 중 인스턴스가 네 개까지 겹쳐도 넘지 않게 3개로 둡니다.
deploy_args=(
  --image="$IMAGE"
  --region="$REGION"
  --service-account="neup-server-runtime@$GCP_PROJECT_ID.iam.gserviceaccount.com"
  --set-secrets="$secrets"
  --set-env-vars="FRONT_URL=$FRONT_URL,PROXY_REQUIRED=$PROXY_REQUIRED,PURGE_ENABLED=$PURGE_ENABLED,CONSENT_ENFORCED=$CONSENT_ENFORCED,GOOGLE_CHECK_ENABLED=$GOOGLE_CHECK_ENABLED,GOOGLE_CHECK_MAX_UNITS_PER_DAY=$GOOGLE_CHECK_MAX_UNITS_PER_DAY,AI_CHECK_ENABLED=$AI_CHECK_ENABLED,AI_CHECK_BLOCK_ENABLED=$AI_CHECK_BLOCK_ENABLED,AI_CHECK_ORGANIZATION_ID=$AI_CHECK_ORGANIZATION_ID,AI_CHECK_FEDERATION_RULE_ID=$AI_CHECK_FEDERATION_RULE_ID,AI_CHECK_MAX_PER_DAY=$AI_CHECK_MAX_PER_DAY,LINK_CHECK_ENABLED=$LINK_CHECK_ENABLED,LINK_CHECK_MAX_PER_DAY=$LINK_CHECK_MAX_PER_DAY,SENTRY_ENVIRONMENT=$SENTRY_ENVIRONMENT,SENTRY_RELEASE=$SENTRY_RELEASE,SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3"
  --min-instances=0
  --max-instances="$MAX_INSTANCES"
  --concurrency=40
  --memory=512Mi
  --cpu=1
  --cpu-boost
  --timeout=30s
  --allow-unauthenticated
)

existing=$(gcloud run services list --project="$GCP_PROJECT_ID" --region="$REGION" \
  --filter="metadata.name=$SERVICE" --format='value(metadata.name)')

if [[ -z "$existing" ]]; then
  # 서비스를 처음 만들 때는 요청을 받지 않는 배포를 할 수 없습니다.
  run_gcloud run deploy "$SERVICE" "${deploy_args[@]}"
  url=$(service_json | jq -er '.status.url')
  "$SCRIPT_DIR/check-unauthorized.sh" "$url" "$expected_response"
  exit 0
fi

run_gcloud run deploy "$SERVICE" "${deploy_args[@]}" --no-traffic --tag="$CANDIDATE_TAG"
candidate_url=$(service_json | jq -er --arg tag "$CANDIDATE_TAG" '.status.traffic[] | select(.tag == $tag) | .url')
"$SCRIPT_DIR/check-unauthorized.sh" "$candidate_url" "$expected_response"
run_gcloud run services update-traffic "$SERVICE" --region="$REGION" --to-latest
run_gcloud run services update-traffic "$SERVICE" --region="$REGION" --remove-tags="$CANDIDATE_TAG"
