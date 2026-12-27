param([string]$BuildDirectory = (Join-Path $env:TEMP ('qingyue-tool-preferences-' + [guid]::NewGuid().ToString('N'))))
$ErrorActionPreference = 'Stop'
$base = Split-Path -Parent $MyInvocation.MyCommand.Path
$source = Join-Path $base '..\..\app\src\main\java\cn\qingyue\pdf'
$output = Join-Path $BuildDirectory 'classes'
New-Item -ItemType Directory -Force -Path $output | Out-Null
$sources = @('android/content/SharedPreferences.java', 'android/content/Context.java', 'cn/qingyue/pdf/MainActivity.java', 'ToolPreferencesTest.java') | ForEach-Object {Join-Path $base $_}
javac -encoding UTF-8 --release 8 -d $output @sources (Join-Path $source 'ToolPreferences.java') (Join-Path $source 'GesturePreferences.java')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
java -cp $output cn.qingyue.pdf.ToolPreferencesTest
exit $LASTEXITCODE
