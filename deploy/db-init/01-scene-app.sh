#!/bin/sh
# DB를 빈 볼륨으로 처음 띄울 때 한 번 (postgres 이미지가 /docker-entrypoint-initdb.d를 돌린다).
# 앱은 슈퍼유저가 아닌 scene_app으로 붙고, public 스키마를 소유해 Flyway가 표를 만든다.
# btree_gist(예약 겹침 막는 배타 제약)는 여기서 관리자로 미리 만든다 — scene_app은 DB에 CREATE 권한이 없다.
set -eu
: "${SCENE_APP_DB_PASSWORD:?db.env에 SCENE_APP_DB_PASSWORD가 없습니다}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v app_pw="$SCENE_APP_DB_PASSWORD" <<'SQL'
CREATE ROLE scene_app LOGIN PASSWORD :'app_pw';
GRANT CONNECT, TEMP ON DATABASE scene TO scene_app;
CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA public;
ALTER SCHEMA public OWNER TO scene_app;
SQL
