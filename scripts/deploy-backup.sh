#!/usr/bin/env bash
# DB 백업 작업을 Cloud Run에 올립니다. 실행 시각은 Cloud Scheduler에서 정합니다.
set -euo pipefail

: "${GCP_PROJECT_ID:?}" "${BACKUP_IMAGE:?}" "${BACKUP_BUCKET:?}"

# Cloud Run은 임시 파일을 메모리에 두므로, 백업 파일과 되살린 DB가 함께 들어가게 2Gi로 잡습니다.
# 저장소가 공개라 Actions 로그도 공개됩니다. gcloud가 출력하는 주소를 가립니다.
gcloud run jobs deploy neup-db-backup \
  --project="$GCP_PROJECT_ID" \
  --region=asia-northeast3 \
  --quiet \
  --image="$BACKUP_IMAGE" \
  --service-account="neup-db-backup@$GCP_PROJECT_ID.iam.gserviceaccount.com" \
  --set-secrets="DB_URL=DB_URL:latest,DB_USERNAME=DB_USERNAME:latest,DB_PASSWORD=DB_PASSWORD:latest" \
  --set-env-vars="BACKUP_BUCKET=$BACKUP_BUCKET" \
  --tasks=1 \
  --max-retries=1 \
  --task-timeout=15m \
  --memory=2Gi \
  --cpu=1 2>&1 | sed -E 's#https://[^[:space:]]+#<주소>#g'
