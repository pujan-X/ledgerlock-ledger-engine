#!/usr/bin/env pwsh
param(
    [string]$BaseHost = "localhost",
    [int]$BasePort = 8080,
    [int]$DurationSeconds = 30,
    [int]$SetupUsers = 50,
    [int]$HotThreads = 100,
    [int]$SpreadThreads = 200,
    [int]$RetryThreads = 100,
    [int]$MixedThreads = 100,
    [string]$AdminEmail = "admin@ledgerlock.local",
    [string]$AdminPassword = "replace-with-strong-16char-admin-passphrase",
    [string]$JMeterBin = "jmeter",
    [switch]$SkipSqlCheck
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent $scriptDir
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$resultsFile = Join-Path $scriptDir "results-$timestamp.jtl"
$reportDir = Join-Path $scriptDir "report-$timestamp"

Write-Host "Running LedgerLock JMeter load test in non-GUI mode..."
& $JMeterBin -n `
    -t (Join-Path $scriptDir "ledger-load-test.jmx") `
    -l $resultsFile `
    -e -o $reportDir `
    "-JbaseHost=$BaseHost" `
    "-JbasePort=$BasePort" `
    "-JdurationSeconds=$DurationSeconds" `
    "-JsetupUsers=$SetupUsers" `
    "-JhotThreads=$HotThreads" `
    "-JspreadThreads=$SpreadThreads" `
    "-JretryThreads=$RetryThreads" `
    "-JmixedThreads=$MixedThreads" `
    "-JadminEmail=$AdminEmail" `
    "-JadminPassword=$AdminPassword"

if ($LASTEXITCODE -ne 0) {
    throw "JMeter exited with non-zero code $LASTEXITCODE"
}

if (-not $SkipSqlCheck) {
    Write-Host "Verifying PostgreSQL zero-sum currency conservation..."
    $dbUser = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "ledgerlock" }
    $dbName = if ($env:POSTGRES_DB) { $env:POSTGRES_DB } else { "ledgerlock" }
    Push-Location $repoRoot
    try {
        $nonZero = docker compose exec -T postgres psql -U $dbUser -d $dbName -Atc `
            "SELECT COUNT(*) FROM (SELECT currency FROM accounts GROUP BY currency HAVING SUM(cached_balance) <> 0) t;"
        if ($LASTEXITCODE -ne 0) {
            throw "PostgreSQL conservation query failed"
        }
        if ([int]$nonZero.Trim() -ne 0) {
            throw "Conservation check failed: $nonZero currencies have non-zero account sum!"
        }
        Write-Host "SQL Conservation Check PASSED (all currencies sum to 0.0000)."
    } finally {
        Pop-Location
    }
}

Write-Host "HTML Dashboard generated at: $reportDir\index.html"
