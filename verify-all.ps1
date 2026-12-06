param()
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
& "$root\build.ps1" -f "$root\pom.xml" test
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$frontends = @(
  "$root\shared-platform\frontend\shared-kit",
  "$root\poc-1-account-management\frontend",
  "$root\poc-2-payment-platform\frontend",
  "$root\poc-3-integration-platform\frontend",
  "$root\poc-4-settlement-platform\frontend",
  "$root\poc-5-fraud-engine\frontend",
  "$root\poc-6-itsm-automation\frontend"
)
foreach ($fe in $frontends) {
  Write-Host "Checking / building React Hooks UI $fe ..." -ForegroundColor Cyan
  & npm --prefix $fe run check
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
Write-Host "ALL BACKEND & REACT HOOKS FRONTEND CHECKS PASSED!" -ForegroundColor Green
