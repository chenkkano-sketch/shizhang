param(
    [string]$SdkRoot = (Join-Path ([Environment]::GetFolderPath('UserProfile')) 'AppData/Local/Android/Sdk'),
    [string]$JdkRoot,
    [ValidatePattern('^(?:[a-zA-Z][a-zA-Z0-9_]*\.)+[a-zA-Z][a-zA-Z0-9_]*$')]
    [string]$ApplicationId,
    [switch]$Debuggable,
    [ValidatePattern('^[a-zA-Z0-9_-][a-zA-Z0-9_.-]*\.apk$')]
    [string]$OutputName = 'shizhang-debug.apk'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (!$JdkRoot) {
    $JdkRoot = @(
        $env:JAVA_HOME
        (Get-ChildItem -Path 'C:/Program Files/Eclipse Adoptium/jdk-*' -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
        (Get-ChildItem -Path 'C:/Program Files/Java/jdk-*' -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    ) | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin/javac.exe')) } | Select-Object -First 1
}
if (!$JdkRoot) { throw '找不到 JDK，请用 -JdkRoot 指定 JDK 17 或更新版本。' }

$PreviousSdk = $env:ANDROID_HOME
$PreviousJdk = $env:JAVA_HOME
try {
    $env:ANDROID_HOME = (Resolve-Path -LiteralPath $SdkRoot).Path
    $env:JAVA_HOME = (Resolve-Path -LiteralPath $JdkRoot).Path
    $BuildArgs = @('-p', $PSScriptRoot, ':app:shizhangDebug', "-PledgerOutputName=$OutputName")
    if ($ApplicationId) { $BuildArgs += "-PledgerAppId=$ApplicationId" }
    if ($Debuggable) { $BuildArgs += '-PledgerDebuggable=true' }
    & (Join-Path $PSScriptRoot 'gradlew.bat') @BuildArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle 退出码 $LASTEXITCODE" }
    Get-Item -LiteralPath (Join-Path $PSScriptRoot "build/$OutputName") | Select-Object FullName,Length
} finally {
    $env:ANDROID_HOME = $PreviousSdk
    $env:JAVA_HOME = $PreviousJdk
}
