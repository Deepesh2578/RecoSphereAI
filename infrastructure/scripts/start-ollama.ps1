# ---------------------------------------------------------------------------
# RecoSphereAI - start the project-local Ollama server
#
# Uses the portable Ollama binary under .tools, keeps models on E:, binds only
# to loopback, and limits parallelism. No global environment variable is set.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\start-ollama.ps1
# ---------------------------------------------------------------------------

param(
    [string]$Model = 'nomic-embed-text:v1.5'
)

$ErrorActionPreference = 'Stop'
$RecoSphereRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$OllamaHome = Join-Path $RecoSphereRoot '.tools\ollama\v0.40.22'
$OllamaExe = Join-Path $OllamaHome 'ollama.exe'
$ModelsDir = Join-Path $RecoSphereRoot 'models'
$LogDir = Join-Path $RecoSphereRoot '.cache\logs'
$Log = Join-Path $LogDir 'ollama-serve.log'

if (-not (Test-Path $OllamaExe)) {
    throw "Ollama was not found at $OllamaExe. See docs/ollama.md."
}

New-Item -ItemType Directory -Force -Path $ModelsDir, $LogDir | Out-Null

$env:OLLAMA_MODELS = $ModelsDir
$env:OLLAMA_HOST = '127.0.0.1:11434'
$env:OLLAMA_KEEP_ALIVE = '5m'
$env:OLLAMA_NUM_PARALLEL = '1'
$env:OLLAMA_MAX_LOADED_MODELS = '1'
$env:TEMP = Join-Path $RecoSphereRoot '.cache\temp'
$env:TMP = $env:TEMP

$listener = Get-NetTCPConnection -LocalPort 11434 -State Listen -ErrorAction SilentlyContinue |
    Select-Object -First 1
if ($listener) {
    $owner = Get-Process -Id $listener.OwningProcess -ErrorAction SilentlyContinue
    if ($owner -and $owner.Path -eq $OllamaExe) {
        Write-Output "Ollama is already running (PID $($owner.Id))."
    } else {
        throw "Port 11434 is already held by '$($owner.ProcessName)' ($($owner.Path)). Refusing to interfere."
    }
} else {
    $process = Start-Process -FilePath $OllamaExe -ArgumentList @('serve') `
        -RedirectStandardOutput $Log -RedirectStandardError "$Log.err" `
        -PassThru -WindowStyle Hidden
    Write-Output "Started Ollama (PID $($process.Id)). Log: $Log"
}

$version = $null
for ($attempt = 0; $attempt -lt 30; $attempt++) {
    Start-Sleep -Seconds 1
    try {
        $version = Invoke-RestMethod -Uri 'http://127.0.0.1:11434/api/version' -TimeoutSec 2
        if ($version.version) { break }
    } catch { }
}
if (-not $version.version) {
    throw "Ollama did not become ready. Inspect $Log and $Log.err"
}

Write-Output "Ollama version : $($version.version)"
Write-Output "Endpoint       : http://127.0.0.1:11434"
Write-Output "Models dir     : $ModelsDir"

$tags = Invoke-RestMethod -Uri 'http://127.0.0.1:11434/api/tags' -TimeoutSec 5
$installed = @($tags.models | ForEach-Object { $_.name })
if ($installed -contains $Model) {
    Write-Output "Model ready    : $Model"
} else {
    Write-Warning "Model '$Model' is not installed. Run: `"$OllamaExe`" pull $Model"
}
