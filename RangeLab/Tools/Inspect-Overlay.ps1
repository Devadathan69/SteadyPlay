<#
Run this while the demo is visible or after switching apps. No input or app
changes. Read only the paired overlay windows and whether the game owns focus.
#>
[CmdletBinding()]
param(
    [ValidateSet('Hidden','Handle','Panel')][string]$Expect='Hidden',
    [string]$Serial
)
$ErrorActionPreference='Stop'
$adb=(Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source)
if (!$adb) { $adb=Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }
$selector=@()
if ($Serial) { $selector=@('-s',$Serial) }
$dump=@(& $adb @selector shell dumpsys window)
if ($LASTEXITCODE -ne 0 -or $dump.Count -lt 12 -or !($dump -match 'Window #\d+ Window\{')) {
    throw 'Android did not provide a verifiable window inventory.'
}
$found=@()
for ($i=0;$i -lt $dump.Count;$i++) {
    if ($dump[$i] -notmatch 'Window #\d+ Window\{.*\bSteadyPlay Range (controls|handle)\}:') { continue }
    $kind=if ($Matches[1] -eq 'handle'){'Handle'}else{'Panel'}
    $lines=@()
    for ($j=$i+1;$j -lt $dump.Count -and $j -le $i+60;$j++) {
        if($dump[$j] -match 'Window #\d+ Window\{') { break }
        $lines+=$dump[$j]
    }
    $s=$lines -join ' '
    if ($s -notmatch 'pkg\s*=\s*dev\.steadyplay\.companion\b' -or $s -notmatch 'ty=APPLICATION_OVERLAY' -or
        $s -notmatch '\bNOT_FOCUSABLE\b' -or $s -notmatch '\bNOT_TOUCH_MODAL\b' -or $s -notmatch '\bSPLIT_TOUCH\b' -or
        $s -notmatch 'mHasSurface=true' -or $s -notmatch 'Requested w=(\d+) h=(\d+)') {
        throw 'Unexpected window flags, owner or surface status. Inspect Android diagnostics.'
    }
    $w=[int]$Matches[1]; $h=[int]$Matches[2]
    $density=(& $adb @selector shell wm density | Select-String 'density: (\d+)' | Select-Object -Last 1)
    if (!$density) {throw 'Cannot verify display density.'}
    $factor=[int]$density.Matches[0].Groups[1].Value/160.0
    $maxW=if($kind -eq 'Handle'){48}else{366}
    $maxH=if($kind -eq 'Handle'){64}else{269}
    if ($w -le 0 -or $h -le 0 -or $w -gt [math]::Ceiling($factor*$maxW) -or $h -gt [math]::Ceiling($factor*$maxH)) {
        throw 'Window outside expected bounds.'
    }
    $found+=$kind
    Write-Host "Verified $kind $w x $h px, non-focusable, non-modal, split touch."
}
if ($Expect -eq 'Hidden') {
    if ($found.Count) {throw 'Overlay still present.'}
} elseif ($found.Count -ne 1 -or $found[0] -ne $Expect -or !($dump -match 'mCurrentFocus=.*dev\.steadyplay\.rangelab/')) {
    throw "Expected only $Expect over a focused Range Lab."
}
Write-Host "PASS  Overlay $Expect"
