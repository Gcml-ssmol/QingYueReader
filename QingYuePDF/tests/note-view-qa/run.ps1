[CmdletBinding()]
param([string]$BuildDirectory = (Join-Path $PSScriptRoot 'out'), [string]$ProductionDirectory = '', [string]$DocumentSource = '')
$ErrorActionPreference='Stop'
if (!$ProductionDirectory) { $ProductionDirectory = Join-Path $PSScriptRoot '../../app/src/main/java/cn/qingyue/pdf' }
New-Item -ItemType Directory -Force -Path $BuildDirectory | Out-Null
$classes=Join-Path $BuildDirectory 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$production=@('NoteCanvasView.java','NoteClipboard.java','NoteImageLoader.java','NoteImageCache.java','NoteInkLayer.java','LiveInk.java','NoteInk.java','NoteStrokes.java','OneEuroFilter.java','PenDynamics.java','ShapeSnap.java','InkPrediction.java','StrokePredictor.java','NoteActionMenu.java','NoteActionPlacement.java','NoteTextDraft.java','NoteDocument.java','NoteEditorOps.java','NotePenPresets.java','NoteEditorPresentation.java','NotePageLayout.java','PageInsertionPosition.java','InkStrokeRenderer.java','InkPage.java','InkInput.java','TouchNavigation.java','TwoFingerTap.java','PalmGuard.java','PalmEvents.java','ZoomLimits.java','NightInk.java','NightPageDisplay.java') | ForEach-Object { Join-Path $ProductionDirectory $_ }
if($DocumentSource){$production=@($production | Where-Object {$_ -notlike '*NoteDocument.java'})+@(Resolve-Path -LiteralPath $DocumentSource).Path}
$production += Join-Path $ProductionDirectory 'UiMetrics.java'
$tests=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& javac -encoding UTF-8 --release 8 -d $classes @production @tests
if ($LASTEXITCODE -ne 0) { throw 'Production view QA compile failed' }
& java -cp $classes cn.qingyue.pdf.NoteViewQaTest
if ($LASTEXITCODE -ne 0) { throw 'Production view QA failed' }
& java -cp $classes cn.qingyue.pdf.PalmOwnershipTest
if ($LASTEXITCODE -ne 0) { throw 'Palm ownership regression failed' }
