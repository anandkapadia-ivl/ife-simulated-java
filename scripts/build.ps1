<#
.SYNOPSIS
    Build the ife-java-1gb-simulator Spring Boot jar via the Maven Wrapper.

.DESCRIPTION
    Runs `.\mvnw.cmd -q -DskipTests package` from the project root and reports
    success/failure clearly. Must be run from the project root (CWD = project root).

.EXAMPLE
    .\scripts\build.ps1
#>
param()

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir

Set-Location $ProjectRoot

$mvnw = Join-Path $ProjectRoot "mvnw.cmd"
if (-not (Test-Path $mvnw)) {
    Write-Error "ERROR: mvnw.cmd (Maven Wrapper) not found in ${ProjectRoot}"
    exit 1
}

Write-Host "==> Building ife-java-1gb-simulator (mvnw.cmd -q -DskipTests package)..."

& $mvnw -q -DskipTests package
$exitCode = $LASTEXITCODE

if ($exitCode -eq 0) {
    Write-Host "==> BUILD SUCCESS: jar produced under target/"
    exit 0
} else {
    Write-Error "==> BUILD FAILED (exit code $exitCode)"
    exit $exitCode
}
