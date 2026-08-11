<#
.SYNOPSIS
    Re-validate every artifact manifest entry for a run (existence, header/signature,
    checksum) via the simulator's validate API.

.PARAMETER RunId
    Required run ID.

.PARAMETER BaseUrl
    Base URL of the running simulator. Default: http://127.0.0.1:8080

.EXAMPLE
    .\scripts\validate.ps1 -RunId RUN-20260808-104100-0001
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$RunId,

    [string]$BaseUrl = "http://127.0.0.1:8080"
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

$ValidateUrl = "$BaseUrl/api/v1/runs/$RunId/validate"
Write-Host "==> POST $ValidateUrl"

try {
    $response = Invoke-RestMethod -Uri $ValidateUrl -Method Post -Body "{}" -ContentType "application/json"
} catch {
    Write-Error "ERROR: validation request failed: $($_.Exception.Message)"
    exit 1
}

Write-Host "runId:                 $RunId"
Write-Host "overallStatus:         $($response.overallStatus)"
Write-Host "validationReportPath:  $($response.validationReportPath)"
