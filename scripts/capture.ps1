<#
.SYNOPSIS
    Trigger native diagnostic capture for a run, then generate the exact-size
    synthetic artifact variants and merge them into the run's manifest.

.PARAMETER RunId
    Required run ID (as returned by trigger.ps1 / the start API).

.PARAMETER Scenario
    Optional scenario ID. If omitted, resolved via GET /api/v1/runs/<RunId>/status.

.PARAMETER Artifacts
    Comma-separated artifact types to capture natively. Default: logs,memory,execution_state

.PARAMETER Sizes
    Comma-separated type=size pairs passed through to generate_synthetic_artifacts.py.
    Default: logs=500MB,memory=500MB,execution_state=500MB

.PARAMETER BaseUrl
    Base URL of the running simulator. Default: http://127.0.0.1:8080

.EXAMPLE
    .\scripts\capture.ps1 -RunId RUN-20260808-104100-0001
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$RunId,

    [string]$Scenario,

    [string]$Artifacts = "logs,memory,execution_state",

    [string]$Sizes = "logs=500MB,memory=500MB,execution_state=500MB",

    [string]$BaseUrl = "http://127.0.0.1:8080"
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

if ([string]::IsNullOrEmpty($Scenario)) {
    Write-Host "==> -Scenario not given; looking it up via GET /api/v1/runs/$RunId/status"
    try {
        $statusResp = Invoke-RestMethod -Uri "$BaseUrl/api/v1/runs/$RunId/status" -Method Get
    } catch {
        Write-Error "ERROR: could not query status endpoint: $($_.Exception.Message)"
        exit 1
    }
    $Scenario = $statusResp.scenarioId
    if ([string]::IsNullOrEmpty($Scenario)) {
        Write-Error "ERROR: could not resolve scenarioId from status endpoint."
        exit 1
    }
    Write-Host "==> Resolved scenarioId: $Scenario"
}

# --- Step 1: native capture ---
$artifactList = $Artifacts.Split(",") | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" }
$captureBodyObj = @{
    runId     = $RunId
    artifacts = $artifactList
    mode      = "native"
}
$captureBody = $captureBodyObj | ConvertTo-Json -Compress

$captureUrl = "$BaseUrl/api/v1/scenarios/$Scenario/capture"
Write-Host "==> Step 1/2: POST $captureUrl"
Write-Host "    body: $captureBody"

$captureFailed = $false
try {
    $captureResponse = Invoke-RestMethod -Uri $captureUrl -Method Post -Body $captureBody -ContentType "application/json"
} catch {
    Write-Error "ERROR: native capture failed: $($_.Exception.Message)"
    exit 1
}

Write-Host "==> Native capture response:"
Write-Host ($captureResponse | ConvertTo-Json -Depth 10)

# --- Step 2: synthetic artifact generation ---
$runDir = Join-Path "generated-runs" $RunId
Write-Host "==> Step 2/2: generating synthetic size-stress artifacts into $runDir"

$genScript = Join-Path $ScriptDir "generate_synthetic_artifacts.py"

$pythonCmd = "python"
if (Get-Command "python3" -ErrorAction SilentlyContinue) {
    $pythonCmd = "python3"
}

& $pythonCmd $genScript `
    --run-dir $runDir `
    --run-id $RunId `
    --scenario-id $Scenario `
    --sizes $Sizes `
    --seed 20260808
$genExit = $LASTEXITCODE

Write-Host ""
Write-Host "==================== capture.ps1 summary ===================="
Write-Host "runId:              $RunId"
Write-Host "scenarioId:         $Scenario"
Write-Host "native capture:     OK"
Write-Host "synthetic generator exit code: $genExit"
Write-Host "==============================================================="

if ($genExit -ne 0) {
    Write-Error "ERROR: synthetic artifact generation reported failures (exit $genExit)."
    exit $genExit
}

Write-Host "==> capture.ps1 completed successfully."
