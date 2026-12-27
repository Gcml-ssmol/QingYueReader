param([Parameter(Mandatory=$true)][string]$BuildDirectory)
$ErrorActionPreference='Stop'
$projectRoot=(Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$classes=Join-Path $BuildDirectory 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$source=Join-Path $projectRoot 'app/src/main/java/cn/qingyue/pdf'
& javac -encoding UTF-8 --release 8 -d $classes (Join-Path $source 'NoteInk.java') (Join-Path $source 'OneEuroFilter.java') (Join-Path $source 'PenDynamics.java') (Join-Path $source 'ShapeSnap.java') (Join-Path $source 'NoteDocument.java') (Join-Path $source 'NoteEditorOps.java') (Join-Path $source 'StrokePredictor.java') (Join-Path $PSScriptRoot 'LiveInkTest.java')
if($LASTEXITCODE -ne 0){throw 'Live ink compilation failed'}
& java -ea -cp $classes cn.qingyue.pdf.LiveInkTest
if($LASTEXITCODE -ne 0){throw 'Live ink regression failed'}
# Production canvas driven through the note-view-qa Android shims.
$canvasClasses=Join-Path $BuildDirectory 'canvas-classes'
New-Item -ItemType Directory -Force -Path $canvasClasses | Out-Null
$production=@('NoteCanvasView','NoteClipboard','NoteImageCache','NoteInkLayer','NoteImageLoader','LiveInk','NoteInk','NoteStrokes','OneEuroFilter','PenDynamics','ShapeSnap','InkPrediction','StrokePredictor','NoteDocument','NoteEditorOps','NotePageLayout','InkStrokeRenderer','InkPage','InkInput','TouchNavigation','TwoFingerTap','PalmGuard','PalmEvents','ZoomLimits','NightInk','NightPageDisplay') | ForEach-Object { Join-Path $source ($_+'.java') }
$shims=@(Get-ChildItem -LiteralPath (Join-Path $projectRoot 'tests/note-view-qa/src/android') -Recurse -Filter '*.java' | ForEach-Object FullName)
$support=Join-Path $projectRoot 'tests/note-view-qa/src/cn/qingyue/pdf/Support.java'
& javac -encoding UTF-8 --release 8 -d $canvasClasses @production @shims $support (Join-Path $PSScriptRoot 'CanvasInkMotionTest.java')
if($LASTEXITCODE -ne 0){throw 'Canvas ink/motion compilation failed'}
& java -ea -cp $canvasClasses cn.qingyue.pdf.CanvasInkMotionTest
if($LASTEXITCODE -ne 0){throw 'Canvas ink/motion regression failed'}
