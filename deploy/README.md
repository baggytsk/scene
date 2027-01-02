# 운영 배포

Lightsail 한 대(2GB, x86)에 컨테이너 세 개: `db`(PostgreSQL 18) · `app`(Spring Boot) · `web`(Caddy — HTTPS, 웹 앱, 약관). 사진 · DB 덤프는 S3, 사진은 CloudFront(동아리 내부 사진은 서명 주소로만).

| 주소 | 가는 곳 |
|---|---|
| `api.thescene.co.kr` | app |
| `link.thescene.co.kr` | app (공유 페이지 · 앱 링크 파일만) |
| `thescene.co.kr` | 웹 앱 · `/terms/*` 약관 · `/privacy` → `/terms/privacy` |

## 파일

| 파일 | 하는 일 |
|---|---|
| `../backend/Dockerfile` | 백엔드 이미지 (jar는 맥에서 빌드 → JRE 25 amd64, 비루트 사용자) |
| `web.Dockerfile` | Caddy + `app/dist` + `web-extra/` |
| `Caddyfile` | 주소별 라우팅 · 보안 헤더 |
| `compose.yaml` | 서버에서 띄우는 구성 (메모리 상한 · 로그 journald · 재시작) |
| `db-init/` | DB를 빈 볼륨으로 처음 띄울 때: 앱 사용자 `scene_app` · `btree_gist` · 스키마 소유 |
| `backup.sh` · `systemd/` | 매일 04:00(서울) DB 덤프 → S3 `backups/` |
| `deploy.sh` | 맥에서 빌드 → ECR → SSH로 서버 교체 → health 확인. `--tag`로 되돌리기 · `--env`로 비밀값 반영 |
| `wall.sh` | 로그인 화면에 올라가는 동아리 로고를 서버 `/opt/scene/wall`에 놓음. 표에서 '허락'인 곳만. 로고와 표는 레포 밖 |
| `server-setup.sh` | 서버 처음 한 번 (Lightsail 시작 스크립트): Docker · compose · AWS CLI · 스왑 · journald |

## 비밀값

값은 레포 · 문서에 두지 않는다. 원본은 진의 맥 `~/.config/scene/`(600) + 비밀번호 관리자 사본. `deploy.sh --env`가 서버 `/etc/scene/`(root 600)에 놓는다.

`prod.env` → `/etc/scene/scene.env` (app). prod 프로필은 필수 값이 비면 시작하지 않는다 (`ProdSettingsCheck`).

| 변수 | 필수 | 내용 |
|---|---|---|
| `SPRING_DATASOURCE_PASSWORD` | 예 | 앱 사용자 `scene_app` 비밀번호 (DB 주소 · 사용자 이름은 `compose.yaml`) |
| `AWS_ACCESS_KEY_ID` · `AWS_SECRET_ACCESS_KEY` · `AWS_REGION` | 예 | IAM 사용자 `scene-server` (사진 버킷 객체 · ECR 받기만) |
| `SCENE_AUTH_TOKEN_SECRET` | 예 | Base64 32바이트 이상. 바꾸면 모두 로그아웃 |
| `SCENE_KAKAO_CLIENT_ID` · `SCENE_KAKAO_CLIENT_SECRET` | 예 | 카카오 앱 키 |
| `SCENE_KAKAO_ADMIN_KEY` | 예 | 카카오 어드민 키. 탈퇴할 때 연결 끊기에만 쓴다. 카카오 콘솔에서 '연결 해제' API와 이 서버 IP만 허용 |
| `SCENE_APPLE_KEY_ID` · `SCENE_APPLE_PRIVATE_KEY` | 예 | 탈퇴할 때 애플 연결 끊기: Sign in with Apple 키 번호 · 키(.p8에서 첫 줄 · 끝 줄 · 줄바꿈을 뺀 Base64 한 줄) |
| `SCENE_PHOTOS_BUCKET` · `SCENE_PHOTOS_CDN_URL` | 예 | S3 버킷 이름 · CloudFront 주소 |
| `SCENE_PHOTOS_SIGN_KEY_ID` · `SCENE_PHOTOS_SIGN_PRIVATE_KEY` | 예 | 동아리 내부 사진 서명: CloudFront 공개 키 ID · RSA 개인 키(PKCS#8 DER을 Base64 한 줄로) |
| `SCENE_SHARE_ANDROID_CERT_SHA256` | 예 | 업로드 키 · Play 앱 서명 키 SHA-256 (쉼표). **정식 앱을 폰에 깔기 전에** |
| `SCENE_PUSH_EXPO_ENABLED` | 예 | `true` |
| `SCENE_GOOGLE_CLIENT_EMAIL` · `SCENE_GOOGLE_PRIVATE_KEY` | 아니오 | 행사 시트 자동 반영: 구글 서비스 계정 메일 · 키(JSON의 `private_key`에서 첫 줄 · 끝 줄 · 줄바꿈을 뺀 Base64 한 줄). 비거나 틀리면 이 기능만 503 |
| `SCENE_GOOGLE_LOGIN_CLIENT_ID` · `SCENE_GOOGLE_LOGIN_CLIENT_SECRET` | 아니오 | 구글 로그인: OAuth 웹 클라이언트 ID · 비밀번호. 하나라도 비면 꺼짐 (아래 '구글 로그인 켜고 끄기'). 행사 시트의 구글 키와 다르다 |
| `SCENE_EVENT_SHEET_ID` · `SCENE_EVENT_POSTER_FOLDER_ID` | 아니오 | 행사 시트 파일 ID · 포스터 폴더 ID. 둘만 서비스 계정에 공유한다 |
| `SCENE_PUSH_EXPO_ACCESS_TOKEN` | 아니오 | Expo 푸시 보안을 켰을 때 |
| `SCENE_SHARE_APP_STORE_URL` · `SCENE_SHARE_PLAY_STORE_URL` | 아니오 | 비면 설치 안내 숨김 |
| `SCENE_APP_IOS_MIN_BUILD` · `_LATEST_BUILD` · `_UPDATE_URL`, `SCENE_APP_ANDROID_…` 셋 | 아니오 | 강제 업데이트. 비면 막지 않는다 (아래 '강제 업데이트') |
| `SCENE_EVENT_CREATION` | 아니오 | `on`이면 회원이 행사를 올릴 수 있다. 비거나 다른 값이면 꺼짐 (아래 '행사 만들기 켜고 끄기') |

애플 연결 끊기는 `backend/src/main/resources/application.yml`의 `scene.apple.client-ids`(비밀이 아님) **첫 값**으로 한다. 정식 앱 `kr.co.thescene.app`이 맨 위가 아니면 정식 앱의 탈퇴에서 연결이 끊기지 않는다. 앱 ID를 더할 때는 아래에 붙이고, 배포 전에 두 줄을 본다.

- `grep -A2 'client-ids:' backend/src/main/resources/application.yml` → 첫 줄이 `kr.co.thescene.app`
- `grep -c 'CLIENT_IDS\|CLIENTIDS' ~/.config/scene/prod.env` → `0` (환경 변수로 덮어쓰지 않았는지. 값은 보이지 않고 수만 나온다)

행사 시트 연결은 서버가 뜰 때 기록에 `행사 시트 연결: 켜짐` 또는 `꺼짐 (빠진 설정: …)` 한 줄로 남는다. 구글 키는 만료가 없다.

- 바꾸기: 새 키 만들기 → `prod.env` → `deploy.sh --env` → 관리자 화면에서 불러오기 확인 → 옛 키 지우기
- 새었을 때: 구글 콘솔에서 키부터 지우고 시트 공유를 끊는다(나간 접근 토큰은 최대 1시간 남음) → 새 키 배포 → 시트의 버전 기록 확인

`db.env` → `/etc/scene/db.env` (db). **DB를 처음 띄울 때만 쓰인다** — 그 뒤 비밀번호를 바꾸려면 DB 안에서 `ALTER ROLE`.

| 변수 | 내용 |
|---|---|
| `POSTGRES_PASSWORD` | 관리자 `scene_admin` (앱은 쓰지 않음) |
| `SCENE_APP_DB_PASSWORD` | `scene_app` 비밀번호 = `prod.env`의 `SPRING_DATASOURCE_PASSWORD` |

운영 주소(웹 · 카카오 콜백 · 공유 · 약관 · CORS)는 비밀이 아니라 `backend/src/main/resources/application-prod.yml`에 있다.

## 배포 · 되돌리기

```bash
deploy/deploy.sh --env           # 비밀값 파일을 서버에 (처음 한 번 · 바꿀 때)
deploy/deploy.sh                 # HEAD를 빌드해 배포 (커밋 안 한 변경이 있으면 멈춤)
deploy/deploy.sh --tag <태그>    # 이미 올린 태그로 (되돌리기)
```

마이그레이션은 뒤로 호환되게 쓴다(열을 지우는 일은 다음 배포로 미룸). 그래야 이전 태그로 되돌려도 뜬다.

**행사 유형이 하나뿐인 서버(`a93c824`까지)로 되돌릴 때**는 먼저 장르가 아프로나 올장르인 행사를 고치거나 내린다(모은 행사는 관리자 화면의 '넣은 기록'에서 묶음째 되돌리기). 옛 서버는 두 장르를 몰라 행사 목록이 열리지 않는다. 유형은 옛 이름도 함께 저장돼 있어 그대로 읽힌다.

**알림 종류를 새로 더한 뒤 되돌릴 때**: 되돌아갈 서버가 모르는 알림을 건너뛰면(통합 검색과 같은 PR부터) 알림을 지우지 않아도 된다. 그 서버는 모르는 종류를 푸시하지 않고 알림함에서 숨기며, 다시 올리면 알림함에 돌아온다. 그보다 앞선 서버(물품 대여 `0033a0f`까지)는 모르는 종류를 읽으면 멈추므로 아래 두 경우처럼 먼저 지운다.

**서비스 공지가 없는 서버(`affccfd` 이전)로 되돌릴 때**는 먼저 중요 공지 알림을 지운다. 옛 서버가 모르는 알림 종류를 읽으면 그 회원의 알림함과 모든 푸시가 멈춘다. 공지 글은 남는다.

1. `DELETE FROM notifications WHERE type = 'SERVICE_NOTICE';`
2. `deploy/deploy.sh --tag <태그>`

**물품 대여가 없는 서버(`ef189e4` 이전)로 되돌릴 때**도 같은 까닭으로 늦은 반납 알림을 먼저 지운다. 물품과 대여 기록은 그대로 두고, 다시 올리면 이어진다. 되돌린 동안에는 물품 예약이 '내 예약'과 승인 대기 목록에 연습 공간처럼 섞여 보이고, 반납한 예약은 열리지 않는다.

1. `DELETE FROM notifications WHERE type = 'ITEM_OVERDUE';`
2. `deploy/deploy.sh --tag <태그>`

**소유권 복구가 없는 서버(통합 검색 `8a4c371`까지)로 되돌릴 때**: 통합 검색 서버는 모르는 알림을 건너뛰므로 그대로 되돌린다. 그보다 앞선 서버로 가면 소유자 변경 알림을 먼저 지운다. 되돌린 동안의 행사 조회 수는 쌓이지 않는다. 지표 화면은 빈 날을 알려 주지 않으므로 되돌린 날짜를 적어 둔다.

1. 받은 사람을 남긴다: `SELECT user_id, target_id, created_at FROM notifications WHERE type = 'CLUB_OWNER_CHANGED';`
2. `DELETE FROM notifications WHERE type = 'CLUB_OWNER_CHANGED';`
3. `deploy/deploy.sh --tag <태그>`

**기수와 동아리 이름 알림이 없는 서버(`51cb100`까지)로 되돌릴 때**: 통합 검색 서버부터는 모르는 알림을 건너뛰므로 그대로 되돌린다. 그보다 앞선 서버로 가면 두 알림을 먼저 지운다: `DELETE FROM notifications WHERE type IN ('CLUB_COHORT_CHANGED', 'CLUB_RENAMED');`. 가입 질문 · 포지션 · 기수 · 정기 연습 · 이름 기록은 그대로 두고 다시 올리면 이어진다. **되돌린 시각을 적어 둔다.**

되돌린 동안에는 옛 처리방침이 공개된다. 새 서버에서 받은 가입 질문의 답은 승인이나 거절을 해도 지워지지 않고, 탈퇴가 끝난 회원의 포지션과 기수도 남는다(옛 서버가 이 칸을 모른다). 그래서 **다시 올리기 전에 아래를 꼭 한다.** 다시 올리지 않기로 하면 그때 바로 한다.

**예약 거절 사유와 점검이 없는 서버(DB V39까지)로 되돌릴 때**: 그대로 되돌리고 시각을 적어 둔다. 점검은 끝나는 날까지 '차단'으로 남아 예약을 계속 막고, 운영진이 차단 풀기로 끝낸다. 되돌린 동안 예약 가능 시간은 지켜지지 않고, 거절 사유 · 물품 장소 · 새 글 수는 보이지 않는다. 거절 사유는 90일이 지나도 지워지지 않으므로 아래 정리를 한다. 다시 올리면 이어진다.

회원이 거절 사유 하나를 지워 달라고 하면, 운영진이 앱의 예약 화면에서 '거절 사유 지우기'를 누르면 된다. 운영팀이 직접 지울 때는 예약 번호(앱 주소의 마지막 부분)로: `UPDATE reservations SET reject_reason = NULL, reject_reason_shared = false WHERE public_id = '<예약 번호>';`

**다시 올리기 전에 개인정보 정리** (가입 질문이 든 서버를 한 번이라도 올렸다가 그보다 앞선 서버로 되돌렸으면, 어디까지 되돌렸든)

1. 서버를 멈춘다: `sudo docker compose -f /opt/scene/compose.yaml stop app`. 켜 둔 채로 하면 정리한 뒤에 처리된 신청의 답이 또 남는다
2. DB 창(`sudo docker compose -f /opt/scene/compose.yaml exec db psql -U scene_admin -d scene`)에 붙여 넣는다. '되돌린 시각'은 적어 둔 값으로 바꾼다(예: '2027-01-08 21:30+09'). 마지막 줄이 `COMMIT`인지 본다
   ```sql
   BEGIN;
   -- 처리된 신청에 남은 답과, 되돌린 뒤 새로 낸 신청에 붙어 있는 예전 답
   UPDATE club_memberships SET apply_answers = NULL
       WHERE apply_answers IS NOT NULL AND (status <> 'PENDING' OR applied_at >= '되돌린 시각');
   -- 되돌린 동안 탈퇴가 끝난 회원의 포지션과 기수
   DELETE FROM user_positions p USING users u WHERE u.id = p.user_id AND u.status = 'WITHDRAWN';
   UPDATE club_memberships m SET cohort = NULL FROM users u
       WHERE u.id = m.user_id AND u.status = 'WITHDRAWN' AND m.cohort IS NOT NULL;
   COMMIT;
   ```
   예약 거절 사유가 든 서버(DB V40)를 올린 적이 있으면 이어서 이것도 붙여 넣는다
   ```sql
   BEGIN;
   -- 90일이 지났거나 신청자의 탈퇴가 끝난 예약 거절 사유
   UPDATE reservations r SET reject_reason = NULL, reject_reason_shared = false
       WHERE r.reject_reason IS NOT NULL AND (r.decided_at < now() - interval '90 days'
           OR EXISTS (SELECT 1 FROM users u WHERE u.id = r.owner_user_id AND u.status = 'WITHDRAWN'));
   -- 탈퇴가 끝난 회원의 주의사항 동의 기록과 함께 쓰는 사람
   UPDATE reservations r SET notice_agreed_at = NULL, notice_agreed_hash = NULL FROM users u
       WHERE u.id = r.created_by_user_id AND u.status = 'WITHDRAWN' AND r.notice_agreed_at IS NOT NULL;
   DELETE FROM reservation_participants p USING users u WHERE u.id = p.user_id AND u.status = 'WITHDRAWN';
   -- 되돌린 동안 동아리를 나간 사람: 게시판을 어디까지 봤는지, 정기 예약의 부원
   UPDATE club_memberships SET board_seen_post_id = NULL
       WHERE board_seen_post_id IS NOT NULL AND (status <> 'ACTIVE' OR joined_at >= '되돌린 시각');
   DELETE FROM recurring_reservation_members rm USING club_memberships m
       WHERE m.club_id = rm.club_id AND m.user_id = rm.user_id
         AND (m.status <> 'ACTIVE' OR m.joined_at >= '되돌린 시각');
   -- 탈퇴를 신청한 사람도 뺀다 (탈퇴를 취소해도 정기 예약에는 돌아오지 않는다)
   DELETE FROM recurring_reservation_members rm USING users u
       WHERE u.id = rm.user_id AND u.status IN ('WITHDRAWAL_PENDING', 'WITHDRAWN');
   DELETE FROM recurring_reservation_members rm USING recurring_reservations rr
       WHERE rr.id = rm.recurrence_id AND rr.owner_user_id = rm.user_id;
   -- 되돌린 동안 새로 만든 회차에 함께 쓰는 부원을 다시 넣는다
   INSERT INTO reservation_participants (club_id, reservation_id, user_id)
       SELECT r.club_id, r.id, rm.user_id FROM reservations r
       JOIN recurring_reservation_members rm ON rm.recurrence_id = r.recurrence_id
       WHERE r.status = 'CONFIRMED' AND r.starts_at > now() AND r.created_at >= '되돌린 시각'
         AND r.owner_user_id <> rm.user_id
       ON CONFLICT DO NOTHING;
   COMMIT;
   ```
   알림 종류 고르기가 든 서버(DB V41)를 올린 적이 있으면 이어서 이것도 붙여 넣는다
   ```sql
   -- 되돌린 동안 탈퇴가 끝난 회원이 고른 알림 종류
   DELETE FROM notification_choices c USING users u WHERE u.id = c.user_id AND u.status = 'WITHDRAWN';
   ```
3. `deploy/deploy.sh`. 전에 올린 이미지를 그대로 다시 쓰면 `--tag <태그>`가 빨라 멈춘 시간이 짧다. 이때도 겹치는 동아리 이름을 먼저 센다

**연습실 순서 전 서버(DB V44까지)로 되돌릴 때**: 따로 할 일은 없다. 되돌린 동안 연습실과 물품은 이름순으로 보인다. 90일보다 길게 열어 둔 연습실은 예약은 그대로 되지만, 그 연습실을 고치려면 기간을 90일 안으로 줄여야 한다.

**역할이 한 가지가 되기 전 서버(DB V43까지)로 되돌릴 때**: 이 때문에 따로 할 일은 없다(더 앞 서버면 아래와 위의 절차를 그대로 한다). 역할과 권한은 그대로 쓰이지만, 되돌린 동안에는 운영진이 아닌 역할에 운영 권한을 새로 넣지 못한다. 그동안 정한 매니저가 있으면 다시 올린 뒤 `V44__one_kind_of_role.sql`을 DB 창에서 한 번 더 실행한다. 여러 번 실행해도 된다.

**카테고리 순서가 없는 서버(DB V42까지)로 되돌릴 때**: 이 때문에 따로 할 일은 없다(더 앞 서버면 아래와 위의 절차를 그대로 한다). 되돌린 동안 카테고리는 만든 순서로 보인다. 정한 순서는 남아 있고, 그 사이 만든 카테고리는 다시 올리면 맨 뒤에 온다.

**예약이 열리는 방식이 없는 서버(DB V41까지)로 되돌릴 때**: 이 때문에 따로 할 일은 없다(더 앞 서버면 아래와 위의 절차를 그대로 한다). 되돌린 동안 매주 열리던 공간도 매일 열리고, 모든 공간의 예약 기간이 하루 길어진다. 고른 요일은 남아 있어 다시 올리면 이어진다. 그 사이 잡힌 예약은 그대로 둔다.

**알림 종류 고르기와 탈퇴 본인 확인이 없는 서버(DB V40까지, `51cb100` 포함)로 되돌릴 때**: 반드시 이 순서로 하고, 앞 서버는 SQL이 끝난 뒤에 띄운다. 먼저 뜨면 그 사이 끈 알림이 나가고 탈퇴용 코드로 로그인될 수 있다. 권한이 일곱 개뿐인 서버까지 가면 서버를 한 번 멈춘 동안 아래 SQL과 다음 절의 SQL을 이어서 돌린다.

1. 서버를 멈춘다(DB는 켜 둠): `sudo docker compose -f /opt/scene/compose.yaml stop app`
2. DB 창에 붙여 넣고 마지막 줄이 `COMMIT`인지 본다. `ROLLBACK`이면 다음으로 가지 않는다
   ```sql
   BEGIN;
   -- 앞 서버는 종류를 몰라 끈 알림까지 보낸다. 종류를 끈 회원은 푸시를 모두 끈다
   UPDATE users SET push_enabled = false, updated_at = now()
       WHERE push_enabled AND id IN (SELECT user_id FROM notification_choices
                                     WHERE NOT enabled AND category <> 'SCRAP_DEADLINE');
   -- 로그인하던 사람은 다시 누르면 된다
   DELETE FROM oauth_exchange_codes;
   COMMIT;
   ```
3. `deploy/deploy.sh --tag <태그>`

끈 푸시는 다시 올려도 저절로 켜지지 않는다(그 사이 직접 끈 사람과 가릴 수 없다). 마감 알림은 지우지 않아도 된다. 앞 서버에서는 탈퇴를 기다리는 회원이 로그인하면 바로 취소되고 탈퇴할 때 본인 확인도 없으므로, 길어지면 공지로 알린다.

**권한이 일곱 개뿐인 서버(`5121124`까지)로 되돌릴 때**는 새 권한 두 가지(물품 관리 · 게시글 관리)를 옮겨 두고 지운다. 옛 서버가 모르는 권한을 읽으면 그 역할 부원의 동아리 화면이 열리지 않는다. 이 순서를 담은 서버부터는 모르는 권한을 건너뛰므로 다음에 권한이 늘어도 필요 없다.

아래 SQL은 서버에서 이 명령으로 연 창에 붙여 넣는다. 실패한 문장이 있으면 `COMMIT`이 `ROLLBACK`으로 끝나고 아무것도 바뀌지 않는다. 그때는 다음 단계로 가지 않는다.

```bash
sudo docker compose -f /opt/scene/compose.yaml exec db psql -U scene_admin -d scene
```

1. 서버를 멈춘다: `sudo docker compose -f /opt/scene/compose.yaml stop app`
2. 새 권한을 옮긴다. 마지막 줄이 `COMMIT`인지 본다
   ```sql
   BEGIN;
   CREATE TABLE rollback_role_permissions AS
       SELECT * FROM club_role_permissions WHERE permission IN ('ITEM_MANAGE', 'POST_MANAGE');
   -- 이 번호 뒤의 역할은 되돌린 동안 만든 것
   CREATE TABLE rollback_last_role AS SELECT coalesce(max(id), 0) AS id FROM club_roles;
   DELETE FROM club_role_permissions WHERE permission IN ('ITEM_MANAGE', 'POST_MANAGE');
   COMMIT;
   ```
3. `deploy/deploy.sh --tag <태그>`

되돌린 동안 공간 권한이 있으면 물품도, 공지 권한이 있으면 남의 글 지우기도 된다. 새 권한만 있던 사람은 못 한다. 매니저는 역할 목록에 보통 역할로 보인다. 역할을 고친 적이 있으면 '역할 변경' 기록 화면이 열리지 않는다(기록은 지우지 않는다).

다시 올릴 때:

1. **서버를 먼저 멈춘다**(위와 같은 명령). 확인한 뒤에 옛 서버에서 값이 바뀌지 않게 한다
2. 매니저 역할이 가입 기본 역할이 됐는지 본다
   ```sql
   SELECT c.id, c.name FROM clubs c JOIN club_roles r ON r.id = c.default_join_role_id WHERE r.member_user_id IS NOT NULL;
   ```
3. 아래 '운영진 표시 세어 보기'를 돌린다
4. 2나 3에서 가입 기본 역할을 바꿔야 하면 `sudo docker compose -f /opt/scene/compose.yaml start app`으로 옛 서버를 켜고, 가입 설정에서 멤버로 바꾼 뒤 1부터 다시 한다
5. 권한을 되돌린다. 마지막 줄이 `COMMIT`인지 본다
   ```sql
   BEGIN;
   -- 남의 매니저 역할을 받은 사람과, 그 사이 소유자가 된 매니저는 가입 기본 역할로
   UPDATE club_memberships m SET role_id = c.default_join_role_id
       FROM club_roles r, clubs c
       WHERE r.id = m.role_id AND c.id = m.club_id AND r.member_user_id IS NOT NULL
         AND (r.member_user_id <> m.user_id OR c.owner_user_id = m.user_id);
   -- 주인이 쓰지 않는 매니저 역할
   DELETE FROM club_roles r WHERE r.member_user_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM club_memberships m
                       WHERE m.club_id = r.club_id AND m.role_id = r.id AND m.user_id = r.member_user_id);
   INSERT INTO club_role_permissions (role_id, permission)
       SELECT b.role_id, b.permission FROM rollback_role_permissions b JOIN club_roles r ON r.id = b.role_id
       ON CONFLICT DO NOTHING;
   -- 되돌린 동안 만든 역할: 공간 권한에는 물품을, 공지 권한에는 게시글 관리를 함께
   INSERT INTO club_role_permissions (role_id, permission)
       SELECT p.role_id, CASE p.permission WHEN 'RESOURCE_MANAGE' THEN 'ITEM_MANAGE' ELSE 'POST_MANAGE' END
       FROM club_role_permissions p
       WHERE p.permission IN ('RESOURCE_MANAGE', 'NOTICE_MANAGE') AND p.role_id > (SELECT id FROM rollback_last_role)
       ON CONFLICT DO NOTHING;
   -- 되돌린 동안 만든 동아리: 만든 기록이 없는 역할이 셋이면 첫 줄이 운영진
   UPDATE club_roles r SET staff = true
       FROM (SELECT b.club_id, min(b.id) AS id
             FROM club_roles b
             WHERE NOT EXISTS (SELECT 1 FROM club_role_history h WHERE h.role_public_id = b.public_id AND h.action = 'CREATED')
             GROUP BY b.club_id HAVING count(*) = 3 AND NOT bool_or(b.staff)) base
       WHERE r.id = base.id AND NOT EXISTS (SELECT 1 FROM club_roles s WHERE s.club_id = r.club_id AND s.staff);
   DROP TABLE rollback_role_permissions, rollback_last_role;
   UPDATE club_role_history h SET member_user_id = NULL FROM users u
       WHERE u.id = h.member_user_id AND u.status = 'WITHDRAWN';
   COMMIT;
   ```
6. 아래 '다시 올리기 전에 개인정보 정리'를 한 뒤 `deploy/deploy.sh`. 되돌린 동안 고친 역할은 `club_role_history`의 시각으로 찾아 역할 화면에서 확인한다

**겹치는 동아리 이름** (V39를 처음 배포할 때). 같은 학교에 띄어쓰기나 대소문자만 다른 이름이 둘 있으면 V39가 실패해 새 서버가 뜨지 않는다. `deploy/deploy.sh`가 시작할 때와 서버를 바꾸기 바로 전에 세고, 있으면 서버를 건드리지 않고 멈추며 번호와 이름을 보여 준다(`--tag`도 센다. V39가 없는 태그로 되돌릴 때만 세지 않는다). 전날 미리 볼 때는 DB 창에서:

```sql
SELECT school_id, array_agg(id) AS ids, array_agg(name) AS names FROM clubs
WHERE deleted_at IS NULL AND school_id IS NOT NULL
GROUP BY school_id, lower(regexp_replace(name, '\s', '', 'g') COLLATE "C") HAVING count(*) > 1;
```

나오면:

1. 두 동아리의 소유자에게 물어 어느 쪽 이름을 바꿀지 정한다. 같은 동아리를 두 번 만든 것이면 남길 쪽만 두고 다른 쪽은 소유자가 지운다(소유자 말고 부원이 없어야 지워진다). 답이 없으면 나중에 만든 쪽(번호가 큰 쪽)의 이름 뒤에 구분할 말을 붙인다
2. `UPDATE clubs SET name = '<새 이름>' WHERE id = <번호> AND name = '<지금 이름>';` (한 줄이 바뀌어야 한다. 이때는 이름 기록과 알림이 남지 않으므로 소유자에게 따로 알린다)
3. `deploy/deploy.sh`를 다시

바꾸는 몇십 초 사이에 겹치는 이름이 새로 생겨 V39가 실패하면 `deploy/deploy.sh --tag <이전 태그>`로 되돌리고 위 1부터 한다. V37과 V38은 이미 들어갔지만 옛 서버가 그대로 뜬다.

**운영진 표시 세어 보기** (V36을 처음 배포하기 전에도, 읽기만). 한 줄이라도 나오면 정한 뒤 배포한다.

```sql
SELECT c.id, c.name, count(b.id) AS base_roles, min(b.id) = c.default_join_role_id AS first_is_join
FROM clubs c
LEFT JOIN club_roles b ON b.club_id = c.id
    AND NOT EXISTS (SELECT 1 FROM club_role_history h WHERE h.role_public_id = b.public_id AND h.action = 'CREATED')
WHERE c.deleted_at IS NULL
GROUP BY c.id HAVING count(b.id) <> 3 OR min(b.id) = c.default_join_role_id;
```

- `base_roles`가 3이고 `first_is_join`이 참: 운영진이 가입 기본 역할이다. 이대로 배포하면 새로 가입한 모두가 계속 운영진이 된다. 가입 설정에서 기본 역할을 멤버로 바꾼 뒤 배포
- `base_roles`가 3보다 적음: 처음 셋 가운데 하나를 지운 동아리라 표시가 붙지 않는다. 운영진 역할이 남아 있으면 배포 뒤 그 줄에 `UPDATE club_roles SET staff = true WHERE id = 역할번호;`(역할번호는 `SELECT id, name FROM club_roles WHERE club_id = 동아리번호 ORDER BY id;`로 찾는다). 운영진을 지웠으면 그대로 두고 소유자와 매니저로 운영한다
- `base_roles`가 3보다 많음: 만든 기록이 없는 역할이 더 있다. 화면으로는 생기지 않으므로 까닭을 찾은 뒤, 어느 줄이 운영진인지 보고 위와 같이 표시한다
- 지운 동아리는 나오지 않는다. 지운 동아리를 DB에서 되살리는 일이 있으면 그 동아리의 가입 기본 역할을 먼저 확인한다

## 행사 만들기 켜고 끄기

처음 값은 꺼짐이다. 꺼 두면 회원도 서비스 관리자도 행사와 클래스를 새로 올리지 못하고, 이미 공개된 행사는 일시 · 장소 · 신청 방식과 신청 양식의 정원 · 마감만 바꾼다. 시트 반영과 일괄 등록은 그대로 된다.

**스토어 심사를 받은 뒤에는 서버 설정만으로 켜지 않는다.** 등록 화면이 보이는 앱 업데이트를 심사에 내고, 통과한 뒤 함께 켠다.

1. `prod.env`에 `SCENE_EVENT_CREATION=on`을 넣는다
2. `deploy/deploy.sh --env` (서버가 다시 시작한다) → 서버 기록에 `행사 만들기: 켜짐`
3. `curl https://api.thescene.co.kr/app/features`가 `true`인지 보고, 앱을 새로 켜서 행사를 하나 만들어 본다

끌 때는 그 줄을 지우고 `deploy/deploy.sh --env`. 켜 둔 앱에는 등록 버튼이 남아 있을 수 있지만 서버가 막는다. 값이 이상하면 서버는 꺼짐으로 뜨고 `행사 만들기 설정이 이상해` 한 줄을 남긴다.

**이 설정이 없는 서버로 되돌리면 행사 만들기가 다시 열린다.** 되돌린 동안 올라온 행사는 승인하지 않는다.

## 구글 로그인 켜고 끄기

키가 스위치다. 비어 있으면 앱과 웹이 버튼을 숨긴다. 처리방침에 Google이 적힌 서버를 먼저 배포하고, 처리방침 시행일부터 켠다.

1. 구글 클라우드 콘솔에서 동의 화면과 OAuth 클라이언트(웹 애플리케이션)를 만든다. 리디렉션 주소는 `https://api.thescene.co.kr/auth/google/callback` 하나, 범위는 `openid`만. 게시 상태는 '프로덕션'(테스트로 두면 등록한 계정만 로그인된다)
2. `prod.env`에 `SCENE_GOOGLE_LOGIN_CLIENT_ID`와 `SCENE_GOOGLE_LOGIN_CLIENT_SECRET`을 넣는다
3. `deploy/deploy.sh --env` → `curl https://api.thescene.co.kr/app/features`의 `googleLogin`이 `true`
4. 웹에서 로그인해 본다

끌 때는 두 줄을 지우고 `deploy/deploy.sh --env`. 구글로 가입한 회원은 끈 동안, 그리고 구글 로그인이 없는 서버(`768e725`까지)로 되돌린 동안 새로 로그인하지 못한다. 계정은 그대로 남고 다시 켜면 이어진다.

## 강제 업데이트

최소 빌드보다 낮은 앱은 새로 켤 때 '업데이트가 필요해요' 화면에서 멈춘다. 빌드 8부터 확인하고, 웹은 확인하지 않는다. iOS와 Android의 빌드 번호는 따로 오른다.

1. **새 빌드를 스토어(iOS는 TestFlight)에서 폰에 받아 본다.** 받아지기 전에 올리면 쓰던 사람이 갈 곳이 없다
2. `prod.env`에 그 플랫폼의 세 값을 넣는다: `MIN_BUILD`(이보다 낮으면 막음) · `LATEST_BUILD`(방금 받은 번호) · `UPDATE_URL`(`https://`)
3. `deploy/deploy.sh --env` → `curl https://api.thescene.co.kr/app/minimum-version`에 넣은 번호가 보이는지

최소가 최근보다 크거나, 숫자가 아니거나, 최근 번호나 주소가 비면 막지 않고 서버 기록에 `강제 업데이트 … 설정이 이상해` 한 줄이 남는다. **잘못 막았을 때**는 `MIN_BUILD`를 비우고 `deploy/deploy.sh --env`. 막힌 사람은 '다시 확인'을 누르거나 앱으로 돌아오면 풀린다.

## 시험 계정 · 서비스 관리자

**시험 계정은 지표에서 뺀다.** 화면은 없고 서버의 DB에서 한 명씩 켠다. 지난 숫자에서도 빠진다(저장한 활동 회원만 그대로).

1. 맞는 사람인지 본다: `SELECT id, nickname, status, created_at FROM users WHERE nickname = '<닉네임>';`
2. 켠다 (한 줄이 바뀌어야 한다): `UPDATE users SET is_test = true WHERE id = <번호>;`
3. 지금 목록: `SELECT id, nickname FROM users WHERE is_test ORDER BY id;`

**서비스 관리자**는 프로필의 '서비스 관리자' 화면에서 더하고 뺀다. 활동 중인 관리자가 한 명도 없을 때만(모두 탈퇴) DB에서 넣는다. 위 1로 번호를 확인한 뒤 `INSERT INTO service_admins (user_id) VALUES (<번호>);`

소유자를 바꾼 기록과 이유: `SELECT * FROM admin_actions ORDER BY id DESC LIMIT 20;`

## 백업 · 복원

- Lightsail 자동 스냅샷(매일, 7개) + 매일 덤프(S3 `backups/`, 14일). 잃을 수 있는 최대 = 하루.
- 지금 한 번 덤프: `sudo systemctl start scene-backup` → `journalctl -u scene-backup -n 5`
- 덤프로 복원 (새 서버는 `db-init`이 `scene_app` · `btree_gist`를 먼저 만든 뒤, 같은 서버는 덮어쓰기). 12/18 로컬에서 두 경우 모두 확인:

```bash
aws s3 cp s3://<버킷>/backups/<파일>.dump /var/tmp/restore.dump
docker compose -f /opt/scene/compose.yaml stop app
docker compose -f /opt/scene/compose.yaml exec -T db \
  pg_restore -U scene_admin -d scene --clean --if-exists --no-owner --role=scene_app < /var/tmp/restore.dump
docker compose -f /opt/scene/compose.yaml start app
```

- **복원하면 지운 개인 정보가 되살아난다.** 앱을 켜기 전에(위의 마지막 줄 전에) DB에서 두 가지를 한다. 이미 끝난 탈퇴 · 30일 파기는 다음 새벽 작업(04:40~05:10)이 다시 지운다.
  1. 모든 세션을 끊는다 (백업 뒤 로그아웃 · 탈퇴한 기기가 되살아나지 않게):
     `UPDATE login_sessions SET revoked_at = now(), revoke_reason = 'KEY_ROTATED' WHERE revoked_at IS NULL;`
  2. 백업 뒤에 들어온 탈퇴 신청을 로그에서 찾아(`journalctl CONTAINER_TAG=scene-app | grep '탈퇴 신청'`) 회원 번호 · 시각 · 글도 지움을 다시 넣는다. 그 뒤에 취소한 사람(`grep '탈퇴 취소'`)은 뺀다:
     `UPDATE users SET status = 'WITHDRAWAL_PENDING', withdrawal_requested_at = '<로그 시각>', delete_posts_on_withdrawal = <true|false> WHERE public_id = '<회원>' AND status = 'ACTIVE';`

## 로그 · 서버 접속

SSH 키로만 (`ssh -i ~/.ssh/scene-lightsail ec2-user@<고정 IP>`). 비밀번호 로그인은 꺼져 있다.

```bash
journalctl CONTAINER_TAG=scene-app -n 200 -f
sudo docker compose -f /opt/scene/compose.yaml ps
```
