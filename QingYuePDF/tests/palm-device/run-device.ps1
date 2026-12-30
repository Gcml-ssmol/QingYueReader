param(
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$PreviewBuild,
    [Parameter(Mandatory)][string]$Serial
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$buildTools = Join-Path $Sdk 'build-tools/35.0.0'
$android = Join-Path $Sdk 'platforms/android-35/android.jar'
$app = Join-Path $PreviewBuild 'classes.jar'
$key = Join-Path $PreviewBuild 'preview-only.keystore'
$adb = Join-Path $Sdk 'platform-tools/adb.exe'
$test = Join-Path $PreviewBuild 'palm-device'
New-Item -Force -ItemType Directory -Path $test | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'PalmDeviceTest.java'),(Join-Path $PSScriptRoot 'PdfPenHandoffChecks.java'),(Join-Path $PSScriptRoot 'PdfPhotoChecks.java'),(Join-Path $PSScriptRoot 'NibCheck.java'),(Join-Path $PSScriptRoot 'ImageMemoryProbe.java'),(Join-Path $PSScriptRoot 'AndroidManifest.xml') -Destination $test -Force
Push-Location -LiteralPath $test
try {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'InkDisplayChecks.java'),(Join-Path $PSScriptRoot 'EditorChecks.java'),(Join-Path $PSScriptRoot 'SelectionChecks.java'),(Join-Path $PSScriptRoot '../native-android/PagePullChecks.java'),(Join-Path $PSScriptRoot '../native-android/NoteBenchmark.java') -Destination $test -Force
    New-Item -Force -ItemType Directory -Path classes,dex | Out-Null
    javac --release 8 -encoding UTF-8 -cp "$android;$app" -d classes PalmDeviceTest.java PdfPenHandoffChecks.java PdfPhotoChecks.java NibCheck.java ImageMemoryProbe.java InkDisplayChecks.java EditorChecks.java SelectionChecks.java PagePullChecks.java NoteBenchmark.java
    jar cf test.jar -C classes .
    & "$buildTools/d8.bat" --min-api 23 --lib $android --classpath $app --output dex test.jar
    & "$buildTools/aapt2.exe" link -o base.apk --manifest AndroidManifest.xml -I $android
    jar uf base.apk -C dex classes.dex
    & "$buildTools/zipalign.exe" -f 4 base.apk aligned.apk
    & "$buildTools/apksigner.bat" sign --ks $key --ks-key-alias preview --ks-pass pass:android --key-pass pass:android --out test.apk aligned.apk
    & $adb -s $Serial install --no-incremental -r test.apk
    $log = & $adb -s $Serial shell am instrument -w -r cn.qingyue.palmcheck/.PalmDeviceTest
    $log
    if ($log -notcontains 'INSTRUMENTATION_CODE: -1' -or $log -match 'INSTRUMENTATION_RESULT: failure=') {
        throw 'PDF gesture checks failed'
    }
    $images = & $adb -s $Serial shell am instrument -w -r cn.qingyue.palmcheck/.ImageMemoryProbe
    $images
    if ($images -notcontains 'INSTRUMENTATION_CODE: -1' -or $images -match 'INSTRUMENTATION_RESULT: failure=') {
        throw 'Multi-image memory checks failed'
    }
    $selection = & $adb -s $Serial shell am instrument -w -r cn.qingyue.palmcheck/cn.qingyue.pdf.SelectionChecks
    $selection
    if ($selection -notcontains 'INSTRUMENTATION_CODE: -1' -or $selection -match 'INSTRUMENTATION_RESULT: failure=') {
        throw 'Text selection checks failed'
    }
    $gestures = & $adb -s $Serial shell am instrument -w -r cn.qingyue.palmcheck/cn.qingyue.pdf.EditorChecks
    $gestures
    if ($gestures -notcontains 'INSTRUMENTATION_CODE: -1' -or $gestures -match 'INSTRUMENTATION_RESULT: failure=') {
        throw 'Editor page interaction checks failed'
    }
    $display = & $adb -s $Serial shell am instrument -w -r -e suite display cn.qingyue.palmcheck/cn.qingyue.pdf.EditorChecks
    $display
    if ($display -notcontains 'INSTRUMENTATION_CODE: -1' -or $display -match 'INSTRUMENTATION_RESULT: failure=') {
        throw 'Display-list pixel checks failed'
    }
} finally {
    Pop-Location
}
