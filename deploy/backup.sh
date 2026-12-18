#!/usr/bin/env bash
# 매일 DB 덤프 → S3 backups/ (systemd 타이머 scene-backup.timer, 서버에서 root로).
# 버킷 수명 주기가 14일 뒤 지운다. 복원: deploy/README.md '백업 · 복원'
set -euo pipefail

ENV_FILE=/etc/scene/scene.env
# 접근 키 · 리전 · 버킷 이름만 읽는다
while IFS='=' read -r key value; do
  case "$key" in
    AWS_ACCESS_KEY_ID|AWS_SECRET_ACCESS_KEY|AWS_REGION|SCENE_PHOTOS_BUCKET) export "$key=$value" ;;
  esac
done < "$ENV_FILE"
: "${SCENE_PHOTOS_BUCKET:?}" "${AWS_ACCESS_KEY_ID:?}"

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
FILE="$(mktemp /var/tmp/scene-db-XXXXXX.dump)"
trap 'rm -f "$FILE"' EXIT

# btree_gist는 빼고 덤프: 복원할 DB엔 db-init이 이미 만들어 두었고, scene_app으로는 확장을 못 건드린다
docker compose -f /opt/scene/compose.yaml exec -T db pg_dump -U scene_admin -d scene -Fc --exclude-extension=btree_gist > "$FILE"
# 비어 있거나 잘린 덤프를 올리지 않는다 (pg_restore가 목차를 읽을 수 있어야 함)
docker compose -f /opt/scene/compose.yaml exec -T db pg_restore --list < "$FILE" > /dev/null

aws s3 cp "$FILE" "s3://$SCENE_PHOTOS_BUCKET/backups/scene-$STAMP.dump" --only-show-errors
echo "백업 완료: backups/scene-$STAMP.dump ($(du -h "$FILE" | cut -f1))"
