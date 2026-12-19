<#
.SYNOPSIS
Captures a manually operated Android screen recording after explicit confirmation.
.DESCRIPTION
Checks the installed demo APKs and physical device first. No input simulation,
permission grants, audio, edits, publication or removal of the copy on the phone.
#>
[CmdletBinding()]
param(
    [string]$Serial,
    [ValidateRange(30, 180)][int]$Seconds = 120
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$device = & (Join-Path $PSScriptRoot 'Test-Phone.ps1') -Serial $Serial -PassThru
$adb = $device.Adb
$serial = $device.Serial
$remote = '/sdcard/SteadyPlay-' + [Guid]::NewGuid().ToString('N') + '.mp4'
$local = Join-Path $device.Folder 'Range-Lab-Take.mp4'

Write-Host ''
Write-Host "Confirm you are holding the physical $($device.Model) on $serial."
Write-Host 'Prepare a valid local calibration, then reset before the take. Keep Range Lab in memory.'
Write-Host 'Finish previous sessions. Check that the launcher shows both icons together.'
Write-Host 'Hide private notifications. Rehearse rotation and overlay visibility on this phone.'
Write-Host 'Screen recording captures visible content, including notifications. No microphone.'
Write-Host "The recording will run for $Seconds seconds. All actions are manual."
Write-Host '1. Show both launcher icons. Start a Companion session and approve overlay access if needed.'
Write-Host '2. Open Range Lab. Use the edge handle to show Requested and Applied in each mode.'
Write-Host '3. Close Panel. Move, look and fire together. Lift the movement thumb, then regrip.'
Write-Host '4. Play the course, then show the same drive replayed in all three modes.'
Write-Host 'Stay on the results until recording finishes. Inspect the whole clip before sharing.'
$ready = Read-Host 'With the unlocked physical phone on HOME and both icons visible, type READY to start'
if ($ready -cne 'READY') {
    Write-Host 'Cancelled before recording.'
    return
}

Write-Host "Recording now. Phone copy for recovery at $remote"
$start = [DateTime]::UtcNow
& $adb -s $serial shell screenrecord --size 1920x864 --bit-rate 15000000 --time-limit $Seconds $remote
if ($LASTEXITCODE -ne 0) {
    throw "screenrecord failed. Check storage and phone restrictions. Any partial file remains at $remote."
}
& $adb -s $serial pull $remote $local
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $local -PathType Leaf)) {
    throw "Pull failed. The phone copy remains at $remote."
}
$bytes = (Get-Item -LiteralPath $local).Length
if ($bytes -lt 1024) { throw 'Recording is empty or incomplete. Review the phone copy.' }
$summary = [ordered]@{
    StartedUTC = $start.ToString('o')
    PhonePath = $remote
    File = Split-Path -Leaf $local
    RequestedSeconds = $Seconds
    Bytes = $bytes
    SHA256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $local).Hash.ToLowerInvariant()
    ConfirmedByOperator = 'Physical phone, home screen, both icons visible'
    Review = 'Pending human review of full clip including icons, overlay visibility, rotation, inputs and replay'
}
$probe = Get-Command ffprobe.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if ($probe) {
    $json = & $probe.Source -v error -select_streams v:0 -show_entries stream=codec_name,width,height,avg_frame_rate:format=duration -of json $local
    if ($LASTEXITCODE -ne 0) { throw 'ffprobe failed to read the saved recording.' }
    $video = $json -join [Environment]::NewLine | ConvertFrom-Json
    if (!$video.streams -or !$video.format.duration) { throw 'No readable video stream with duration.' }
    $summary['Video'] = $video.streams[0]
    $summary['DurationSeconds'] = [double]::Parse($video.format.duration, [Globalization.CultureInfo]::InvariantCulture)
    if ([Math]::Abs($summary.DurationSeconds - $Seconds) -gt 3) {
        Write-Warning 'Clip duration differs from the requested length. Check for early termination.'
    }
} else {
    Write-Warning 'ffprobe is unavailable. Check playback and duration manually.'
}
$summary | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $device.Folder 'Take.json') -Encoding utf8
Write-Host "Saved unedited take to $local"
Write-Host "After review, remove the extra copy on the phone manually if desired. Path $remote"
Write-Host 'Check both icons, panel, rotation, all modes and replay. If recording excludes overlays, use a second camera.'
