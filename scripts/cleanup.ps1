<#
.SYNOPSIS
    Remove temp scratch files for a run, or purge the entire run directory.
    Never touches anything outside generated-runs\<RunId>\.

.PARAMETER RunId
    Required run ID.

.PARAMETER Purge
    Switch. Without it, only *.tmp files under generated-runs\<RunId>\ are removed.
    With it, the entire generated-runs\<RunId>\ directory is deleted after a warning.

.EXAMPLE
    .\scripts\cleanup.ps1 -RunId RUN-20260808-104100-0001
    .\scripts\cleanup.ps1 -RunId RUN-20260808-104100-0001 -Purge
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$RunId,

    [switch]$Purge
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
Set-Location $ProjectRoot

# Guard against path traversal / accidental escapes outside generated-runs\<RunId>\.
if ($RunId -match "\.\." -or $RunId -match "[\\/]") {
    Write-Error "ERROR: -RunId contains invalid path characters: '$RunId'"
    exit 1
}

$RunDir = Join-Path "generated-runs" $RunId
$RunDirAbs = Join-Path $ProjectRoot $RunDir

if (-not (Test-Path $RunDirAbs)) {
    Write-Error "ERROR: run directory not found: $RunDir"
    exit 1
}

if ($Purge) {
    Write-Host "=================================================================="
    Write-Host "WARNING: about to PERMANENTLY and RECURSIVELY delete:" -ForegroundColor Yellow
    Write-Host "  $RunDirAbs" -ForegroundColor Yellow
    Write-Host "=================================================================="
    Remove-Item -Path $RunDirAbs -Recurse -Force -Confirm:$false
    Write-Host "==> Purged run directory: $RunDir"
} else {
    Write-Host "==> Cleaning temp scratch (*.tmp) files under $RunDir"
    $tmpFiles = Get-ChildItem -Path $RunDirAbs -Recurse -Filter "*.tmp" -File -ErrorAction SilentlyContinue

    if (-not $tmpFiles -or $tmpFiles.Count -eq 0) {
        Write-Host "==> No *.tmp files found under $RunDir."
    } else {
        foreach ($f in $tmpFiles) {
            Write-Host "Removing: $($f.FullName)"
            Remove-Item -Path $f.FullName -Force -Confirm:$false
        }
    }
    Write-Host "==> cleanup.ps1 completed (temp-only mode)."
}
