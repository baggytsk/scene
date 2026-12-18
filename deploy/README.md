# 운영 배포

EC2 한 대(arm64)에 컨테이너 두 개: `app`(Spring Boot) · `web`(Caddy — HTTPS, 웹 앱, 약관). DB는 RDS PostgreSQL, 사진은 S3 + CloudFront.

| 주소 | 가는 곳 |
|---|---|
| `api.thescene.co.kr` | app |
| `link.thescene.co.kr` | app (공유 페이지 · 앱 링크 파일만) |
| `thescene.co.kr` | 웹 앱 · `/terms/*` 약관 · `/privacy` → `/terms/privacy` |

## 파일

| 파일 | 하는 일 |
|---|---|
| `../backend/Dockerfile` | 백엔드 이미지 (JDK 25로 빌드 → JRE 25, 비루트 사용자, RDS 인증서 묶음) |
| `web.Dockerfile` | Caddy + `app/dist` + `web-extra/` |
| `Caddyfile` | 주소별 라우팅 · 보안 헤더 |
| `compose.yaml` | 서버에서 띄우는 구성 (메모리 상한 · 로그 journald · 재시작) |
| `deploy.sh` | 맥에서 빌드 → ECR → SSM으로 서버 교체 → health 확인. `--tag`로 되돌리기 |
| `server-setup.sh` | EC2 처음 한 번 (사용자 데이터): Docker · compose · 스왑 · journald |

## 서버 환경 변수 (`/etc/scene/scene.env`, root 600)

값은 레포 · 문서에 두지 않는다. 원본은 진의 맥 `~/.config/scene/prod.env`(600) + 비밀번호 관리자 사본. prod 프로필은 아래 필수 값이 비면 시작하지 않는다 (`ProdSettingsCheck`).

| 변수 | 필수 | 내용 |
|---|---|---|
| `SPRING_DATASOURCE_URL` | 예 | `jdbc:postgresql://<RDS 주소>:5432/scene?sslmode=verify-full&sslrootcert=/app/rds-ca.pem` |
| `SPRING_DATASOURCE_USERNAME` · `SPRING_DATASOURCE_PASSWORD` | 예 | 앱 전용 사용자 `scene_app` (마스터 계정 아님) |
| `SCENE_AUTH_TOKEN_SECRET` | 예 | Base64 32바이트 이상. 바꾸면 모두 로그아웃 |
| `SCENE_KAKAO_CLIENT_ID` · `SCENE_KAKAO_CLIENT_SECRET` | 예 | 카카오 앱 키 |
| `SCENE_PHOTOS_BUCKET` · `SCENE_PHOTOS_CDN_URL` | 예 | S3 버킷 이름 · CloudFront 주소 |
| `SCENE_SHARE_ANDROID_CERT_SHA256` | 예 | 업로드 키 · Play 앱 서명 키 SHA-256 (쉼표). **정식 앱을 폰에 깔기 전에** |
| `SCENE_PUSH_EXPO_ENABLED` | 예 | `true` |
| `SCENE_PUSH_EXPO_ACCESS_TOKEN` | 아니오 | Expo 푸시 보안을 켰을 때 |
| `SCENE_SHARE_APP_STORE_URL` · `SCENE_SHARE_PLAY_STORE_URL` | 아니오 | 비면 설치 안내 숨김 |

운영 주소(웹 · 카카오 콜백 · 공유 · 약관 · CORS)는 비밀이 아니라 `backend/src/main/resources/application-prod.yml`에 있다.

## 배포 · 되돌리기

```bash
deploy/deploy.sh                 # HEAD를 빌드해 배포 (커밋 안 한 변경이 있으면 멈춤)
deploy/deploy.sh --tag <태그>    # 이미 올린 태그로 (되돌리기)
```

마이그레이션은 뒤로 호환되게 쓴다(열을 지우는 일은 다음 배포로 미룸). 그래야 이전 태그로 되돌려도 뜬다.

## 로그 · 서버 접속

SSM 세션 매니저로 들어간다 (22번 포트는 닫혀 있음).

```bash
journalctl CONTAINER_TAG=scene-app -n 200 -f
docker compose -f /opt/scene/compose.yaml ps
```
