<#
.SYNOPSIS
Checks both local APKs, a physical Android phone and the exact installed builds.
.DESCRIPTION
No install unless -Install is supplied. No input events, grants, data clearing,
uninstalls or screen capture. -VerifyOnly checks just the two local SHA-256s.
Use -Serial if adb lists multiple authorized devices.
#>
[CmdletBinding(DefaultParameterSetName = 'Device')]
param(
    [Parameter(ParameterSetName = 'Device')][string]$Serial,
    [Parameter(ParameterSetName = 'Device')][switch]$Install,
    [Parameter(ParameterSetName = 'Device')][switch]$PassThru,
    [Parameter(ParameterSetName = 'Files', Mandatory = $true)][switch]$VerifyOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$builds = Join-Path (Split-Path -Parent $PSScriptRoot) 'Builds'
$rows = Get-Content -LiteralPath (Join-Path $builds 'SHA256SUMS.txt')
$packages = [ordered]@{
    'dev.steadyplay.companion' = 'SteadyPlay-Companion.apk'
    'dev.steadyplay.rangelab'  = 'Range-Lab.apk'
}
$hashes = @{}
foreach ($file in $packages.Values) {
    $pattern = '^([a-fA-F0-9]{64})\s+\*?(?:\.[\\/])?' + [regex]::Escape($file) + '\s*$'
    $digests = @(foreach ($row in $rows) {
        if ($row -cmatch $pattern) { $Matches[1] }
    })
    if ($digests.Count -ne 1) { throw "Expected one SHA256SUMS.txt entry for $file." }
    $digest = (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $builds $file)).Hash
    if ($digest -ne $digests[0]) { throw "SHA-256 mismatch for $file. Stopping." }
    $hashes[$file] = $digest.ToLowerInvariant()
    Write-Host "$file verified locally."
}
if ($VerifyOnly) { return }

function Find-RangeAdb {
    $command = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($command) { return $command.Source }
    foreach ($sdk in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME, "$env:LOCALAPPDATA\Android\Sdk", 'D:\development\android-sdk')) {
        if (!$sdk) { continue }
        $candidate = Join-Path $sdk 'platform-tools\adb.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }
    throw 'Add Android platform-tools to PATH or set ANDROID_SDK_ROOT.'
}

$adb = Find-RangeAdb
$listing = @(& $adb devices)
if ($LASTEXITCODE -ne 0) { throw 'adb devices failed.' }
$ready = @(foreach ($row in $listing) {
    if ($row -match '^(\S+)\s+device\s*$') { $Matches[1] }
})
if ($Serial) {
    if ($ready -cnotcontains $Serial) { throw 'That serial is missing, offline or unauthorized. Check adb devices -l.' }
} elseif ($ready.Count -eq 1) {
    $Serial = $ready[0]
} else {
    throw 'Connect and authorize one phone or choose an authorized serial with -Serial. Check adb devices -l.'
}
Write-Host "Selected adb device $Serial"
function Invoke-RangeAdb([string[]]$Arguments) {
    $reply = @(& $adb -s $Serial @Arguments)
    if ($LASTEXITCODE -ne 0) {
        throw ('adb {0} failed. {1}' -f $Arguments[0], ($reply -join ' '))
    }
    return ($reply -join [Environment]::NewLine).Trim()
}
function Read-PhoneProperty([string]$Property) {
    return (Invoke-RangeAdb @('shell', 'getprop', $Property))
}

$phone = [ordered]@{
    Manufacturer = Read-PhoneProperty 'ro.product.manufacturer'
    Model        = Read-PhoneProperty 'ro.product.model'
    Device       = Read-PhoneProperty 'ro.product.device'
    Product      = Read-PhoneProperty 'ro.product.name'
    Hardware     = Read-PhoneProperty 'ro.hardware'
    Android      = Read-PhoneProperty 'ro.build.version.release'
    SDK          = Read-PhoneProperty 'ro.build.version.sdk'
    BuildID      = Read-PhoneProperty 'ro.build.id'
    DisplayID    = Read-PhoneProperty 'ro.build.display.id'
    Incremental  = Read-PhoneProperty 'ro.build.version.incremental'
    Fingerprint  = Read-PhoneProperty 'ro.build.fingerprint'
}
if (!$phone.Manufacturer -or !$phone.Model -or !$phone.BuildID -or !$phone.Fingerprint -or $phone.SDK -notmatch '^\d+$') {
    throw 'Could not verify the selected device and its Android build.'
}
if ([int]$phone.SDK -lt 26) { throw 'Android API 26 or later is required.' }
if ($Serial -match '^emulator-' -or (Read-PhoneProperty 'ro.kernel.qemu') -eq '1' -or
    (Read-PhoneProperty 'ro.boot.qemu') -eq '1' -or
    ($phone.Values -join ' ') -match 'ranchu|goldfish|cuttlefish|sdk_gphone|sdk_phone|vbox|genymotion|emulator|generic_x86|generic_arm') {
    throw 'This looks like a virtual device. Use a physical phone for the take.'
}
Write-Host ('{0} {1}, Android {2} (API {3}), build {4} / {5}' -f $phone.Manufacturer, $phone.Model,
    $phone.Android, $phone.SDK, $phone.BuildID, $phone.Incremental)
Write-Host 'Device properties screen out common emulators. Verify the actual phone by sight.'

$installed = @()
foreach ($id in $packages.Keys) {
    $file = $packages[$id]
    if ($Install) {
        Write-Host "Installing $file with existing data preserved. Approve any installer prompts on the phone."
        $result = Invoke-RangeAdb @('install', '-r', (Join-Path $builds $file))
        if ($result -notmatch '(?m)^Success\s*$') { throw "Install did not succeed for $file. $result" }
    }
    $location = Invoke-RangeAdb @('shell', 'pm', 'path', $id)
    if ($location -cnotmatch '^package:(/[a-zA-Z0-9_=.+@~/:-]+/base\.apk)$') {
        throw "Expected one installed base APK for $id. Use -Install for this demo pair."
    }
    $apk = $Matches[1]
    $actual = Invoke-RangeAdb @('shell', 'sha256sum', $apk)
    if ($actual -notmatch '^([a-f0-9]{64})\s+' -or $Matches[1] -ne $hashes[$file]) {
        throw "Installed $id differs from $file or could not be verified. Use -Install for this demo pair."
    }
    $details = Invoke-RangeAdb @('shell', 'dumpsys', 'package', $id)
    if ($details -notmatch '(?m)^\s*versionCode=(\d+)') { throw "No installed version code for $id." }
    $code = $Matches[1]
    if ($details -notmatch '(?m)^\s*versionName=(\S+)') { throw "No installed version name for $id." }
    $name = $Matches[1]
    if ($id -eq 'dev.steadyplay.rangelab' -and
        $details -notmatch 'dev\.steadyplay\.companion\.permission\.CONTROL_RANGE:\s+granted=true') {
        throw 'Range Lab lacks a verified CONTROL_RANGE grant. Check the signing pair and install Companion before Range Lab.'
    }
    $installed += [ordered]@{ Package = $id; File = $file; Version = $name; VersionCode = $code; SHA256 = $hashes[$file] }
    Write-Host "$id $name ($code) verified on device."
}
$folder = Join-Path (Join-Path $builds 'phone') (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
New-Item -ItemType Directory -Path $folder -Force | Out-Null
[ordered]@{
    CheckedUTC = [DateTime]::UtcNow.ToString('o')
    Device = $phone
    Applications = $installed
    Checks = 'APK digests, installed versions, device properties and CONTROL_RANGE grant. Manual tests still required.'
} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $folder 'Device.json') -Encoding utf8
Write-Host "Device report saved to $folder\Device.json"
Write-Host 'Run the manual checks in Docs\Session.md. The phone and APK check does not validate gameplay.'
if ($PassThru) {
    [pscustomobject]@{ Adb = $adb; Serial = $Serial; Folder = $folder; Model = $phone.Model }
}
