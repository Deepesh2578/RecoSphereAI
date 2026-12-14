# ---------------------------------------------------------------------------
# RecoSphereAI - start the local single-host HTTPS deployment.
# Preserves the development storage-only Compose stack.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [switch]$NoBuild
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $deployRoot '.env.deploy'
$composeFile = Join-Path $deployRoot 'docker-compose.deploy.yml'

if (-not (Test-Path $envFile)) {
    Write-Error 'deploy/.env.deploy is missing. Run init-deploy-env.ps1 first.'
    exit 1
}
if (-not (Test-Path (Join-Path $deployRoot 'certs\server.crt'))) {
    Write-Error 'TLS certificate is missing. Run generate-certs.ps1 first.'
    exit 1
}

& docker compose --env-file $envFile -f $composeFile config --quiet
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$arguments = @('compose', '--env-file', $envFile, '-f', $composeFile, 'up', '-d')
if (-not $NoBuild) {
    $arguments += '--build'
}

& docker @arguments
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& docker compose --env-file $envFile -f $composeFile ps
