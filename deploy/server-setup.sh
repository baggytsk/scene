#!/usr/bin/env bash
# Lightsail(Amazon Linux 2023, x86_64) 처음 한 번: 인스턴스를 만들 때 시작 스크립트(--user-data)로 넣는다.
# Docker · compose 플러그인 · AWS CLI · 스왑 2GB · journald 보관(14일 · 500MB)
set -euo pipefail

COMPOSE_VERSION=v5.8.1

dnf install -y docker awscli-2
systemctl enable --now docker

mkdir -p /usr/local/lib/docker/cli-plugins
curl -fsSL -o /usr/local/lib/docker/cli-plugins/docker-compose \
  "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-x86_64"
curl -fsSL -o /tmp/compose.sha256 \
  "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-x86_64.sha256"
(cd /usr/local/lib/docker/cli-plugins && echo "$(cut -d' ' -f1 /tmp/compose.sha256)  docker-compose" | sha256sum -c -)
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

# 2GB 메모리라 스왑으로 순간 부족을 받는다 (app · db · caddy 상한 합 약 1.4GB)
if [[ ! -f /swapfile ]]; then
  dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile swap swap defaults 0 0' >> /etc/fstab
fi
echo 'vm.swappiness=10' > /etc/sysctl.d/90-scene.conf
sysctl -p /etc/sysctl.d/90-scene.conf

mkdir -p /etc/systemd/journald.conf.d
cat > /etc/systemd/journald.conf.d/scene.conf <<'CONF'
[Journal]
Storage=persistent
SystemMaxUse=500M
MaxRetentionSec=14day
CONF
systemctl restart systemd-journald

# 비밀값 자리 (내용은 맥에서 deploy.sh --env)
mkdir -p /etc/scene /opt/scene
chmod 700 /etc/scene
