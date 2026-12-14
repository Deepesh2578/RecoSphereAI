# ---------------------------------------------------------------------------
# RecoSphereAI - logical PostgreSQL backup into infrastructure/data/backups.
#
# Uses pg_dump inside the database container as the local postgres user, so no
# password is placed on the command line. Writes a SHA-256 sidecar next to the
# dump. Never deletes a previous backup.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [string]$OutDir
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$projectRoot = Split-Path -Parent $deployRoot
$envFile = Join-Path $deployRoot '.env.deploy'
$composeFile = Join-Path $deployRoot 'docker-compose.deploy.yml'
if (-not $OutDir) {
    $OutDir = Join-Path $projectRoot 'infrastructure\data\backups'
}
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$container = (& docker compose --env-file $envFile -f $composeFile ps -q postgres).Trim()
if (-not $container) {
    Write-Error 'Deployment PostgreSQL container is not running.'
    exit 1
}

$dbName = 'recosphere'
$dbLine = Get-Content $envFile | Where-Object { $_ -match '^POSTGRES_DB=' } | Select-Object -First 1
if ($dbLine) {
    $dbName = ($dbLine -split '=', 2)[1].Trim()
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$remotePath = "/tmp/recosphere-$stamp.dump"
$fileName = "recosphere-$stamp.dump"
$target = Join-Path $OutDir $fileName

Write-Output "Creating compressed dump in $container ..."
& docker exec -u postgres $container pg_dump -U postgres -d $dbName -Fc -f $remotePath
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& docker cp "${container}:$remotePath" $target
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& docker exec -u postgres $container rm -f $remotePath | Out-Null

$file = Get-Item $target
if ($file.Length -le 0) {
    Write-Error 'Backup file is empty.'
    exit 1
}
$hash = (Get-FileHash -Path $target -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $fileName" | Set-Content -Path "$target.sha256" -Encoding ascii

Write-Output "Backup   : $target"
Write-Output "Bytes    : $($file.Length)"
Write-Output "SHA-256  : $hash"
Write-Output "Checksum : $target.sha256"
