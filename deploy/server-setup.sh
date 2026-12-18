#!/usr/bin/env bash
# EC2(Amazon Linux 2023, arm64) 처음 한 번: 인스턴스 만들 때 사용자 데이터로 넣는다.
# Docker · compose 플러그인 · 스왑 1GB · journald 보관(14일 · 500MB)
set -euo pipefail

COMPOSE_VERSION=v5.8.1

dnf install -y docker
systemctl enable --now docker

mkdir -p /usr/local/lib/docker/cli-plugins
curl -fsSL -o /usr/local/lib/docker/cli-plugins/docker-compose \
  "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-aarch64"
curl -fsSL -o /tmp/compose.sha256 \
  "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-aarch64.sha256"
(cd /usr/local/lib/docker/cli-plugins && echo "$(cut -d' ' -f1 /tmp/compose.sha256)  docker-compose" | sha256sum -c -)
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

if [[ ! -f /swapfile ]]; then
  dd if=/dev/zero of=/swapfile bs=1M count=1024
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile swap swap defaults 0 0' >> /etc/fstab
fi

mkdir -p /etc/systemd/journald.conf.d
cat > /etc/systemd/journald.conf.d/scene.conf <<'CONF'
[Journal]
Storage=persistent
SystemMaxUse=500M
MaxRetentionSec=14day
CONF
systemctl restart systemd-journald

# 비밀값 자리 (내용은 진이 SSM 세션으로 넣는다)
mkdir -p /etc/scene /opt/scene
touch /etc/scene/scene.env
chmod 600 /etc/scene/scene.env
