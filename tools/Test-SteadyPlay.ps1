<#
Run from the SteadyPlay checkout after a successful debug build.
-VerifyOnly validates local files without connecting to any phone.
-RunChecks also installs the test package and starts a new, isolated QA session.
#>
[CmdletBinding()]
param(
    [string] $Serial,
    [switch] $RunChecks,
    [switch] $VerifyOnly
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$apkRoot = Join-Path $project 'app\build\outputs\apk'

function Get-SteadyPlayApk {
    param([string] $Variant, [string] $ExpectedPackage)
    $folder = Join-Path $apkRoot $Variant
    $metadata = Join-Path $folder 'output-metadata.json'
    if (!(Test-Path -LiteralPath $metadata -PathType Leaf)) {
        throw "Missing $Variant build. Run .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest first."
    }
    $details = Get-Content -LiteralPath $metadata -Raw | ConvertFrom-Json
    if ($details.applicationId -ne $ExpectedPackage -or $details.elements.Count -ne 1) {
        throw "Unexpected package or split APK for $Variant."
    }
    $item = $details.elements[0]
    $name = if ($ExpectedPackage -eq 'dev.steadyplay') { 'app-debug.apk' } else { 'app-debug-androidTest.apk' }
    if ($item.outputFile -ne $name) { throw "Unexpected output name for $Variant." }
    if ($ExpectedPackage -eq 'dev.steadyplay') {
        $config = Get-Content -LiteralPath (Join-Path $project 'app\build.gradle') -Raw
        $version = [regex]::Match($config, "versionName\s+'([^']+)'").Groups[1].Value
        if (!$version -or $item.versionName -ne $version) { throw 'Version mismatch. Rebuild the app first.' }
        Write-Host "SteadyPlay $version (debug)"
    }
    $file = Get-Item -LiteralPath (Join-Path $folder $name)
    if ($file.Length -le 0) { throw "Empty $name" }
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash
    Write-Host "$name  SHA-256 $hash"
    return $file.FullName
}

$main = Get-SteadyPlayApk 'debug' 'dev.steadyplay'
if ($RunChecks) { $test = Get-SteadyPlayApk 'androidTest\debug' 'dev.steadyplay.test' }
if ($VerifyOnly) { return }

$adb = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
if (!$adb -and $env:ANDROID_HOME) { $adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }
if (!$adb -or !(Test-Path -LiteralPath $adb -PathType Leaf)) {
    throw 'Add Android platform-tools to PATH or set ANDROID_HOME to your Android SDK.'
}
$devices = @(& $adb devices)
if ($LASTEXITCODE -ne 0) { throw 'ADB device discovery failed.' }
$ready = @($devices | ForEach-Object { if ($_ -match '^(\S+)\s+device\s*$') { $Matches[1] } })
if (!$Serial) {
    if ($ready.Count -ne 1) { throw 'Connect one authorized test phone or specify -Serial from adb devices.' }
    $Serial = $ready[0]
}
if ($ready -cnotcontains $Serial) { throw 'The selected device is offline, unauthorized or missing.' }

function Invoke-SteadyPlayAdb {
    param([string[]] $Arguments, [string] $Expected)
    $output = & $adb -s $Serial @Arguments
    $result = $LASTEXITCODE
    $output | ForEach-Object { Write-Host $_ }
    $lines = $output -join [Environment]::NewLine
    if ($result -ne 0 -or $lines -match 'INSTALL_FAILED|STEADYPLAY_FAIL|INSTRUMENTATION_FAILED|Error:' -or
        ($Expected -and $lines -notmatch $Expected)) {
        throw 'ADB operation failed. Review the output above. The script never uninstalls packages or clears app data.'
    }
}

Write-Host "Installing on $Serial. Approve any USB installation prompts on the phone."
Invoke-SteadyPlayAdb @('install', '-r', $main) 'Success'
if ($RunChecks) {
    Invoke-SteadyPlayAdb @('install', '-r', '-t', $test) 'Success'
    Write-Host 'Keep SteadyPlay in the foreground until the isolated QA run ends.'
    Invoke-SteadyPlayAdb @('shell', 'am', 'instrument', '-w', 'dev.steadyplay.test/dev.steadyplay.qa.SmokeRunner') 'STEADYPLAY_PASS'
}
Invoke-SteadyPlayAdb @('shell', 'am', 'start', '-W', '-n', 'dev.steadyplay/.MainActivity') 'Status:\s+ok'
