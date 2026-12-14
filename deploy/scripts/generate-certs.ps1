# ---------------------------------------------------------------------------
# RecoSphereAI - local development CA and HTTPS server certificate.
#
# The CA is local-only and NOT publicly trusted. Import ca.crt into the
# current-user trust store only if you want a browser warning-free experience:
#   certutil -addstore -user Root deploy\certs\ca.crt
# Remove it later with:
#   certutil -delstore -user Root <thumbprint shown below>
#
# Keys are unencrypted local development keys, gitignored, and must never be
# reused outside this machine.
# ---------------------------------------------------------------------------
[CmdletBinding()]
param(
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$deployRoot = Split-Path -Parent $PSScriptRoot
$certDir = Join-Path $deployRoot 'certs'
$caKey = Join-Path $certDir 'ca.key'
$caCert = Join-Path $certDir 'ca.crt'
$serverKey = Join-Path $certDir 'server.key'
$serverCsr = Join-Path $certDir 'server.csr'
$serverCert = Join-Path $certDir 'server.crt'
$extFile = Join-Path $certDir 'server.ext'

$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) {
    $candidate = 'C:\Program Files\Git\usr\bin\openssl.exe'
    if (Test-Path $candidate) {
        $openssl = $candidate
    }
}
if (-not $openssl) {
    Write-Error 'OpenSSL was not found. Install Git for Windows or add openssl to PATH.'
    exit 1
}

New-Item -ItemType Directory -Force -Path $certDir | Out-Null
if ((Test-Path $caKey) -or (Test-Path $serverKey)) {
    if (-not $Force) {
        Write-Error 'Certificates already exist. Use -Force to regenerate them.'
        exit 1
    }
}

Write-Output '--- generating local CA ---'
& $openssl req -x509 -newkey rsa:3072 -sha256 -days 3650 -nodes `
    -keyout $caKey -out $caCert `
    -subj '/CN=RecoSphereAI Local Development CA' `
    -addext 'basicConstraints=critical,CA:TRUE,pathlen:0' `
    -addext 'keyUsage=critical,keyCertSign,cRLSign'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Output '--- generating server certificate ---'
& $openssl req -newkey rsa:2048 -sha256 -nodes `
    -keyout $serverKey -out $serverCsr `
    -subj '/CN=localhost'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$ext = @'
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=DNS:localhost,IP:127.0.0.1
'@
[System.IO.File]::WriteAllText($extFile, $ext, (New-Object System.Text.UTF8Encoding($false)))

& $openssl x509 -req -in $serverCsr -CA $caCert -CAkey $caKey -CAcreateserial `
    -out $serverCert -days 825 -sha256 -extfile $extFile
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Remove-Item -Force $serverCsr, $extFile -ErrorAction SilentlyContinue

foreach ($secret in @($caKey, $serverKey)) {
    try {
        & icacls.exe $secret /inheritance:r /grant:r "$($env:USERNAME):(R,W)" | Out-Null
    } catch {
        Write-Warning "Could not tighten the ACL on $secret; verify permissions manually."
    }
}

$certificate = Get-PfxCertificate -FilePath $serverCert
Write-Output ''
Write-Output "CA certificate : $caCert"
Write-Output "Server cert    : $serverCert (SAN: localhost, 127.0.0.1)"
Write-Output "Thumbprint     : $($certificate.Thumbprint)"
Write-Output ''
Write-Output 'The CA is local-only and NOT publicly trusted.'
Write-Output "Trust (optional): certutil -addstore -user Root `"$caCert`""
Write-Output "Remove trust    : certutil -delstore -user Root $($certificate.Thumbprint)"
Write-Output 'Firefox keeps a separate store; import/remove ca.crt there manually.'
