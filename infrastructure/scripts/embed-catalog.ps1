# ---------------------------------------------------------------------------
# RecoSphereAI - controlled catalog embedding run
#
# Calls the local-only admin endpoint. The backend must be running.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\embed-catalog.ps1
#   ...\embed-catalog.ps1 -Limit 10 -Force
#   ...\embed-catalog.ps1 -Status
# ---------------------------------------------------------------------------

param(
    [int]$Limit = 20,
    [switch]$IncludeInactive,
    [switch]$Force,
    [switch]$Status,
    [string]$BaseUrl = 'http://127.0.0.1:8081'
)

$ErrorActionPreference = 'Stop'

if ($Status) {
    Invoke-RestMethod -Uri "$BaseUrl/api/v1/admin/embeddings/status" |
        ConvertTo-Json -Depth 4
    exit 0
}

$body = @{
    limit = $Limit
    includeInactive = [bool]$IncludeInactive
    force = [bool]$Force
} | ConvertTo-Json

$result = Invoke-RestMethod -Method Post `
    -Uri "$BaseUrl/api/v1/admin/embeddings/run" `
    -ContentType 'application/json' `
    -Body $body `
    -TimeoutSec 900

$result | ConvertTo-Json -Depth 4
