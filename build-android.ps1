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

$Platform = Get-ChildItem -LiteralPath (Join-Path $SdkRoot 'platforms') -Directory |
    Where-Object { $_.Name -match '^android-(\d+)(?:\.\d+)?$' -and [int]$Matches[1] -ge 36 } |
    Sort-Object { [version](($_.Name -replace '^android-', '') + $(if ($_.Name -notmatch '\.') { '.0' })) } -Descending |
    Select-Object -First 1
$BuildTools = Get-ChildItem -LiteralPath (Join-Path $SdkRoot 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (!$Platform -or !$BuildTools) { throw '需要 Android SDK Platform 36 或更新版本，以及 Build Tools。' }

function Invoke-BuildTool {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw ("{0} 退出码 {1}" -f (Split-Path $Executable -Leaf), $LASTEXITCODE) }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    New-Item -ItemType Directory -Force -Path 'build' | Out-Null
    $Scratch = Join-Path 'build' ('compile-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path "$Scratch/classes", "$Scratch/dex" | Out-Null
    try {
        $AndroidJar = Join-Path $Platform.FullName 'android.jar'
        $Java = Join-Path $JdkRoot 'bin/java.exe'
        $Javac = Join-Path $JdkRoot 'bin/javac.exe'
        $Aapt = Join-Path $BuildTools.FullName 'aapt2.exe'
        $D8 = Join-Path $BuildTools.FullName 'lib/d8.jar'
        $Signer = Join-Path $BuildTools.FullName 'lib/apksigner.jar'
        $SourceFiles = Get-ChildItem -LiteralPath 'app/src/main/java' -Recurse -Filter '*.java' -File |
            ForEach-Object { Resolve-Path -Relative -LiteralPath $_.FullName }

        Invoke-BuildTool $Aapt @('compile', '--dir', 'app/src/main/res', '-o', "$Scratch/resources.zip")
        $LinkArguments = @('link', '-o', "$Scratch/unsigned.apk", '-I', $AndroidJar, '--manifest',
            'app/src/main/AndroidManifest.xml')
        if (Test-Path -LiteralPath 'app/src/main/assets') {
            $LinkArguments += @('-A', 'app/src/main/assets')
        }
        if ($ApplicationId) { $LinkArguments += @('--rename-manifest-package', $ApplicationId) }
        if ($Debuggable) { $LinkArguments += '--debug-mode' }
        $LinkArguments += "$Scratch/resources.zip"
        Invoke-BuildTool $Aapt $LinkArguments
        Invoke-BuildTool $Javac (@('-encoding', 'UTF-8', '--release', '8', '-classpath', $AndroidJar,
            '-d', "$Scratch/classes") + $SourceFiles)
        $Classes = Get-ChildItem -LiteralPath "$Scratch/classes" -Recurse -Filter '*.class' -File |
            ForEach-Object { Resolve-Path -Relative -LiteralPath $_.FullName }
        Invoke-BuildTool $Java (@('-cp', $D8, 'com.android.tools.r8.D8', '--lib', $AndroidJar, '--min-api',
            '26', '--output', "$Scratch/dex") + $Classes)

        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $Unsigned = (Resolve-Path -LiteralPath "$Scratch/unsigned.apk").Path
        $Zip = [System.IO.Compression.ZipFile]::Open($Unsigned, [System.IO.Compression.ZipArchiveMode]::Update)
        try {
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $Zip, (Resolve-Path -LiteralPath "$Scratch/dex/classes.dex").Path, 'classes.dex') | Out-Null
        } finally {
            $Zip.Dispose()
        }
        Invoke-BuildTool (Join-Path $BuildTools.FullName 'zipalign.exe') @('-f', '4', "$Scratch/unsigned.apk", "$Scratch/aligned.apk")

        $Key = 'build/local-debug.jks'
        if (!(Test-Path -LiteralPath $Key)) {
            Invoke-BuildTool (Join-Path $JdkRoot 'bin/keytool.exe') @('-genkeypair', '-storetype', 'JKS',
                '-keystore', $Key, '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
                '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Shizhang Local Debug')
        }
        Invoke-BuildTool $Java @('-jar', $Signer, 'sign', '--ks', $Key, '--ks-key-alias', 'androiddebugkey',
            '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--out', "$Scratch/shizhang-debug.apk", "$Scratch/aligned.apk")
        Invoke-BuildTool $Java @('-jar', $Signer, 'verify', '--verbose', "$Scratch/shizhang-debug.apk")
        $OutputPath = Join-Path 'build' $OutputName
        Move-Item -LiteralPath "$Scratch/shizhang-debug.apk" -Destination $OutputPath -Force
        Get-Item -LiteralPath $OutputPath | Select-Object FullName,Length
    } finally {
        $BuildDir = (Resolve-Path -LiteralPath 'build').Path
        $ScratchDir = (Resolve-Path -LiteralPath $Scratch).Path
        if ([IO.Path]::GetDirectoryName($ScratchDir) -eq $BuildDir -and (Split-Path $ScratchDir -Leaf) -match '^compile-[a-f0-9]{32}$') {
            Remove-Item -LiteralPath $ScratchDir -Recurse -Force
        }
    }
} finally {
    Pop-Location
}
