# ---------------------------------------------------------------------------
# RecoSphereAI - stop the deployment without deleting data.
# Volumes and the development stack are left untouched.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [switch]$RemoveContainers
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $deployRoot '.env.deploy'
$composeFile = Join-Path $deployRoot 'docker-compose.deploy.yml'

if ($RemoveContainers) {
    & docker compose --env-file $envFile -f $composeFile down
} else {
    & docker compose --env-file $envFile -f $composeFile stop
}
exit $LASTEXITCODE
