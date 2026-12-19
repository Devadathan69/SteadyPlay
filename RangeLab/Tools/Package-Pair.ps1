[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet('Unity','Native')][string]$Renderer,
    [string]$KeyDir = (Join-Path $env:USERPROFILE '.android\RangeLabDemo'),
    [string]$BuildTools = (Join-Path $env:ANDROID_HOME 'build-tools\36.0.0')
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'Builds'
New-Item -ItemType Directory -Force -Path $out,$KeyDir | Out-Null
$signer = Join-Path $BuildTools 'apksigner.bat'
$aapt = Join-Path $BuildTools 'aapt.exe'
$align = Join-Path $BuildTools 'zipalign.exe'
$key = Join-Path $KeyDir 'arrakis-demo.jks'
# This private demo key is never copied into either app or the source tree.
# As with Android debug keys, its default password is public. Never use it for distribution.
if (!(Test-Path -LiteralPath $key)) {
    & (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -genkeypair -keystore $key -storetype JKS -alias range -keyalg RSA -keysize 3072 -validity 3650 -storepass android -keypass android -dname 'CN=Team Arrakis Range Lab Demo'
    if ($LASTEXITCODE) { throw 'Demo key generation failed.' }
}
$companion = Join-Path $root 'Android\app\build\outputs\apk\debug\app-debug.apk'
$game = if ($Renderer -eq 'Unity') { Join-Path $out 'Range-Lab-Unity-unsigned.apk' } else { Join-Path $root 'Android\portable\build\outputs\apk\debug\portable-debug.apk' }
$pair = @(
    @{ Source=$companion; Name='SteadyPlay-Companion.apk'; Id='dev.steadyplay.companion'; Label='SteadyPlay Companion' },
    @{ Source=$game; Name='Range-Lab.apk'; Id='dev.steadyplay.rangelab'; Label='Range Lab' }
)
$sha=@()
$cert=$null
$staging=Join-Path $out ('staging-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging | Out-Null
foreach ($item in $pair) {
    $file = Join-Path $staging $item.Name
    if (!(Test-Path -LiteralPath $item.Source -PathType Leaf)) { throw "Build missing $($item.Source)" }
    & $signer sign --ks $key --ks-key-alias range --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out $file $item.Source
    if ($LASTEXITCODE) { throw 'APK signing failed.' }
    $check = (& $signer verify --verbose --print-certs $file) -join [Environment]::NewLine
    if ($LASTEXITCODE -or $check -notmatch 'Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]{64})') { throw 'APK verification failed.' }
    if ($cert -and $cert -ne $Matches[1]) { throw 'Different signing identities.' }
    $cert=$Matches[1]
    & $align -c -P 16 4 $file
    if ($LASTEXITCODE) { throw 'APK alignment failed.' }
    $badging = (& $aapt dump badging $file) -join [Environment]::NewLine
    if ($LASTEXITCODE -or !$badging.Contains("package: name='$($item.Id)'") -or !$badging.Contains("application-label:'$($item.Label)'") -or !$badging.Contains('launchable-activity:') -or $badging.Contains('android.permission.INTERNET')) { throw "Package, launcher or offline check failed for $($item.Name)" }

    $tree = (& $aapt dump xmltree $file AndroidManifest.xml) -join [Environment]::NewLine
    if ($LASTEXITCODE -or !$tree.Contains('dev.steadyplay.companion.permission.CONTROL_RANGE') -or
        $tree -match 'BIND_ACCESSIBILITY_SERVICE|PACKAGE_USAGE_STATS|INJECT_EVENTS|QUERY_ALL_PACKAGES|android.permission.RECORD_AUDIO|android.permission.CAMERA') {
        throw "Unexpected manifest permissions in $($item.Name)."
    }
    if ($item.Id -eq 'dev.steadyplay.companion') {
        if (!$badging.Contains('android.permission.SYSTEM_ALERT_WINDOW') -or !$tree.Contains('dev.steadyplay.companion.RangeService') -or
            $tree -notmatch 'android:protectionLevel\([^)]+\)=\(type 0x11\)0x2\s' -or
            $tree -notmatch 'android:permission\([^)]+\)="dev\.steadyplay\.companion\.permission\.CONTROL_RANGE"' -or
            [regex]::Matches($tree,'E: service ').Count -ne 1) { throw 'Signature-only overlay service check failed.' }
    } else {
        if ($badging.Contains('android.permission.SYSTEM_ALERT_WINDOW') -or !$badging.Contains('dev.steadyplay.companion.permission.CONTROL_RANGE')) {
            throw 'Game permission boundary failed.'
        }
        if ($Renderer -eq 'Unity' -and (!$badging.Contains('com.unity3d.player.UnityPlayerActivity') -or !$badging.Contains('arm64-v8a'))) {
            throw 'Unity ARM64 player missing.'
        }
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $z=[IO.Compression.ZipFile]::OpenRead($file)
        try {
            if ($Renderer -eq 'Unity' -and !$z.GetEntry('lib/arm64-v8a/libil2cpp.so')) { throw 'IL2CPP binary missing.' }
            $dex=''
            foreach($entry in $z.Entries) {
                if ($entry.FullName -notmatch '^classes\d*\.dex$') {continue}
                $stream=$entry.Open()
                $memory=[IO.MemoryStream]::new()
                try { $stream.CopyTo($memory); $dex+=[Text.Encoding]::ASCII.GetString($memory.ToArray()) }
                finally { $memory.Dispose(); $stream.Dispose() }
            }
            foreach($class in @('sdk/UnityBridge','range/RangeEngine','range/CompanionLink')) {
                if (!$dex.Contains("Ldev/steadyplay/$class;")) { throw "Game SDK class missing from DEX $class." }
            }
        } finally { $z.Dispose() }
    }
    $sha += (Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash.ToLowerInvariant() + '  ' + $item.Name
    $badging -split '\r?\n' | Select-String '^(package:|application:|launchable-activity:|uses-permission:)'
}
foreach ($item in $pair) {
    Move-Item -LiteralPath (Join-Path $staging $item.Name) -Destination (Join-Path $out $item.Name) -Force
}
Remove-Item -LiteralPath $staging
$sha | Set-Content -Encoding ASCII -LiteralPath (Join-Path $out 'SHA256SUMS.txt')
@("Renderer $Renderer", "Certificate SHA-256 $cert") | Set-Content -Encoding ASCII -LiteralPath (Join-Path $out 'Build.txt')
Write-Host "Verified both APKs. Demo certificate SHA-256 $cert"
& (Join-Path $PSScriptRoot 'Test-Phone.ps1') -VerifyOnly
