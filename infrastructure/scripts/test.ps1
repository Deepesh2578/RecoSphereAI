# ---------------------------------------------------------------------------
# RecoSphereAI - run backend and frontend checks
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\test.ps1
# ---------------------------------------------------------------------------

$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'env.ps1')

& (Join-Path $PSScriptRoot 'verify-storage.ps1')
$guardExit = $LASTEXITCODE
if ($null -ne $guardExit -and $guardExit -ne 0) { exit $guardExit }

Write-Output '--- backend: mvn test ---'
& mvn -B -ntp -f (Join-Path $RecoSphereRoot 'backend\pom.xml') test
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Push-Location (Join-Path $RecoSphereRoot 'frontend')
try {
    Write-Output '--- frontend: lint ---'
    & npm.cmd run lint
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Output '--- frontend: test ---'
    & npm.cmd test
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
finally {
    Pop-Location
}

Write-Output 'All checks passed.'
