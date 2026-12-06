param(
    [string]$PythonExe = "",
    [string]$KeyFile = ""
)
$ErrorActionPreference = "Stop"
$serviceRoot = $PSScriptRoot
$runtimeDir = Join-Path $serviceRoot ".runtime"
New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
if (-not $PythonExe) {
    $PythonExe = Join-Path $serviceRoot ".venv/Scripts/python.exe"
}
if (-not (Test-Path -LiteralPath $PythonExe -PathType Leaf)) {
    throw "Python not found. Install requirements in .venv, or pass -PythonExe with an installed interpreter."
}
$PythonExe = (Resolve-Path -LiteralPath $PythonExe).Path
if (-not $KeyFile) { $KeyFile = Join-Path $runtimeDir "api-key.txt" }
if (-not (Test-Path -LiteralPath $KeyFile)) {
    $randomBytes = New-Object byte[] 48
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($randomBytes) } finally { $random.Dispose() }
    [System.IO.File]::WriteAllText($KeyFile, [Convert]::ToBase64String($randomBytes))
    # Restrict the locally generated secret to this Windows account.
    $account = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
    & icacls.exe $KeyFile /inheritance:r /grant:r "${account}:(F)" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Could not restrict API key file permissions" }
}
$KeyFile = (Resolve-Path -LiteralPath $KeyFile).Path
$apiKey = [System.IO.File]::ReadAllText($KeyFile).Trim()
if ($apiKey.Length -lt 32 -or $apiKey -match '[^\x21-\x7E]') {
    throw "API key must have at least 32 printable ASCII characters without spaces"
}
$existing = Get-NetTCPConnection -LocalAddress 127.0.0.1 -LocalPort 8011 -State Listen -ErrorAction SilentlyContinue
if ($existing) { throw "Port 8011 is already in use. Inspect the existing service before restarting." }
$oldKeyFile = $env:FACE_PAD_API_KEY_FILE
try {
    $env:FACE_PAD_API_KEY_FILE = $KeyFile
    $runner = Join-Path $serviceRoot "run.py"
    $process = Start-Process -FilePath $PythonExe -ArgumentList ('"' + $runner + '"') `
        -WorkingDirectory $serviceRoot -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runtimeDir "stdout.log") `
        -RedirectStandardError (Join-Path $runtimeDir "stderr.log")
} finally { $env:FACE_PAD_API_KEY_FILE = $oldKeyFile }
$process.Id | Set-Content (Join-Path $runtimeDir "pid.txt")
$deadline = [DateTime]::UtcNow.AddSeconds(45)
while ([DateTime]::UtcNow -lt $deadline) {
    if ($process.HasExited) { throw "PAD process exited; inspect .runtime/stderr.log" }
    try {
        $health = Invoke-RestMethod -Uri "http://127.0.0.1:8011/health" -Headers @{"X-API-Key"=$apiKey} -TimeoutSec 2
        if ($health.ready -and $health.modelVersion -eq "sfaf-b6d5f04ad787-v1") {
            Write-Output "PAD ready at http://127.0.0.1:8011 (PID $($process.Id)); key file: $KeyFile"
            exit 0
        }
    } catch { }
    Start-Sleep -Milliseconds 250
}
throw "PAD readiness timed out; inspect .runtime/stderr.log"
