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

# 1. Verify Java 21 upfront (JMeter Groovy scripts fail on unsupported/newer JDKs such as Java 25)
$javaExe = if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    Join-Path $env:JAVA_HOME "bin\java.exe"
} else {
    "java"
}

$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
    $javaVersionLines = & $javaExe -version 2>&1
    $javaCheckExit = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $prevEap
}

$javaVersionText = ($javaVersionLines | Out-String).Trim()
if ($javaCheckExit -ne 0 -or $javaVersionText -notmatch 'version "21(\.|")') {
    Write-Host "FAILED: Java 21 is required to run the LedgerLock JMeter load test." -ForegroundColor Red
    Write-Host "Detected from '$javaExe': $javaVersionText" -ForegroundColor Red
    Write-Host "Set JAVA_HOME to a JDK 21 directory and ensure JDK 21 bin is first on PATH." -ForegroundColor Yellow
    exit 1
}
Write-Host "Verified Java 21 runtime ($javaExe)."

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
    Write-Host "FAILED: JMeter exited with non-zero code $LASTEXITCODE." -ForegroundColor Red
    exit 1
}

# 2. Enforce strict result validation gates against the recorded JTL before any PASS/SQL checks
if (-not (Test-Path $resultsFile)) {
    Write-Host "FAILED: JMeter results file was not created at $resultsFile." -ForegroundColor Red
    exit 1
}

$samples = @(Import-Csv -Path $resultsFile)
$totalSamples = $samples.Count
if ($totalSamples -lt 100) {
    Write-Host "FAILED: Only $totalSamples samples were recorded (minimum required: 100)." -ForegroundColor Red
    exit 1
}

$setupSamples = @($samples | Where-Object { $_.label -like "Setup - *" })
$failedSetup = @($setupSamples | Where-Object { $_.success -ne "true" })
if ($setupSamples.Count -eq 0 -or $failedSetup.Count -gt 0) {
    Write-Host "FAILED: Setup thread group failed ($($failedSetup.Count) failed of $($setupSamples.Count) setup samples)." -ForegroundColor Red
    exit 1
}

$reconSamples = @($samples | Where-Object { $_.label -eq "Teardown - Run Reconciliation" })
$failedRecon = @($reconSamples | Where-Object { $_.success -ne "true" -or $_.responseCode -ne "200" })
if ($reconSamples.Count -eq 0 -or $failedRecon.Count -gt 0) {
    Write-Host "FAILED: Reconciliation did not return OK (samples=$($reconSamples.Count), failed=$($failedRecon.Count))." -ForegroundColor Red
    exit 1
}

foreach ($prefix in @("A - ", "B - ", "C1 - ", "C2 - ", "D[0-3] - ")) {
    $scenSamples = @($samples | Where-Object { $_.label -like "$prefix*" })
    if ($scenSamples.Count -eq 0) {
        Write-Host "FAILED: Expected samples matching '$prefix*' but 0 were recorded." -ForegroundColor Red
        exit 1
    }
}

$errorSamples = @($samples | Where-Object { $_.success -ne "true" })
$errorRatePct = ($errorSamples.Count * 100.0) / $totalSamples
if ($errorRatePct -gt 1.0) {
    Write-Host ("FAILED: Error rate {0:N2}% exceeds 1.00% threshold ({1}/{2} samples failed)." -f $errorRatePct, $errorSamples.Count, $totalSamples) -ForegroundColor Red
    exit 1
}

# 3. Verify PostgreSQL zero-sum currency conservation
if (-not $SkipSqlCheck) {
    Write-Host "Verifying PostgreSQL zero-sum currency conservation..."
    $dbUser = if ($env:POSTGRES_USER) { $env:POSTGRES_USER } else { "ledgerlock" }
    $dbName = if ($env:POSTGRES_DB) { $env:POSTGRES_DB } else { "ledgerlock" }
    Push-Location $repoRoot
    try {
        $nonZero = docker compose exec -T postgres psql -U $dbUser -d $dbName -Atc `
            "SELECT COUNT(*) FROM (SELECT currency FROM accounts GROUP BY currency HAVING SUM(cached_balance) <> 0) t;"
        if ($LASTEXITCODE -ne 0) {
            Write-Host "FAILED: PostgreSQL conservation query failed (exit $LASTEXITCODE)." -ForegroundColor Red
            exit 1
        }
        if ([int]$nonZero.Trim() -ne 0) {
            Write-Host "FAILED: SQL conservation check failed ($nonZero currencies have non-zero sum)." -ForegroundColor Red
            exit 1
        }
        Write-Host "SQL Conservation Check PASSED (all currencies sum to 0.0000)."
    } finally {
        Pop-Location
    }
}

Write-Host ("LOAD TEST PASSED: totalSamples={0}, errorRate={1:N2}%, setupSamples={2}, reconciliation=OK" -f $totalSamples, $errorRatePct, $setupSamples.Count)
Write-Host "HTML Dashboard generated at: $reportDir\index.html"
