[CmdletBinding()]
param([switch]$Verify)
$ErrorActionPreference='Stop'
$root = Split-Path -Parent $PSScriptRoot
$dest=Join-Path $root 'Builds'
$manifest=Join-Path $dest 'SOURCE_SHA256.txt'
New-Item -ItemType Directory -Force -Path $dest | Out-Null
# Use only input files. Omit generated jars, editor caches, machine paths, signing
# material and build outputs. Include the Unity scene, URP assets and icon files.
$relative=@()
foreach ($folder in @('Android','Unity\Assets','Unity\Packages','Unity\ProjectSettings','Tools')) {
    $relative+=@(Get-ChildItem -LiteralPath (Join-Path $root $folder) -File -Recurse -Force | ForEach-Object {
        $item=$_.FullName.Substring($root.Length+1).Replace('\','/')
        if ($item -match '^Unity/Assets/Resources/PerformanceTestRun' -or
            $item -match '(^|/)(build|\.kotlin|\.gradle|\.git|\.idea|\.vs|UserSettings|__pycache__)(/|$)' -or
            $item -match '(^|/)(local\.properties|\.DS_Store)$|\.(keystore|jks|apk|aab|log|user|tmp|pyc|iml)$' -or
            $item -match '^Unity/Assets/Plugins/Android/.*\.jar(\.meta)?$') { return }
        $item
    })
}
[string[]]$relative=$relative
[Array]::Sort($relative,[StringComparer]::Ordinal)
$rows=foreach($name in $relative) {
    $h=(Get-FileHash -LiteralPath (Join-Path $root $name) -Algorithm SHA256).Hash.ToLowerInvariant()
    "$h  $name"
}
$body=($rows -join [char]10)+[char]10
if ($Verify) {
    if ([IO.File]::ReadAllText($manifest) -cne $body) {throw 'Source revision mismatch.'}
} else {
    [IO.File]::WriteAllText($manifest,$body,[Text.UTF8Encoding]::new($false))
}
$revision=(Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "Source snapshot $revision ($($rows.Count) files)"
