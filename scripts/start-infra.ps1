$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
docker compose -f "$root\infrastructure\compose\docker-compose.yml" up -d
Write-Host "Waiting for Keycloak, Grafana, Prometheus, Tempo, Kafka UI..." -ForegroundColor Cyan
docker compose -f "$root\infrastructure\compose\docker-compose.yml" ps
