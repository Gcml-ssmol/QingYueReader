$ErrorActionPreference = 'Stop'
$project = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$main = Get-Content (Join-Path $project 'app\src\main\java\cn\qingyue\pdf\MainActivity.java') -Raw
$loader = Get-Content (Join-Path $project 'app\src\main\java\cn\qingyue\pdf\LibraryThumbnailLoader.java') -Raw

if ($main -notmatch 'libraryAdapter\.dispose\(\)' -or
    $main -notmatch 'snapshot=new ArrayList<>\(items\)' -or
    $main -notmatch 'getItem\(int position\).*snapshot\.get\(position\)' -or
    $main -notmatch 'getWrappedAdapter\(\)==this' -or
    $main -notmatch 'libraryAdapter!=this\|\|h\.token!=token' -or
    $main -notmatch 'thumbnails\.invalidate\(id\)' -or
    $loader -notmatch 'currentGeneration\(item\.id, key\)') {
    throw 'Deleted/replaced library rows can still receive stale thumbnail work'
}
# Validate the mapping in displayed order as well as the click and selection paths.
$kinds = [regex]::Match($main, 'inkButtons\.clear\(\);\s*String\[\] kinds=\{([^}]+)\}').Groups[1].Value.Replace('"','').Split(',')
$modes = [regex]::Match($main, 'PDF_QUICK_MODES\s*=\s*\{([^}]+)\}').Groups[1].Value.Split(',')
$expected = @{hand=0;pen=1;ballpoint=10;pencil=11;marker=2;eraser=4;wholeEraser=3;lasso=5;line=6;rectangle=7;circle=8;arrow=9}
if ($kinds.Count -ne $expected.Count -or $modes.Count -ne $kinds.Count -or
    ($kinds | Sort-Object -Unique).Count -ne $expected.Count) {
    throw 'PDF tools must contain each quick tool once'
}
for ($i=0; $i -lt $kinds.Count; $i++) {
    $name = $kinds[$i].Trim()
    if (!$expected.ContainsKey($name) -or $modes[$i].Trim() -ne [string]$expected[$name]) {
        throw "Wrong PDF quick mode for $name"
    }
}
if ([regex]::Matches($main, 'int\[\] quickModes=PDF_QUICK_MODES;').Count -ne 2 -or
    $main -notmatch 'final int mode=quickModes\[i\]' -or
    $main -notmatch 'setActive\(quickModes\[i\]==inkMode\)') {
    throw 'Quick eraser must select and highlight local eraser mode 4'
}
Write-Host 'Delete lifecycle and quick eraser static source checks passed'
