param(
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$Serial,
    [Parameter(Mandatory)][ValidateSet(10000, 50000)][int]$Rows,
    [ValidateRange(1, 65535)][int]$AdbPort = 5037
)

$ErrorActionPreference = 'Stop'
if (-not $env:ANDROID_HOME) { throw 'Set ANDROID_HOME to the Android SDK first.' }
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$aapt = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0/aapt.exe'
$artifactRoot = Join-Path $PSScriptRoot '../.gradle/ledger-baseline'
$seedApk = Join-Path $artifactRoot 'seed-app/outputs/apk/release/app-release.apk'
$testApk = Join-Path $artifactRoot 'seed-app/outputs/apk/androidTest/release/app-release-androidTest.apk'
$minifiedApk = Join-Path $artifactRoot 'app/outputs/apk/release/app-release.apk'
$package = 'com.tracker.expensetracker.baseline31qa'
$activity = "$package/com.tracker.expensetracker.MainActivity"
$runner = "$package.test/androidx.test.runner.AndroidJUnitRunner"
$benchmark = 'com.tracker.expensetracker.data.local.LedgerBaselineDeviceTest'

function Invoke-BaselineDevice {
    & $adb -P $AdbPort -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "ADB command failed: $($args[0]) $($args[1])" }
}

function Install-BenchmarkApk([string]$Path, [string]$ExpectedPackage) {
    $metadata = & $aapt dump badging $Path
    $packageLine = "^package: name='" + [regex]::Escape($ExpectedPackage) + "' "
    if ($LASTEXITCODE -ne 0 -or -not ($metadata -match $packageLine)) {
        throw "Unexpected APK for $ExpectedPackage."
    }
    if ($ExpectedPackage -eq $package -and ($metadata -match '^application-debuggable')) {
        throw 'The benchmark target must be non-debuggable.'
    }
    Invoke-BaselineDevice install --no-streaming --user 0 -r $Path
}

function Get-Percentile([int[]]$Samples, [int]$Percentile) {
    $sorted = @($Samples | Sort-Object)
    return $sorted[[int][Math]::Ceiling($sorted.Count * $Percentile / 100.0) - 1]
}

function Get-EstimatedBatteryUse {
    $stats = & $adb -P $AdbPort -s $Serial shell dumpsys batterystats --charged $package
    if ($LASTEXITCODE -eq 0) {
        $stats | Select-String '^\s*Uid.*mAh|^\s*Uid.*:\s*[\d.]+\s*\(' |
            ForEach-Object { $_.Line.Trim() }
    }
}

if ((Invoke-BaselineDevice get-state) -ne 'device') { throw 'Select an unlocked device over ADB.' }
if ((Invoke-BaselineDevice shell am get-current-user) -ne '0') { throw 'Select the primary Android user.' }
Install-BenchmarkApk $seedApk $package
Install-BenchmarkApk $testApk "$package.test"
Write-Output "Model: $(Invoke-BaselineDevice shell getprop ro.product.model)"
Write-Output "Android API: $(Invoke-BaselineDevice shell getprop ro.build.version.sdk)"
Write-Output "ABI: $(Invoke-BaselineDevice shell getprop ro.product.cpu.abi)"
Invoke-BaselineDevice shell free -m | Select-String '^Mem:'

Write-Output 'Repository measurements from the non-debuggable, unminified seed APK:'
$measured = Invoke-BaselineDevice shell am instrument -w -r -e class $benchmark -e ledgerRows $Rows $runner
$measured | Select-String 'ledgerRows=|rangeRows=|samplesPerOperation=|saveP\d+Ms=|query30DaysP\d+Ms=|^OK |^FAILURES|^Tests run:|INSTRUMENTATION_(?:STATUS|RESULT): (?:stack|shortMsg)'
if (-not ($measured -match '^OK \(1 test\)$') -or -not ($measured -match "ledgerRows=$Rows\s*$")) {
    throw 'The ledger fixture failed or did not emit measurements.'
}

Install-BenchmarkApk $minifiedApk $package
Write-Output 'UI measurements from the minified APK with the seeded ledger:'
$batteryBefore = @(Get-EstimatedBatteryUse)
$starts = @(
    foreach ($iteration in 1..21) {
        Invoke-BaselineDevice shell am force-stop $package
        $launch = Invoke-BaselineDevice shell am start -W -n $activity
        $time = [regex]::Match(($launch -join ' '), 'TotalTime:\s+(\d+)')
        if (-not $time.Success -or -not ($launch -match 'LaunchState:\s+COLD')) {
            throw 'Android did not report a cold startup time.'
        }
        if ($iteration -gt 1) { [int]$time.Groups[1].Value }
        Start-Sleep -Milliseconds 750
    }
)
Write-Output "Cold startup TotalTime (ms), 20 launches: $($starts -join ', ')"
Write-Output "Cold startup p50/p95 (ms): $(Get-Percentile $starts 50)/$(Get-Percentile $starts 95)"

$size = (Invoke-BaselineDevice shell wm size | Select-Object -Last 1)
$dimensions = [regex]::Match($size, '(\d+)x(\d+)')
if (-not $dimensions.Success) { throw 'Could not identify display size.' }
$width = [int]$dimensions.Groups[1].Value
$height = [int]$dimensions.Groups[2].Value
$x = [int]($width * 0.5)
$startY = [int]($height * 0.80)
$endY = [int]($height * 0.52)
Start-Sleep -Seconds 2
$memBefore = Invoke-BaselineDevice shell dumpsys meminfo $package
Invoke-BaselineDevice shell dumpsys gfxinfo $package reset | Out-Null
foreach ($iteration in 1..8) {
    $focused = Invoke-BaselineDevice shell dumpsys window | Select-String 'mCurrentFocus='
    if (-not ($focused.Line -match ([regex]::Escape("$package/")))) {
        throw 'The baseline app lost focus. Restore it before repeating the benchmark.'
    }
    Invoke-BaselineDevice shell input swipe $x $startY $x $endY 300
    Start-Sleep -Milliseconds 350
}
Start-Sleep -Seconds 1
Write-Output 'Ledger scroll frames:'
Invoke-BaselineDevice shell dumpsys gfxinfo $package |
    Select-String 'Total frames rendered|Janky frames:|50th percentile|90th percentile|95th percentile|99th percentile'
Write-Output 'PSS before and after scrolling (kB):'
$memBefore | Select-String 'TOTAL PSS:'
Invoke-BaselineDevice shell dumpsys meminfo $package | Select-String 'TOTAL PSS:'

$batteryAfter = @(Get-EstimatedBatteryUse)
if ($batteryBefore.Count -eq 1 -and $batteryAfter.Count -eq 1) {
    Write-Output "Package battery estimate before: $($batteryBefore[0])"
    Write-Output "Package battery estimate after:  $($batteryAfter[0])"
} else {
    Write-Output 'Battery estimate unavailable for this short workload.'
}
