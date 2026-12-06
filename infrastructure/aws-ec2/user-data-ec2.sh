#!/usr/bin/env bash
set -euo pipefail

# AWS EC2 User-Data bootstrap (Amazon Linux 2023 / Ubuntu 24.04)
if command -v dnf >/dev/null 2>&1; then
  dnf update -y
  dnf install -y docker git java-21-amazon-corretto-headless nodejs npm
  systemctl enable --now docker
  usermod -aG docker ec2-user || true
elif command -v apt-get >/dev/null 2>&1; then
  apt-get update -y
  apt-get install -y docker.io docker-compose-v2 git openjdk-21-jdk nodejs npm
  systemctl enable --now docker
  usermod -aG docker ubuntu || true
fi

if ! docker compose version >/dev/null 2>&1; then
  mkdir -p /usr/local/lib/docker/cli-plugins
  curl -SL "https://github.com/docker/compose/releases/download/v2.32.4/docker-compose-linux-$(uname -m)" \
    -o /usr/local/lib/docker/cli-plugins/docker-compose
  chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
fi

if [ ! -f /swapfile ]; then
  fallocate -l 4G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

APP_DIR=/opt/enterprise-banking-suite
if [ ! -d "$APP_DIR" ]; then
  git clone https://github.com/sumittlearnbay/bankingrepo.git "$APP_DIR"
else
  git -C "$APP_DIR" pull origin main
fi

cd "$APP_DIR"
npm install
npm run build

docker compose \
  -f infrastructure/compose/docker-compose.yml \
  -f infrastructure/compose/docker-compose.services.yml \
  -f infrastructure/aws-ec2/docker-compose.ec2.yml \
  up -d --build
