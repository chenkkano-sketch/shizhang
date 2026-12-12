#Requires -Version 5.1
param(
    [string]$SdkRoot = (Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Android/Sdk'),
    [string]$JdkRoot,
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$SigningDir = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.android/kuikui-ledger-signing'
$KeyStore = Join-Path $SigningDir 'release.p12'
$ProtectedPass = Join-Path $SigningDir 'release.dpapi'
$ExpectedSigner = '997EB6F9D0D004766D7BD9462F18C068CE7779F08F98768461C837DAFB557AFD'
if (!(Test-Path -LiteralPath $KeyStore) -or !(Test-Path -LiteralPath $ProtectedPass)) {
    throw '缺少盔盔记账的原始发布密钥或加密口令。请恢复发布凭据，切勿生成新密钥替换。'
}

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
    $BuildArgs = @('-p', $PSScriptRoot, ':app:prepareRelease')
    if ($Offline) { $BuildArgs += '--offline' }
    & (Join-Path $PSScriptRoot 'gradlew.bat') @BuildArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle 退出码 $LASTEXITCODE" }

    $UnsignedDir = Join-Path $PSScriptRoot 'build/unsigned'
    $Metadata = Get-Content (Join-Path $UnsignedDir 'output-metadata.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $Version = $Metadata.elements[0].versionName
    if ($Metadata.applicationId -ne 'com.kuikui.ledger' -or $Metadata.variantName -ne 'release' -or
            $Version -notmatch '^\d+\.\d+\.\d+$') { throw '安装包标识或版本信息不正确' }
    $Unsigned = Join-Path $UnsignedDir 'app-release-unsigned.apk'
    $Tools = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
    $Java = Join-Path $env:JAVA_HOME 'bin/java.exe'
    $Signer = Join-Path $Tools 'lib/apksigner.jar'
    $Staging = Join-Path $PSScriptRoot 'build/signed'
    New-Item -ItemType Directory -Force -Path $Staging | Out-Null
    $ApkName = "KuikuiLedger-$Version.apk"
    $Apk = Join-Path $Staging $ApkName
    $Pem = Join-Path $Staging 'KuikuiLedger.pem'

    # Decrypt only after Gradle has exited. Pass the password to the signing tools via environment.
    $Secret = Get-Content -LiteralPath $ProtectedPass -Encoding ASCII | ConvertTo-SecureString
    $OldPass = $env:KUIKUI_LOCAL_PASS
    try {
        $env:KUIKUI_LOCAL_PASS = [System.Net.NetworkCredential]::new('', $Secret).Password
        & (Join-Path $env:JAVA_HOME 'bin/keytool.exe') -exportcert -rfc -alias kuikui-ledger -keystore $KeyStore -storepass:env KUIKUI_LOCAL_PASS -file $Pem
        if ($LASTEXITCODE -ne 0) { throw '公钥证书导出失败' }
        & $Java -jar $Signer sign --ks $KeyStore --ks-key-alias kuikui-ledger --ks-pass env:KUIKUI_LOCAL_PASS --v4-signing-enabled false --out $Apk $Unsigned
        if ($LASTEXITCODE -ne 0) { throw 'APK 签名失败' }
    } finally {
        $env:KUIKUI_LOCAL_PASS = $OldPass
        $Secret.Dispose()
    }

    $Check = & $Java -jar $Signer verify --verbose --print-certs $Apk
    if ($LASTEXITCODE -ne 0 -or !($Check -match "^Signer #1 certificate SHA-256 digest: $ExpectedSigner$") -or
            !($Check -match '^Number of signers: 1$')) { throw 'APK 签名校验失败或发布证书不匹配' }
    & (Join-Path $Tools 'zipalign.exe') -c -P 16 4 $Apk
    if ($LASTEXITCODE -ne 0) { throw 'APK 对齐检查失败' }

    $Output = Join-Path $PSScriptRoot "release/$Version"
    New-Item -ItemType Directory -Path $Output -Force | Out-Null
    Copy-Item -LiteralPath $Apk,$Pem -Destination $Output -Force
    Get-FileHash -LiteralPath $Apk,$Pem -Algorithm SHA256 | ForEach-Object {
        "$($_.Hash.ToLowerInvariant())  $(Split-Path $_.Path -Leaf)"
    } | Set-Content -LiteralPath (Join-Path $Output 'SHA256SUMS.txt') -Encoding ASCII
    Write-Output "正式安装包 $(Join-Path $Output $ApkName)"
    Write-Output "发布证书 SHA-256 $ExpectedSigner"
} finally {
    $env:ANDROID_HOME = $PreviousSdk
    $env:JAVA_HOME = $PreviousJdk
}
