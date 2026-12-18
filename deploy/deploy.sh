#!/usr/bin/env bash
# 운영 배포: 맥에서 이미지 두 개(arm64)를 빌드해 ECR에 올리고, SSM으로 서버에서 바꿔 띄운다.
#
#   deploy/deploy.sh               지금 커밋(HEAD)을 빌드해 배포
#   deploy/deploy.sh --tag <태그>  이미 올린 태그로 배포 (되돌리기)
#
# 설정은 레포 밖 ~/.config/scene/deploy.env (계정 ID · 서버 ID는 레포에 두지 않는다):
#   AWS_PROFILE=scene  AWS_REGION=ap-northeast-2
#   REGISTRY=<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com  INSTANCE_ID=i-…
set -euo pipefail

CONFIG="${SCENE_DEPLOY_CONFIG:-$HOME/.config/scene/deploy.env}"
[[ -f "$CONFIG" ]] || { echo "설정 파일 없음: $CONFIG" >&2; exit 1; }
# shellcheck disable=SC1090
source "$CONFIG"
: "${AWS_PROFILE:?}" "${AWS_REGION:?}" "${REGISTRY:?}" "${INSTANCE_ID:?}"
export AWS_PROFILE AWS_REGION

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

TAG=""
if [[ "${1:-}" == "--tag" ]]; then
  TAG="${2:?태그를 주세요}"
else
  if ! git diff --quiet || ! git diff --cached --quiet; then
    echo "커밋하지 않은 변경이 있습니다. 커밋한 것만 배포합니다." >&2
    exit 1
  fi
  TAG="$(git rev-parse --short=12 HEAD)"

  echo "== ECR 로그인"
  aws ecr get-login-password | docker login --username AWS --password-stdin "$REGISTRY"

  echo "== 백엔드 이미지 $TAG"
  docker buildx build --platform linux/arm64 -t "$REGISTRY/scene-backend:$TAG" --push backend

  echo "== 웹 빌드"
  (cd app && npm run build:web:prod)
  if ! grep -rq "api.thescene.co.kr" app/dist || grep -rq "localhost:8080" app/dist; then
    echo "웹 번들의 서버 주소가 운영 주소가 아닙니다 (EXPO_PUBLIC_API_URL)" >&2
    exit 1
  fi

  echo "== 웹 이미지 $TAG"
  docker buildx build --platform linux/arm64 -f deploy/web.Dockerfile -t "$REGISTRY/scene-web:$TAG" --push .
fi

echo "== 서버에서 $TAG 로 교체"
COMPOSE_B64="$(base64 < deploy/compose.yaml | tr -d '\n')"
REMOTE=$(cat <<SCRIPT
set -euo pipefail
mkdir -p /opt/scene
echo '$COMPOSE_B64' | base64 -d > /opt/scene/compose.yaml
printf 'REGISTRY=%s\nAPP_TAG=%s\nWEB_TAG=%s\n' '$REGISTRY' '$TAG' '$TAG' > /opt/scene/.env
aws ecr get-login-password --region '$AWS_REGION' | docker login --username AWS --password-stdin '$REGISTRY'
cd /opt/scene
docker compose pull
docker compose up -d --remove-orphans
for i in \$(seq 1 60); do
  if curl -fsS http://127.0.0.1:8080/actuator/health; then echo; echo OK; docker image prune -f >/dev/null; exit 0; fi
  sleep 3
done
docker compose logs --tail 80 app
exit 1
SCRIPT
)
PARAMS="$(python3 -c 'import json,sys; print(json.dumps({"commands": sys.stdin.read().splitlines()}))' <<<"$REMOTE")"

COMMAND_ID="$(aws ssm send-command --instance-ids "$INSTANCE_ID" --document-name AWS-RunShellScript \
  --comment "scene deploy $TAG" --timeout-seconds 600 --parameters "$PARAMS" \
  --query Command.CommandId --output text)"

aws ssm wait command-executed --command-id "$COMMAND_ID" --instance-id "$INSTANCE_ID" || true
aws ssm get-command-invocation --command-id "$COMMAND_ID" --instance-id "$INSTANCE_ID" \
  --query '[Status, StandardOutputContent, StandardErrorContent]' --output text

STATUS="$(aws ssm get-command-invocation --command-id "$COMMAND_ID" --instance-id "$INSTANCE_ID" \
  --query Status --output text)"
if [[ "$STATUS" != "Success" ]]; then
  echo "배포 실패 ($STATUS). 되돌리기: deploy/deploy.sh --tag <이전 태그>" >&2
  exit 1
fi
echo "배포 완료: $TAG"
