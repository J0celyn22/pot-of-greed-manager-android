# Compiles the pure Kotlin modules + DisplayTest.kt and runs it.
# If PowerShell refuses to run this file (not signed): powershell -ExecutionPolicy Bypass -File .\tools\display_test\run_display_test.ps1 ...
# Usage (repo root):
#   .\tools\display_test\run_display_test.ps1            (uses tools\display_test\display_sample.json; another list file: -Sample <path>)
# kotlinc and java are looked for in: the parameters, PATH, KOTLINC / JAVA_HOME, C:\kotlinc, Android Studio's own folders.
# No kotlinc found: download kotlin-compiler-2.2.20.zip from https://github.com/JetBrains/kotlin/releases/tag/v2.2.20,
# unzip it to C:\kotlinc (so that C:\kotlinc\bin\kotlinc.bat exists) and run again.
param(
    [string]$Sample = "tools\display_test\display_sample.json",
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
Write-Host "kotlinc: $kotlincPath"
Write-Host "java:    $javaPath"

$source = "app\src\main\java\io\github\j0celyn22\potofgreedmanager"
$files = @("pipeline", "scan", "wanted", "carddata", "display") | ForEach-Object { Get-ChildItem "$source\$_" -Filter *.kt -Recurse } | ForEach-Object { $_.FullName }
$output = Join-Path $env:TEMP "display_test.jar"
& $kotlincPath @files "tools\display_test\DisplayTest.kt" -include-runtime -d $output
if ($LASTEXITCODE -ne 0) { exit 1 }
& $javaPath -cp $output DisplayTestKt $Sample
exit $LASTEXITCODE
