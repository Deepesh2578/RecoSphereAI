# ---------------------------------------------------------------------------
# RecoSphereAI - environment verification
#
# Reports actual tool versions and proves that the selected JDK can emit
# Java 21 bytecode (class file major version 65).
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\verify-environment.ps1
# ---------------------------------------------------------------------------

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

function Show-ToolVersion {
    param([string]$Name, [scriptblock]$Command)
    Write-Output "--- $Name ---"

    # java -version writes to stderr; PowerShell 5.1 would otherwise turn that
    # into a terminating error when $ErrorActionPreference is Stop.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & $Command 2>&1
        $code = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previous
    }

    $output | ForEach-Object { Write-Output "$_" }
    if ($code -ne 0) {
        Write-Error "$Name exited with code $code"
        exit 1
    }
}

Write-Output "Project root: $RecoSphereRoot"
Write-Output "Drive: $((Get-Item $RecoSphereRoot).PSDrive.Name):"

Show-ToolVersion 'java -version' { & java -version }
Show-ToolVersion 'javac -version' { & javac -version }
Show-ToolVersion 'mvn -version' { & mvn -version }
Show-ToolVersion 'node --version' { & node --version }
Show-ToolVersion 'npm --version' { & npm.cmd --version }
Show-ToolVersion 'git --version' { & git --version }

$probeDir = Join-Path $RecoSphereRoot '.cache\temp\java-release-probe'
$outDir = Join-Path $probeDir 'out'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$source = Join-Path $probeDir 'ReleaseProbe.java'
[System.IO.File]::WriteAllText(
    $source,
    'public class ReleaseProbe { public static void main(String[] args) { System.out.println("release21-ok"); } }',
    (New-Object System.Text.UTF8Encoding($false)))

& javac --release 21 -d $outDir $source
if ($LASTEXITCODE -ne 0) {
    Write-Error "javac --release 21 failed."
    exit 1
}

$classFile = Join-Path $outDir 'ReleaseProbe.class'
$bytes = [System.IO.File]::ReadAllBytes($classFile)
$major = $bytes[6] * 256 + $bytes[7]
Write-Output "--- Java 21 target check ---"
Write-Output "class file major version: $major (expected 65)"
if ($major -ne 65) {
    Write-Error "Expected Java 21 bytecode (major 65), got $major."
    exit 1
}

& java -cp $outDir ReleaseProbe
if ($LASTEXITCODE -ne 0) {
    Write-Error "Compiled Java 21 probe failed to run."
    exit 1
}

Remove-Item $probeDir -Recurse -Force

Write-Output "Environment verification passed."
