# ---------------------------------------------------------------------------
# RecoSphereAI - generate deploy/.env.deploy with strong random passwords.
#
# Values are written to a gitignored file and never printed. Re-run with
# -Force only when you intend to rotate the deployment secrets; rotating them
# before the database volume exists is safe, rotating later requires a
# deliberate database password change procedure.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$target = Join-Path $deployRoot '.env.deploy'

if ((Test-Path $target) -and -not $Force) {
    Write-Error "deploy/.env.deploy already exists. Use -Force to replace it deliberately."
    exit 1
}

function New-Secret {
    $bytes = New-Object byte[] 32
    $rng = New-Object System.Security.Cryptography.RNGCryptoServiceProvider
    try {
        $rng.GetBytes($bytes)
    } finally {
        $rng.Dispose()
    }
    return [Convert]::ToBase64String($bytes).Replace('+', '-').Replace('/', '_').TrimEnd('=')
}

$admin = New-Secret
$owner = New-Secret
$app = New-Secret

$content = @"
# ---------------------------------------------------------------------------
# RecoSphereAI deployment secrets - GENERATED, DO NOT COMMIT.
# Generated $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz') by init-deploy-env.ps1.
# Rotate via the documented procedure; do not paste values into tickets/logs.
# ---------------------------------------------------------------------------
POSTGRES_DB=recosphere
DB_ADMIN_PASSWORD=$admin
DB_OWNER_PASSWORD=$owner
DB_APP_PASSWORD=$app

# Browser origins allowed for state-changing requests (HTTPS only).
ALLOWED_ORIGINS=https://localhost:8443,https://127.0.0.1:8443
# Static address of the nginx container on the internal network.
TRUSTED_PROXY_CIDRS=172.28.0.10/32
# Ollama stays on the host; only host.docker.internal is accepted.
OLLAMA_BASE_URL=http://host.docker.internal:11434

# Demo seed is opt-in. Keep false unless you explicitly want demo catalog rows.
DEPLOY_ALLOW_SEED=false

# Optional one-time administrator bootstrap. Leave blank for normal operation,
# create the admin, then remove these values and restart.
BOOTSTRAP_ADMIN_USERNAME=
BOOTSTRAP_ADMIN_PASSWORD=
"@

[System.IO.File]::WriteAllText($target, $content, (New-Object System.Text.UTF8Encoding($false)))

try {
    & icacls.exe $target /inheritance:r /grant:r "$($env:USERNAME):(R,W)" | Out-Null
    Write-Output "Restricted file ACL to $($env:USERNAME)."
} catch {
    Write-Warning "Could not tighten the file ACL; verify permissions manually."
}

Write-Output "Wrote $target. Secret values were not printed."
Write-Output "Next: generate certificates, then start the deployment."
