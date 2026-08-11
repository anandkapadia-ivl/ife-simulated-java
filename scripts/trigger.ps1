<#
.SYNOPSIS
    Start a scenario run against the ife-java-1gb-simulator REST API.

.PARAMETER Scenario
    Required scenario ID. One of:
      JAVA-MEM-REFERENCE-LEAK-001
      JAVA-CONC-THREAD-DEADLOCK-001
      JAVA-POOL-CONNECTION-EXHAUSTION-001

.PARAMETER BaseUrl
    Base URL of the running simulator. Default: http://127.0.0.1:8080

.EXAMPLE
    .\scripts\trigger.ps1 -Scenario JAVA-MEM-REFERENCE-LEAK-001
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$Scenario,

    [string]$BaseUrl = "http://127.0.0.1:8080"
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

$Url = "$BaseUrl/api/v1/scenarios/$Scenario/start"
Write-Host "==> POST $Url"

try {
    $response = Invoke-RestMethod -Uri $Url -Method Post -Body "{}" -ContentType "application/json"
} catch {
    Write-Error "ERROR: scenario start failed: $($_.Exception.Message)"
    exit 1
}

$runId = $response.runId
$correlationId = $response.correlationId

if ([string]::IsNullOrEmpty($runId)) {
    Write-Error "ERROR: could not parse 'runId' from response: $($response | ConvertTo-Json -Compress)"
    exit 1
}

$lastRunIdPath = Join-Path $ProjectRoot ".last-run-id"
Set-Content -Path $lastRunIdPath -Value $runId -NoNewline

Write-Host "runId: $runId"
Write-Host "correlationId: $correlationId"
Write-Host "==> Wrote runId to .\.last-run-id"
