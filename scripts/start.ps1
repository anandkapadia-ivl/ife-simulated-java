<#
.SYNOPSIS
    Launch the ife-java-1gb-simulator jar as a detached background process and
    poll its /health endpoint until it reports UP.

.PARAMETER EnvName
    Logical environment name exported as IFE_ENVIRONMENT_NAME. Default: local.

.PARAMETER Port
    HTTP port to run the simulator on, exported as SERVER_PORT. Default: 8080.

.EXAMPLE
    .\scripts\start.ps1
    .\scripts\start.ps1 -EnvName qa -Port 8090
#>
param(
    [string]$EnvName = "local",
    [int]$Port = 8080
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

$JarPath = Join-Path $ProjectRoot "target\ife-java-1gb-simulator-1.0.0.jar"
if (-not (Test-Path $JarPath)) {
    Write-Error "ERROR: $JarPath not found. Run .\scripts\build.ps1 first."
    exit 1
}

New-Item -ItemType Directory -Force -Path (Join-Path $ProjectRoot "generated-runs") | Out-Null

$env:ENABLE_IFE_SIMULATION = "true"
$env:IFE_ENVIRONMENT_NAME = $EnvName
$env:SERVER_PORT = "$Port"

Write-Host "==> Starting ife-java-1gb-simulator (env-name=$EnvName, port=$Port)..."

$logPath = Join-Path $ProjectRoot "generated-runs\app.log"
if (-not (Test-Path $logPath)) {
    New-Item -ItemType File -Path $logPath | Out-Null
}

$process = Start-Process -FilePath "java" `
    -ArgumentList @("-jar", $JarPath) `
    -RedirectStandardOutput $logPath `
    -RedirectStandardError $logPath `
    -PassThru `
    -WindowStyle Hidden

$pidFile = Join-Path $ProjectRoot "ife-simulator.pid"
Set-Content -Path $pidFile -Value $process.Id -NoNewline

Write-Host "==> Launched PID $($process.Id). Logs: generated-runs\app.log"

$healthUrl = "http://127.0.0.1:$Port/health"
$maxWaitSeconds = 60
$pollIntervalSeconds = 2
$elapsed = 0

Write-Host "==> Polling $healthUrl for readiness (timeout ${maxWaitSeconds}s)..."

while ($elapsed -lt $maxWaitSeconds) {
    try {
        $resp = Invoke-RestMethod -Uri $healthUrl -Method Get -TimeoutSec 5
        if ($resp.status -eq "UP") {
            Write-Host "Simulator is UP (PID $($process.Id))"
            exit 0
        }
    } catch {
        # Not up yet; ignore and retry.
    }
    Start-Sleep -Seconds $pollIntervalSeconds
    $elapsed += $pollIntervalSeconds
}

Write-Error "ERROR: Simulator did not report UP within ${maxWaitSeconds}s."
Write-Host "The process (PID $($process.Id)) has been left running. Check generated-runs\app.log for details." -ForegroundColor Yellow
exit 1
