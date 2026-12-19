[CmdletBinding()]
param(
    [ValidateSet('Unity','Native')][string]$Renderer='Unity',
    [string]$Editor='D:\Unity\Editors\6000.3.27f2\Editor\Unity.exe',
    [string]$KeyDir,
    [switch]$Offline,
    [switch]$UseBuiltPlugins
)
$ErrorActionPreference='Stop'
$root = Split-Path -Parent $PSScriptRoot
$build = Join-Path $root 'Builds'
$project = Join-Path $root 'Unity'
$android = Join-Path $root 'Android'
if (!$KeyDir) {
    if (Test-Path -LiteralPath 'D:\workspace\RangeLabBuild\arrakis-demo.jks') { $KeyDir='D:\workspace\RangeLabBuild' }
    else { $KeyDir=Join-Path $env:USERPROFILE '.android\RangeLabDemo' }
}
if (!$env:ANDROID_HOME) {
    if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_HOME=$env:ANDROID_SDK_ROOT }
    elseif (Test-Path 'D:\development\android-sdk') { $env:ANDROID_HOME='D:\development\android-sdk' }
    else { $env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
}
if (!$env:JAVA_HOME) {
    if (Test-Path 'D:\development\android-studio\jbr') { $env:JAVA_HOME='D:\development\android-studio\jbr' }
    else { $env:JAVA_HOME=Join-Path $env:ProgramFiles 'Android\Android Studio\jbr' }
}
if (!(Test-Path "$env:ANDROID_HOME\platforms\android-36\android.jar") -or !(Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    throw 'Check JAVA_HOME and ANDROID_HOME. Install SDK platform 36 and build tools 36.0.0.'
}
$env:ANDROID_SDK_DISABLE_ANALYTICS='true'
$env:DOTNET_CLI_TELEMETRY_OPTOUT='1'
New-Item -ItemType Directory -Force -Path $build | Out-Null
if (!$UseBuiltPlugins) {
    Push-Location $android
    try {
        $tasks=@('--no-daemon','--no-scan',':core:check',':gamebridge:unityPlugins',':app:assembleDebug',':app:lintDebug')
        if ($Offline) { $tasks+='--offline' }
        if ($Renderer -eq 'Native') { $tasks+=@(':portable:assembleDebug',':portable:lintDebug') }
        & '.\gradlew.bat' @tasks
        if ($LASTEXITCODE) { throw 'Gradle checks or Android build failed.' }
    } finally { Pop-Location }
}
if ($Renderer -eq 'Unity') {
    foreach ($file in @($Editor,"$project\Assets\Plugins\Android\core.jar","$project\Assets\Plugins\Android\gamebridge.jar")) {
        if (!(Test-Path -LiteralPath $file)) {throw "Missing $file"}
    }
    $log=Join-Path $build 'Unity-Build.log'
    $env:RANGELAB_APK=Join-Path $build 'Range-Lab-Unity-unsigned.apk'
    $before=Get-Date
    $a=@('-batchmode','-nographics','-quit','-projectPath',('"'+$project+'"'),'-buildTarget','Android',
         '-executeMethod','RangeLab.RangeBuild.Build','-logFile',('"'+$log+'"'))
    if($Offline){ $a+='-noUpmNetwork' }
    Write-Host "Building with Unity. See $log for progress."
    $editorProcess=Start-Process -FilePath $Editor -ArgumentList $a -WindowStyle Hidden -PassThru -Wait
    if ($editorProcess.ExitCode -ne 0 -or !(Test-Path $env:RANGELAB_APK) -or (Get-Item $env:RANGELAB_APK).LastWriteTime -lt $before) {
        Get-Content -LiteralPath $log -Tail 20
        throw 'Unity did not produce a new APK. The previous pair is unchanged.'
    }
}
& (Join-Path $PSScriptRoot 'Package-Pair.ps1') -Renderer $Renderer -KeyDir $KeyDir
