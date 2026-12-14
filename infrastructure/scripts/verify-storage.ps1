# ---------------------------------------------------------------------------
# RecoSphereAI - storage guard
#
# Fails when C: free space is below a hard limit and warns below a soft limit.
# Also verifies that the project root is on E:.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\verify-storage.ps1
# ---------------------------------------------------------------------------

[CmdletBinding()]
param(
    [double]$WarnBelowGb = 5.0,
    [double]$FailBelowGb = 3.0
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if ($RecoSphereRoot -notlike 'E:*') {
    Write-Error "Project root must be on E:, but is '$RecoSphereRoot'."
    exit 1
}

$c = Get-Volume -DriveLetter C
$e = Get-Volume -DriveLetter E
$freeC = [math]::Round($c.SizeRemaining / 1GB, 2)
$freeE = [math]::Round($e.SizeRemaining / 1GB, 2)
$totalC = [math]::Round($c.Size / 1GB, 2)
$totalE = [math]::Round($e.Size / 1GB, 2)

Write-Output "C: $freeC GB free of $totalC GB"
Write-Output "E: $freeE GB free of $totalE GB"

if ($freeC -lt $FailBelowGb) {
    Write-Error "C: free space is critically low ($freeC GB < $FailBelowGb GB). Stop and free space before building."
    exit 1
}

if ($freeC -lt $WarnBelowGb) {
    Write-Warning "C: free space is low ($freeC GB < $WarnBelowGb GB). Avoid new C: writes."
}

$mustExist = @(
    (Join-Path $RecoSphereRoot 'backend'),
    (Join-Path $RecoSphereRoot 'frontend'),
    (Join-Path $RecoSphereRoot '.cache\maven'),
    (Join-Path $RecoSphereRoot '.cache\npm'),
    (Join-Path $RecoSphereRoot '.cache\temp')
)

foreach ($path in $mustExist) {
    if (-not (Test-Path $path)) {
        Write-Error "Required project path is missing: $path"
        exit 1
    }
}

Write-Output "Storage guard passed."
