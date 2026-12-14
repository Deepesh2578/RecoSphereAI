# ---------------------------------------------------------------------------
# RecoSphereAI - stop only the project-local Ollama server
#
# Other Ollama installations are never stopped.
# ---------------------------------------------------------------------------

$ErrorActionPreference = 'Stop'
$RecoSphereRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$OllamaHome = Join-Path $RecoSphereRoot '.tools\ollama\v0.40.22'

$processes = Get-Process ollama -ErrorAction SilentlyContinue |
    Where-Object { $_.Path -and $_.Path.StartsWith($OllamaHome, [System.StringComparison]::OrdinalIgnoreCase) }

if (-not $processes) {
    Write-Output "No project-local Ollama process is running."
    exit 0
}

foreach ($process in $processes) {
    Stop-Process -Id $process.Id -Force
    Write-Output "Stopped Ollama PID $($process.Id)."
}

Write-Output "Model files under models\ were left untouched."
