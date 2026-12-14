# ---------------------------------------------------------------------------
# RecoSphereAI - build both applications
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\build.ps1
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\build.ps1 -SkipTests
# ---------------------------------------------------------------------------

[CmdletBinding()]
param(
    [switch]$SkipTests
)

$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'env.ps1')

& (Join-Path $PSScriptRoot 'verify-storage.ps1')
$guardExit = $LASTEXITCODE
if ($null -ne $guardExit -and $guardExit -ne 0) { exit $guardExit }

$mavenArgs = @('-B', '-ntp', '-f', (Join-Path $RecoSphereRoot 'backend\pom.xml'), 'package')
if ($SkipTests) { $mavenArgs += '-DskipTests' }

Write-Output '--- backend: mvn package ---'
& mvn @mavenArgs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Push-Location (Join-Path $RecoSphereRoot 'frontend')
try {
    Write-Output '--- frontend: npm run build ---'
    & npm.cmd run build
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
finally {
    Pop-Location
}

Write-Output 'Build completed.'
