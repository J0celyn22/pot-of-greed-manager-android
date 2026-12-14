# Compiles the compact list reader + CompactListTest.kt and runs it.
# Usage (repo root):  .\tools\wanted_test\run_compact_test.ps1 [-File C:\...\OuicheListCompact.txt]
param([string]$File = "", [string]$Kotlinc = "", [string]$Java = "")
function Find-Tool([string]$Name, [string[]]$Candidates) {
    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($candidate in $Candidates) { if ($candidate -and (Test-Path $candidate)) { return $candidate } }
    return $null
}
$androidStudio = "C:\Program Files\Android\Android Studio"
$kotlincPath = if ($Kotlinc) { $Kotlinc } else { Find-Tool "kotlinc" @($env:KOTLINC, "C:\kotlinc\bin\kotlinc.bat", "$androidStudio\plugins\Kotlin\kotlinc\bin\kotlinc.bat") }
$javaPath = if ($Java) { $Java } else { Find-Tool "java" @("$env:JAVA_HOME\bin\java.exe", "$androidStudio\jbr\bin\java.exe") }
if (-not $kotlincPath -or -not $javaPath) { Write-Host "kotlinc or java not found (see run_display_test.ps1)."; exit 1 }
$source = "app\src\main\java\io\github\j0celyn22\potofgreedmanager"
# The same pure Kotlin modules as run_display_test.ps1, so that no file is ever missing from the list.
$files = @("pipeline", "scan", "wanted", "carddata", "display") | ForEach-Object { Get-ChildItem "$source\$_" -Filter *.kt -Recurse } | ForEach-Object { $_.FullName }
$output = Join-Path $env:TEMP "compact_test.jar"
& $kotlincPath @files "tools\wanted_test\CompactListTest.kt" -include-runtime -d $output
if ($LASTEXITCODE -ne 0) { exit 1 }
$arguments = @(); if ($File) { $arguments += $File }
& $javaPath -cp $output CompactListTestKt @arguments
exit $LASTEXITCODE
