# ---------------------------------------------------------------------------
# RecoSphereAI - restore rehearsal into a disposable database.
#
# Verifies the checksum, restores into a NEW database named
# recosphere_restore_<timestamp>, prints row counts, then drops only that
# disposable database. The live recosphere database is never touched.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [string]$Dump,
    [switch]$KeepDisposable
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$projectRoot = Split-Path -Parent $deployRoot
$envFile = Join-Path $deployRoot '.env.deploy'
$composeFile = Join-Path $deployRoot 'docker-compose.deploy.yml'
$backupDir = Join-Path $projectRoot 'infrastructure\data\backups'

if (-not $Dump) {
    $latest = Get-ChildItem -Path $backupDir -Filter '*.dump' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if (-not $latest) {
        Write-Error "No backup found in $backupDir. Run backup.ps1 first."
        exit 1
    }
    $Dump = $latest.FullName
}
if (-not (Test-Path $Dump)) {
    Write-Error "Dump not found: $Dump"
    exit 1
}
$sidecar = "$Dump.sha256"
if (-not (Test-Path $sidecar)) {
    Write-Error "Checksum sidecar not found: $sidecar"
    exit 1
}

$expected = ((Get-Content $sidecar -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
$actual = (Get-FileHash -Path $Dump -Algorithm SHA256).Hash.ToLowerInvariant()
if ($expected -ne $actual) {
    Write-Error 'Checksum mismatch; refusing to restore.'
    exit 1
}
Write-Output "Checksum verified: $actual"

$container = (& docker compose --env-file $envFile -f $composeFile ps -q postgres).Trim()
if (-not $container) {
    Write-Error 'Deployment PostgreSQL container is not running.'
    exit 1
}

$stamp = Get-Date -Format 'yyyyMMddHHmmss'
$dbName = "recosphere_restore_$stamp"
$remotePath = '/tmp/recosphere-restore.dump'

& docker cp $Dump "${container}:$remotePath"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$restoreSucceeded = $false
try {
    Write-Output "Creating disposable database $dbName ..."
    & docker exec -u postgres $container psql -U postgres -d postgres -v ON_ERROR_STOP=1 `
        -c "CREATE DATABASE $dbName"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Output 'Restoring ...'
    & docker exec -u postgres $container pg_restore -U postgres -d $dbName `
        --no-owner --no-privileges --exit-on-error $remotePath
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Output '--- restored contents ---'
    & docker exec -u postgres $container psql -U postgres -d $dbName -Atc `
        "SELECT 'flyway_history=' || count(*) FROM flyway_schema_history; SELECT 'catalog_items=' || count(*) FROM catalog_items; SELECT 'users=' || count(*) FROM users; SELECT 'feedback=' || count(*) FROM user_item_feedback; SELECT 'schema_version=' || max(version) FROM flyway_schema_history;"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $restoreSucceeded = $true
} finally {
    & docker exec $container rm -f $remotePath | Out-Null
    if ($restoreSucceeded -and -not $KeepDisposable) {
        Write-Output "Dropping disposable database $dbName ..."
        & docker exec -u postgres $container psql -U postgres -d postgres -v ON_ERROR_STOP=1 `
            -c "DROP DATABASE $dbName"
    } elseif ($KeepDisposable) {
        Write-Output "Kept disposable database $dbName (drop it manually when finished)."
    }
}

if ($restoreSucceeded) {
    Write-Output 'Restore rehearsal completed; live database was not modified.'
} else {
    Write-Error 'Restore rehearsal failed.'
    exit 1
}
