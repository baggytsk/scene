#!/usr/bin/env bash
# 운영 배포: 맥에서 이미지 두 개(linux/amd64)를 빌드해 ECR에 올리고, SSH로 서버에서 바꿔 띄운다.
#
#   deploy/deploy.sh               지금 커밋(HEAD)을 빌드해 배포
#   deploy/deploy.sh --tag <태그>  이미 올린 태그로 배포 (되돌리기)
#   deploy/deploy.sh --env         비밀값 파일 두 개를 서버에 놓고 다시 띄움 (이미지는 그대로)
#
# 설정은 레포 밖 ~/.config/scene/deploy.env (서버 주소 · 계정 ID는 레포에 두지 않는다):
#   AWS_PROFILE=scene  AWS_REGION=ap-northeast-2
#   REGISTRY=<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com
#   SSH_TARGET=ec2-user@<고정 IP>  SSH_KEY=~/.ssh/scene-lightsail
# 비밀값 원본: ~/.config/scene/prod.env → 서버 /etc/scene/scene.env · ~/.config/scene/db.env → /etc/scene/db.env
set -euo pipefail

CONF_DIR="$HOME/.config/scene"
CONFIG="${SCENE_DEPLOY_CONFIG:-$CONF_DIR/deploy.env}"
[[ -f "$CONFIG" ]] || { echo "설정 파일 없음: $CONFIG" >&2; exit 1; }
# shellcheck disable=SC1090
source "$CONFIG"
: "${AWS_PROFILE:?}" "${AWS_REGION:?}" "${REGISTRY:?}" "${SSH_TARGET:?}" "${SSH_KEY:?}"
export AWS_PROFILE AWS_REGION
SSH=(ssh -i "${SSH_KEY/#\~/$HOME}" -o StrictHostKeyChecking=accept-new -o ConnectTimeout=10 "$SSH_TARGET")

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# 웹 번들에 카카오 네이티브 앱 키가 있나. 이름(kakaoNativeAppKey · nativeAppKey)과 실제 키 값을 둘 다 본다. 값은 화면에 찍지 않는다
web_has_kakao_key() {
  local key="${KAKAO_NATIVE_APP_KEY:-}"
  if [[ -z "$key" && -f "$CONF_DIR/kakao-native-app-key" ]]; then
    key="$(tr -d '[:space:]' < "$CONF_DIR/kakao-native-app-key")"
  fi
  if [[ -n "$key" ]] && grep -rqF -f <(printf '%s\n' "$key") "$1"; then
    return 0
  fi
  grep -rqE '[nN]ativeAppKey[\\"'"'"']*:[[:space:]]*[\\"'"'"']+[0-9A-Za-z]' "$1"
}

# V39가 겹치는 이름을 만나면 새 서버가 뜨지 않는다. 서버를 건드리기 전에 세고, 있으면 멈춘다 (README '겹치는 동아리 이름')
check_club_names() {
  local dup
  dup="$("${SSH[@]}" "sudo bash -s" <<'SCRIPT'
set -euo pipefail
[[ -f /opt/scene/.env ]] || exit 0 # 처음 올리는 서버
docker compose -f /opt/scene/compose.yaml exec -T db psql -U scene_admin -d scene -v ON_ERROR_STOP=1 -At <<'SQL'
SELECT array_agg(id ORDER BY id), array_agg(name ORDER BY id) FROM clubs
WHERE deleted_at IS NULL AND school_id IS NOT NULL
GROUP BY school_id, lower(regexp_replace(name, '\s', '', 'g') COLLATE "C") HAVING count(*) > 1;
SQL
SCRIPT
)" || { echo "겹치는 동아리 이름을 세지 못했습니다. 서버는 바꾸지 않았습니다." >&2; exit 1; }
  if [[ -n "$dup" ]]; then
    printf '같은 학교에 겹치는 동아리 이름이 있습니다. 서버는 바꾸지 않았습니다. deploy/README.md를 보세요.\n%s\n' "$dup" >&2
    exit 1
  fi
}

# V39가 없는 태그로 되돌릴 때만 세지 않는다 (겹치는 이름이 있어도 뜨므로 되돌리기를 막지 않는다).
# 태그는 커밋 번호라 그 커밋의 파일을 본다. 이 맥에 없는 커밋이면 알 수 없으므로 센다
tag_without_v39() {
  git cat-file -e "$1^{commit}" 2>/dev/null \
    && ! git cat-file -e "$1:backend/src/main/resources/db/migration/V39__club_practice_times_small_group_and_names.sql" 2>/dev/null
}

# 서버에서 root로 도는 부분: 컨테이너를 (다시) 띄우고 health를 기다린다
UP_SCRIPT=$(cat <<'SCRIPT'
set -euo pipefail
cd /opt/scene
docker compose up -d --remove-orphans
for i in $(seq 1 60); do
  if curl -fsS http://127.0.0.1:8080/actuator/health; then echo; echo OK; exit 0; fi
  sleep 3
done
docker compose logs --tail 80 app
exit 1
SCRIPT
)

if [[ "${1:-}" == "--env" ]]; then
  for f in prod.env db.env; do
    [[ -f "$CONF_DIR/$f" ]] || { echo "없음: $CONF_DIR/$f" >&2; exit 1; }
  done
  echo "== 비밀값 파일을 서버에"
  "${SSH[@]}" "sudo sh -c 'umask 077; mkdir -p /etc/scene; cat > /etc/scene/scene.env'" < "$CONF_DIR/prod.env"
  "${SSH[@]}" "sudo sh -c 'umask 077; cat > /etc/scene/db.env'" < "$CONF_DIR/db.env"
  if "${SSH[@]}" "test -f /opt/scene/.env"; then
    echo "== 다시 띄우기"
    "${SSH[@]}" "sudo bash -s" <<<"$UP_SCRIPT"
  fi
  echo "비밀값 반영 완료"
  exit 0
fi

TAG=""
if [[ "${1:-}" == "--tag" ]]; then
  TAG="${2:?태그를 주세요}"
  if ! tag_without_v39 "$TAG"; then
    echo "== 겹치는 동아리 이름 세기"
    check_club_names
  fi
else
  if ! git diff --quiet || ! git diff --cached --quiet; then
    echo "커밋하지 않은 변경이 있습니다. 커밋한 것만 배포합니다." >&2
    exit 1
  fi
  if grep -rn "{{" deploy/web-extra; then
    echo "약관에 채우지 않은 칸이 있습니다 (시행일 등). 채우고 커밋한 뒤 배포하세요." >&2
    exit 1
  fi
  TAG="$(git rev-parse --short=12 HEAD)"

  echo "== 겹치는 동아리 이름 세기"
  check_club_names

  echo "== ECR 로그인"
  aws ecr get-login-password | docker login --username AWS --password-stdin "$REGISTRY"

  echo "== 백엔드 이미지 $TAG"
  docker buildx build --platform linux/amd64 -t "$REGISTRY/scene-backend:$TAG" --push backend

  echo "== 웹 빌드"
  (cd app && npm run build:web:prod)
  if ! grep -rq "api.thescene.co.kr" app/dist || grep -rq "localhost:8080" app/dist; then
    echo "웹 번들의 서버 주소가 운영 주소가 아닙니다 (EXPO_PUBLIC_API_URL)" >&2
    exit 1
  fi

  if web_has_kakao_key app/dist; then
    echo "웹 번들에 카카오 네이티브 앱 키가 실렸습니다 (app/package.json의 build:web:prod)" >&2
    exit 1
  fi

  echo "== 웹 이미지 $TAG"
  docker buildx build --platform linux/amd64 -f deploy/web.Dockerfile -t "$REGISTRY/scene-web:$TAG" --push .

  # 빌드하는 동안 새로 생겼을 수 있어 한 번 더
  check_club_names
fi

echo "== 서버 파일 (compose · DB 초기화 · 백업)"
# 맥 파일 속성(xattr)은 빼고 묶는다 (서버 tar가 모르는 머리글이라 경고만 남김)
COPYFILE_DISABLE=1 tar --no-xattrs -C deploy -cf - compose.yaml db-init backup.sh systemd \
  | "${SSH[@]}" "sudo sh -c 'mkdir -p /opt/scene && tar -C /opt/scene -xf - --no-same-owner'"

echo "== 서버에서 $TAG 로 교체"
"${SSH[@]}" "sudo bash -s -- '$REGISTRY' '$TAG' '$AWS_REGION'" <<'SCRIPT'
set -euo pipefail
REGISTRY="$1"; TAG="$2"; REGION="$3"
[[ -s /etc/scene/scene.env && -s /etc/scene/db.env ]] || { echo "비밀값 파일이 없습니다: deploy.sh --env 먼저" >&2; exit 1; }
cd /opt/scene
printf 'REGISTRY=%s\nAPP_TAG=%s\nWEB_TAG=%s\n' "$REGISTRY" "$TAG" "$TAG" > .env

cp systemd/scene-backup.* /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now scene-backup.timer > /dev/null

# ECR 로그인은 서버 접근 키로 (scene.env에서 접근 키만 읽는다)
while IFS='=' read -r key value; do
  case "$key" in AWS_ACCESS_KEY_ID|AWS_SECRET_ACCESS_KEY) export "$key=$value" ;; esac
done < /etc/scene/scene.env
aws ecr get-login-password --region "$REGION" | docker login --username AWS --password-stdin "$REGISTRY" > /dev/null
docker compose pull --quiet
SCRIPT
if "${SSH[@]}" "sudo bash -s" <<<"$UP_SCRIPT"; then
  "${SSH[@]}" "sudo docker image prune -f > /dev/null"
  echo "배포 완료: $TAG"
else
  echo "배포 실패. 되돌리기: deploy/deploy.sh --tag <이전 태그>" >&2
  exit 1
fi
