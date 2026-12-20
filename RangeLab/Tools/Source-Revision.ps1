[CmdletBinding()]
param([switch]$Verify)
$ErrorActionPreference='Stop'
$range = Split-Path -Parent $PSScriptRoot
$root = Split-Path -Parent $range
$dest=Join-Path $range 'Builds'
# v2 paths are repository-relative. Keep manifests from the standalone build intact.
$manifest=Join-Path $dest 'SOURCE_SHA256_v2.txt'
New-Item -ItemType Directory -Force -Path $dest | Out-Null
# Record build inputs and their provenance docs, not generated artifacts or machine state.
$relative=@('RangeLab/README.md','RangeLab/QA.md','RangeLab/THIRD_PARTY_ASSETS.md')
$folders=@('RangeLab/Android','RangeLab/Unity/Assets','RangeLab/Unity/Packages',
    'RangeLab/Unity/ProjectSettings','RangeLab/Tools','RangeLab/Docs','core/src/main/kotlin')
foreach ($folder in $folders) {
    $relative+=@(Get-ChildItem -LiteralPath (Join-Path $root $folder) -File -Recurse -Force | ForEach-Object {
        $item=$_.FullName.Substring($root.Length+1).Replace('\','/')
        # Match the canonical Kotlin source set used by RangeLab/Android/core/build.gradle.
        if ($folder -eq 'core/src/main/kotlin' -and
            ($_.Extension -ne '.kt' -or $item -like 'core/src/main/kotlin/dev/steadyplay/lab/*')) { return }
        if ($item -match '^RangeLab/Unity/Assets/Resources/PerformanceTestRun' -or
            $item -match '(^|/)(build|\.kotlin|\.gradle|\.git|\.idea|\.vs|UserSettings|__pycache__)(/|$)' -or
            $item -match '(^|/)(local\.properties|\.DS_Store)$|\.(keystore|jks|apk|aab|log|user|tmp|pyc|iml)$' -or
            $item -match '^RangeLab/Unity/Assets/Plugins/Android/.*\.jar(\.meta)?$') { return }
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
