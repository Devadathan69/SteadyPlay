# Compile-only verification against the Android player API and the editor's
# cached URP project libraries. The editor still has to import, link and build.
[CmdletBinding()]
param(
    [string]$Editor='D:\Unity\Editors\6000.3.27f2\Editor\Unity.exe',
    [string]$Output=(Join-Path ([IO.Path]::GetTempPath()) 'RangeLabCheck')
)
$ErrorActionPreference='Stop'
$repo = Split-Path -Parent $PSScriptRoot
$d=Join-Path (Split-Path -Parent $Editor) 'Data'
$env:DOTNET_CLI_TELEMETRY_OPTOUT='1'
$env:DOTNET_CLI_HOME=$Output
New-Item -ItemType Directory -Force -Path $Output | Out-Null
$dotnet=Join-Path $d 'NetCoreRuntime\dotnet.exe'
$csc=Join-Path $d 'DotNetSdkRoslyn\csc.dll'
$refs=@((Join-Path $d 'NetStandard\ref\2.1.0\netstandard.dll'))
$refs+=@(Get-ChildItem "$d\NetStandard\compat\2.1.0\shims\netstandard\*.dll" | ForEach-Object FullName)
$refs+=@(Get-ChildItem "$d\Managed\UnityEngine\UnityEngine*.dll" | ForEach-Object FullName)
function Invoke-RangeCompiler([string]$Target,[string]$Defines,[string[]]$References,[string]$Folder) {
    $dest=Join-Path $Output "$Target.dll"
    $file=Join-Path $Output "$Target.rsp"
    $lines=@('-nostdlib+', '-target:library', '-langversion:9', '-nologo', "-define:$Defines", ('-out:"'+$dest+'"'))
    $lines+=@($References | ForEach-Object { '-r:"'+$_+'"' })
    $lines+=@(Get-ChildItem -Path "$repo\Unity\Assets\$Folder" -Recurse -Filter '*.cs' | ForEach-Object { '"'+$_.FullName+'"' })
    $lines | Set-Content -Encoding utf8 -LiteralPath $file
    & $dotnet $csc -noconfig "@$file"
    if ($LASTEXITCODE -ne 0) {throw "Compile failed for $Target."}
    Write-Host "PASS  $Target C# compile"
}
Invoke-RangeCompiler 'RangePlayer' 'UNITY_ANDROID,UNITY_6000_3_OR_NEWER' $refs 'RangeLab'
$refs+=@(Get-ChildItem "$d\Managed\UnityEngine\UnityEditor*.dll" | ForEach-Object FullName)
$refs+=@("$d\PlaybackEngines\AndroidPlayer\UnityEditor.Android.Extensions.dll","$Output\RangePlayer.dll")
$libs=Join-Path $repo 'Unity\Library\ScriptAssemblies'
if (!(Test-Path "$libs\Unity.RenderPipelines.Universal.Runtime.dll")) {
    $libs=Get-ChildItem "$d\Resources\PackageManager\ProjectTemplates\libcache\com.unity.template.3d-cross-platform-*\ScriptAssemblies" -Directory | Select-Object -First 1 -ExpandProperty FullName
}
if (!$libs) { throw 'Missing compiled URP editor references. Open the project in Unity to resolve packages.' }
Write-Host "Editor package references from $libs"
$refs+=@(Get-ChildItem "$libs\Unity.RenderPipelines*.dll","$libs\Unity.Mathematics.dll","$libs\Unity.Collections.dll" | ForEach-Object FullName)
Invoke-RangeCompiler 'RangeEditor' 'UNITY_ANDROID,UNITY_EDITOR,UNITY_6000_3_OR_NEWER' $refs 'Editor'
