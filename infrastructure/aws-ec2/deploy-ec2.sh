#!/usr/bin/env bash
set -euo pipefail

EC2_HOST="${1:?Usage: ./deploy-ec2.sh <ec2-user@public-ip> [path/to/key.pem]}"
KEY_ARG=""
if [ -n "${2:-}" ]; then
  KEY_ARG="-i $2"
fi

ssh $KEY_ARG -o StrictHostKeyChecking=accept-new "$EC2_HOST" bash -s <<'REMOTE'
set -euo pipefail
APP_DIR=/opt/enterprise-banking-suite
if [ ! -d "$APP_DIR" ]; then
  sudo git clone https://github.com/sumittlearnbay/bankingrepo.git "$APP_DIR"
  sudo chown -R "$USER":"$USER" "$APP_DIR"
fi
cd "$APP_DIR"
git pull origin main
npm install
npm run build
docker compose \
  -f infrastructure/compose/docker-compose.yml \
  -f infrastructure/compose/docker-compose.services.yml \
  -f infrastructure/aws-ec2/docker-compose.ec2.yml \
  up -d --build

for port in 8080 8081 8082 8083 8084 8086 8087 8088; do
  echo "Checking :$port/actuator/health..."
  curl -fsS "http://localhost:$port/actuator/health" || true
  echo ""
done
REMOTE
