#!/usr/bin/env bash
# 로그인 화면에 올라가는 동아리 로고를 서버에 놓는다. 앱 빌드나 배포 없이 바로 바뀐다.
#
#   deploy/wall.sh <폴더>          표에서 '허락'인 동아리만 올린다 (서버에 있던 것은 통째로 바뀐다)
#   deploy/wall.sh <폴더> --check  올리지 않고 무엇이 올라갈지만 본다
#
# 폴더에는 club-logos.csv와 logos/가 있다. 로고는 레포에 두지 않는다 (남의 로고라 공개하지 않는다).
# 빼 달라고 하면 표의 '허락 여부'를 바꾸고 다시 올린다.
set -euo pipefail

SRC="${1:?로고 폴더를 주세요}"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
mkdir "$OUT/wall"

python3 -I - "$SRC" "$OUT/wall" <<'PY'
import base64, csv, hashlib, json, os, re, sys, unicodedata

src, out = sys.argv[1:]
nfc = lambda s: unicodedata.normalize('NFC', s)
files = {nfc(f): f for f in os.listdir(f'{src}/logos')}
rows = list(csv.DictReader(open(f'{src}/club-logos.csv', encoding='utf-8-sig')))
wall, bad = [], []
for row in rows:
    if row['허락 여부'].strip() != '허락':
        continue
    name = row['동아리 이름'].strip()
    file = nfc(re.sub(r'\s*\(\d+x\d+\)$', '', row['로고 파일 이름'].strip()))
    if file in files:
        data = open(f'{src}/logos/{files[file]}', 'rb').read()
    elif file + '.b64' in files:
        data = base64.b64decode(open(f'{src}/logos/{files[file + ".b64"]}').read())
    else:
        bad.append(f'{name}: 파일이 없습니다')
        continue
    kind = 'jpg' if data[:3] == b'\xff\xd8\xff' else 'png' if data[:8] == b'\x89PNG\r\n\x1a\n' else None
    if not kind:
        bad.append(f'{name}: jpg나 png가 아닙니다')
        continue
    if len(data) > 500_000:
        bad.append(f'{name}: 500KB보다 큽니다')
        continue
    image = f'{hashlib.sha256(data).hexdigest()[:16]}.{kind}'
    open(f'{out}/{image}', 'wb').write(data)
    wall.append({'name': name, 'image': image})
if bad:
    sys.exit('올리지 않았습니다.\n' + '\n'.join(bad))
json.dump(wall, open(f'{out}/list.json', 'w'), ensure_ascii=False)
print(f'표 {len(rows)}곳 중 허락 {len(wall)}곳: ' + ', '.join(w['name'] for w in wall))
PY

[[ "${2:-}" == "--check" ]] && exit 0

CONFIG="${SCENE_DEPLOY_CONFIG:-$HOME/.config/scene/deploy.env}"
# shellcheck disable=SC1090
source "$CONFIG"
: "${SSH_TARGET:?}" "${SSH_KEY:?}"
chmod 755 "$OUT/wall"
chmod 644 "$OUT"/wall/*
# 폴더를 지우면 컨테이너가 옛 폴더를 계속 보므로 안의 파일만 바꾼다
COPYFILE_DISABLE=1 tar --no-xattrs -C "$OUT/wall" -cf - . \
  | ssh -i "${SSH_KEY/#\~/$HOME}" -o ConnectTimeout=10 "$SSH_TARGET" \
    "sudo sh -c 'set -e; mkdir -p /opt/scene/wall; find /opt/scene/wall -mindepth 1 -delete; tar -C /opt/scene/wall -xf - --no-same-owner'"
echo "올렸습니다. 앱을 다시 켜면 보입니다."
