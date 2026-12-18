# Caddy + 웹 앱(app/dist) + 약관. 빌드 맥락은 레포 루트 (deploy.sh가 웹을 먼저 export)
FROM caddy:2.11-alpine
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY app/dist /srv/web
COPY deploy/web-extra /srv/web-extra
