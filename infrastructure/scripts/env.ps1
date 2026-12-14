# ---------------------------------------------------------------------------
# RecoSphereAI - project-local environment
#
# Usage (from anywhere):
#   . E:\RecoSphereAI\infrastructure\scripts\env.ps1
#
# This only changes the CURRENT PowerShell process (and child processes).
# It never writes user/system environment variables.
# ---------------------------------------------------------------------------

$RecoSphereRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$JdkHome = 'C:\Program Files\Java\jdk-22'
$MavenHome = Join-Path $RecoSphereRoot '.tools\apache-maven-3.9.9'
$NodeHome = 'E:\NOde'

$TempDir = Join-Path $RecoSphereRoot '.cache\temp'
$MavenRepo = Join-Path $RecoSphereRoot '.cache\maven'
$MavenUserHome = Join-Path $RecoSphereRoot '.cache\maven-user'
$NpmCache = Join-Path $RecoSphereRoot '.cache\npm'
$OllamaHome = Join-Path $RecoSphereRoot '.tools\ollama\v0.40.22'
$ModelsDir = Join-Path $RecoSphereRoot 'models'

foreach ($dir in @($TempDir, $MavenRepo, $MavenUserHome, $NpmCache)) {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
}

if (-not (Test-Path (Join-Path $JdkHome 'bin\javac.exe'))) {
    throw "JDK not found at $JdkHome. Phase 2 uses the existing Oracle JDK 22."
}
if (-not (Test-Path (Join-Path $MavenHome 'bin\mvn.cmd'))) {
    throw "Project-local Maven not found at $MavenHome."
}

$env:JAVA_HOME = $JdkHome
$env:MAVEN_HOME = $MavenHome
$env:MAVEN_USER_HOME = $MavenUserHome
$env:MAVEN_OPTS = "-Dmaven.repo.local=$MavenRepo -Djava.io.tmpdir=$TempDir"
$env:npm_config_cache = $NpmCache
$env:NODE_HOME = $NodeHome
$env:TEMP = $TempDir
$env:TMP = $TempDir
$env:Path = "$JdkHome\bin;$MavenHome\bin;$NodeHome;$env:Path"

# Ollama is optional and project-local. Only wire it when the portable binary
# is present; never point at a machine-wide model directory.
if (Test-Path (Join-Path $OllamaHome 'ollama.exe')) {
    $env:OLLAMA_MODELS = $ModelsDir
    $env:OLLAMA_HOST = '127.0.0.1:11434'
    $env:Path = "$OllamaHome;$env:Path"
}

Write-Output "RecoSphereAI environment loaded"
Write-Output "  Project root : $RecoSphereRoot"
Write-Output "  JAVA_HOME    : $env:JAVA_HOME"
Write-Output "  MAVEN_HOME   : $env:MAVEN_HOME"
Write-Output "  Maven repo   : $MavenRepo"
Write-Output "  npm cache    : $NpmCache"
Write-Output "  TEMP/TMP     : $TempDir"
if ($env:OLLAMA_MODELS) {
    Write-Output "  OLLAMA_MODELS: $env:OLLAMA_MODELS"
}
