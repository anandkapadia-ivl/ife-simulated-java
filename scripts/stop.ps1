<#
.SYNOPSIS
    Stop a scenario run via the REST API and, optionally, terminate the
    background simulator process started by start.ps1.

.PARAMETER RunId
    Required run ID.

.PARAMETER Scenario
    Optional scenario ID. If omitted, resolved via GET /api/v1/runs/<RunId>/status.

.PARAMETER KillProcess
    Switch. If given, reads the PID from .\ife-simulator.pid and terminates it.

.PARAMETER BaseUrl
    Base URL of the running simulator. Default: http://127.0.0.1:8080

.EXAMPLE
    .\scripts\stop.ps1 -RunId RUN-20260808-104100-0001 -KillProcess
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$RunId,

    [string]$Scenario,

    [switch]$KillProcess,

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

$stopUrl = "$BaseUrl/api/v1/scenarios/$Scenario/stop"
$stopBody = @{ runId = $RunId } | ConvertTo-Json -Compress

Write-Host "==> POST $stopUrl"
Write-Host "    body: $stopBody"

try {
    $response = Invoke-RestMethod -Uri $stopUrl -Method Post -Body $stopBody -ContentType "application/json"
} catch {
    Write-Error "ERROR: scenario stop failed: $($_.Exception.Message)"
    exit 1
}

Write-Host "==> Scenario stopped:"
Write-Host ($response | ConvertTo-Json -Depth 10)

if ($KillProcess) {
    $pidFile = Join-Path $ProjectRoot "ife-simulator.pid"
    if (Test-Path $pidFile) {
        $procId = Get-Content $pidFile -Raw
        $procId = $procId.Trim()
        Write-Host "==> -KillProcess given; terminating PID $procId"
        try {
            Stop-Process -Id $procId -Force -Confirm:$false
            Write-Host "==> Terminated PID $procId"
        } catch {
            Write-Warning "WARNING: could not terminate PID $procId (already stopped?): $($_.Exception.Message)"
        }
        Remove-Item -Path $pidFile -Force
    } else {
        Write-Warning "WARNING: -KillProcess given but $pidFile was not found; nothing to terminate."
    }
}

Write-Host "==> stop.ps1 completed."
