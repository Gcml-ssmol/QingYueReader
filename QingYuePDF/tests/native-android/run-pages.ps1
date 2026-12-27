param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$ClassesJar,
    [Parameter(Mandatory)][string]$Serial,
    [string]$Sdk=$env:ANDROID_SDK_ROOT,
    [ValidatePattern('^[A-Za-z0-9._-]+$')][string]$Label='verification',
    [int]$Port=5037,
    [string]$Output=(Join-Path $env:TEMP ('qy-probe-'+[Guid]::NewGuid().ToString('N')))
)
New-Item -ItemType Directory -Force -Path $Output | Out-Null
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$android=Join-Path $sdk 'platforms/android-35/android.jar'
$prior=(Resolve-Path -LiteralPath $ClassesJar).Path
$classes=(New-Item -ItemType Directory -Path (Join-Path $Output 'classes') -Force).FullName
$probe=Join-Path $Output 'probe.jar'
$detached=Join-Path $Output 'detached.jar'
& javac --release 8 -encoding UTF-8 -cp "$android;$prior" -d $classes (Join-Path $PSScriptRoot 'PagePullChecks.java')
& jar cf $probe -C $classes .
& (Join-Path $sdk 'build-tools/35.0.0/d8.bat') --min-api 23 --lib $android --classpath $prior --output $detached $probe
$adb=Join-Path $sdk 'platform-tools/adb.exe'
$target=@('-P',"$Port",'-s',$Serial)
$package=(Resolve-Path -LiteralPath $Apk).Path
$remote='/data/local/tmp/qy176r38'
& $adb @target shell mkdir -p $remote
& $adb @target push $detached "$remote/detached.jar"
& $adb @target push $package "$remote/app.apk"
$hash=(& $adb @target shell sha256sum "$remote/app.apk").Split(' ')[0]
if($hash -ne (Get-FileHash -LiteralPath $package).Hash){throw 'Guest APK mismatch'}
$hash|Set-Content -LiteralPath (Join-Path $Output "$Label.sha256")
$PSNativeCommandUseErrorActionPreference=$false
$lines=@(& $adb @target shell "cd $remote && CLASSPATH=$remote/detached.jar:$remote/app.apk /system/bin/timeout 150 /system/bin/app_process /system/bin cn.qingyue.pdf.PagePullChecks" 2>&1)
$result=$LASTEXITCODE
$lines | Set-Content -LiteralPath (Join-Path $Output "$Label.log")
$lines
if($result -ne 0 -or @($lines -match '^PASS ').Count -ne 99){throw 'Native interaction checks failed or were interrupted'}
