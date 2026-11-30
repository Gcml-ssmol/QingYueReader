param(
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$PreviewBuild,
    [Parameter(Mandatory)][string]$Serial
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$tools = Join-Path $Sdk 'build-tools/35.0.0'
$platform = Join-Path $Sdk 'platforms/android-35/android.jar'
$appClasses = Join-Path $PreviewBuild 'classes.jar'
$keyStore = Join-Path $PreviewBuild 'preview-only.keystore'
$probe = Join-Path $PreviewBuild 'baseline-probe'
New-Item -Force -ItemType Directory -Path $probe | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'BaselineCapture.java'),(Join-Path $PSScriptRoot 'AndroidManifest.xml') -Destination $probe -Force
Push-Location -LiteralPath $probe
try {
    New-Item -Force -ItemType Directory -Path classes,dex | Out-Null
    javac --release 8 -encoding UTF-8 -cp "$platform;$appClasses" -d classes BaselineCapture.java
    jar cf probe.jar -C classes .
    & "$tools/d8.bat" --min-api 23 --lib $platform --classpath $appClasses --output dex probe.jar
    & "$tools/aapt2.exe" link -o probe-base.apk --manifest AndroidManifest.xml -I $platform
    jar uf probe-base.apk -C dex classes.dex
    & "$tools/zipalign.exe" -f 4 probe-base.apk probe-aligned.apk
    & "$tools/apksigner.bat" sign --ks $keyStore --ks-key-alias preview --ks-pass pass:android --key-pass pass:android --out probe.apk probe-aligned.apk
    & "$Sdk/platform-tools/adb.exe" -s $Serial install --no-incremental -r probe.apk
} finally {
    Pop-Location
}
