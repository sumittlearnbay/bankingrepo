param(
    [Parameter(Mandatory=$true)][string]$Ec2Host,
    [Parameter(Mandatory=$false)][string]$KeyPath = ""
)
$ErrorActionPreference = 'Stop'
$sshArgs = @('-o', 'StrictHostKeyChecking=accept-new')
if ($KeyPath -ne '') { $sshArgs += @('-i', $KeyPath) }
$cmd = 'set -euo pipefail; APP_DIR=/opt/enterprise-banking-suite; if [ ! -d "$APP_DIR" ]; then sudo git clone https://github.com/sumittlearnbay/bankingrepo.git "$APP_DIR"; sudo chown -R "$USER":"$USER" "$APP_DIR"; fi; cd "$APP_DIR"; git pull origin main; npm install; npm run build; docker compose -f infrastructure/compose/docker-compose.yml -f infrastructure/compose/docker-compose.services.yml -f infrastructure/aws-ec2/docker-compose.ec2.yml up -d --build'
& ssh @sshArgs $Ec2Host $cmd
