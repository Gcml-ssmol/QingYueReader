$ErrorActionPreference='Stop'
$root=Resolve-Path (Join-Path $PSScriptRoot '..\..')
$classes=Join-Path $root 'build\recognition-test'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
& javac -encoding UTF-8 -d $classes (Join-Path $root 'app\src\main\java\cn\qingyue\pdf\OcrHocr.java') (Join-Path $root 'app\src\main\java\cn\qingyue\pdf\OcrCancellation.java') (Join-Path $PSScriptRoot 'OcrHocrTest.java') (Join-Path $PSScriptRoot 'OcrCancellationTest.java')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -cp $classes cn.qingyue.pdf.OcrHocrTest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -cp $classes cn.qingyue.pdf.OcrCancellationTest
exit $LASTEXITCODE
