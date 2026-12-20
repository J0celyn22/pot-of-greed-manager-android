# Compiles the pipeline package + ArtworkMatcherTest.kt and runs it.
# If PowerShell refuses to run this file (not signed): powershell -ExecutionPolicy Bypass -File .\tools\artwork_test\run_artwork_test.ps1 ...
# Usage (repo root):
#   .\tools\artwork_test\run_artwork_test.ps1                          (synthetic checks only)
#   .\tools\artwork_test\run_artwork_test.ps1 -Fixtures C:\path\artwork_fixtures   (also the 36 real photos: scans\<id>.png, references\<id>.jpg, cards.txt)
# kotlinc and java are looked for in: the parameters, PATH, KOTLINC / JAVA_HOME, C:\kotlinc, Android Studio's own folders.
param(
    [string]$Fixtures = "",
    [string]$Kotlinc = "",
    [string]$Java = ""
)

function Find-Tool([string]$Name, [string[]]$Candidates) {
    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($candidate in $Candidates) {
        if ($candidate -and (Test-Path $candidate)) { return $candidate }
    }
    return $null
}

$androidStudio = "C:\Program Files\Android\Android Studio"
$kotlincPath = if ($Kotlinc) { $Kotlinc } else {
    Find-Tool "kotlinc" @($env:KOTLINC, "C:\kotlinc\bin\kotlinc.bat", "$androidStudio\plugins\Kotlin\kotlinc\bin\kotlinc.bat")
}
$javaPath = if ($Java) { $Java } else {
    Find-Tool "java" @("$env:JAVA_HOME\bin\java.exe", "$androidStudio\jbr\bin\java.exe")
}
if (-not $kotlincPath) {
    Write-Host "kotlinc not found. Download kotlin-compiler-2.2.20.zip from https://github.com/JetBrains/kotlin/releases/tag/v2.2.20, unzip to C:\kotlinc, or pass -Kotlinc <path to kotlinc.bat>."
    exit 1
}
if (-not $javaPath) {
    Write-Host "java not found. Pass -Java <path to java.exe> (Android Studio has one in its jbr folder)."
    exit 1
}
$source = "app\src\main\java\io\github\j0celyn22\potofgreedmanager"
$files = Get-ChildItem "$source\pipeline" -Filter *.kt -Recurse | ForEach-Object { $_.FullName }
$output = Join-Path $env:TEMP "artwork_test.jar"
& $kotlincPath @files "tools\artwork_test\ArtworkMatcherTest.kt" -include-runtime -d $output
if ($LASTEXITCODE -ne 0) { exit 1 }
if ($Fixtures) {
    & $javaPath -cp $output ArtworkMatcherTestKt $Fixtures
} else {
    & $javaPath -cp $output ArtworkMatcherTestKt
}
exit $LASTEXITCODE
