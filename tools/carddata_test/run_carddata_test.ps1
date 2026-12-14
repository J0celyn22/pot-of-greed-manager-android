# Compiles the pure Kotlin card data modules + CardDataTest.kt and runs it.
# Usage (repo root):  .\tools\carddata_test\run_carddata_test.ps1
#   The SQLite store test needs sqlite-jdbc (and slf4j-api for recent versions). Without -SqliteJdbc the script looks for both in Android Studio
#   (plugins\android\lib\sqlite-jdbc*.jar, any slf4j-api*.jar under lib). Or give the jars yourself, QUOTED when the path has spaces:
#   -SqliteJdbc "C:\Program Files\...\sqlite-jdbc-3.51.1.0.jar","C:\...\slf4j-api-2.0.x.jar"
#   With real files: .\tools\carddata_test\run_carddata_test.ps1 -CardInfo <Database>\ygoprodeck -English <Database>\ygoresources\name [-Order ArtworkOrder.csv]
# -CardInfo and -English accept a folder (cardinfo.json / en.json are looked for in it) or the file itself. fr.json and ja.json are read from the folder of en.json,
# and the print code table from the printcode folder next to the name folder (every <set>.json in it).
# kotlinc and java are looked for as in run_display_test.ps1 (PATH, KOTLINC / JAVA_HOME, C:\kotlinc, Android Studio).
param(
    [string]$CardInfo = "",
    [string]$English = "",
    [string]$Order = "",
    [string[]]$SqliteJdbc = @(),
    [string]$Kotlinc = "",
    [string]$Java = ""
)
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
$output = Join-Path $env:TEMP "carddata_test.jar"
& $kotlincPath @files "tools\carddata_test\CardDataTest.kt" -include-runtime -d $output
if ($LASTEXITCODE -ne 0) { exit 1 }
$arguments = @()
if ($CardInfo -and $English) { $arguments += $CardInfo; $arguments += $English; if ($Order) { $arguments += $Order } }
& $javaPath -cp $output CardDataTestKt @arguments
if ($LASTEXITCODE -ne 0) { exit 1 }

# The store test (SQLite). -SqliteJdbc = path of sqlite-jdbc-3.41.2.2.jar (https://github.com/xerial/sqlite-jdbc/releases); without it only the in-memory store is tested.
$storeOutput = Join-Path $env:TEMP "carddata_store_test.jar"
& $kotlincPath @files "tools\carddata_test\CardStoreTest.kt" "tools\carddata_test\JdbcSqlExecutor.kt" -include-runtime -d $storeOutput
if ($LASTEXITCODE -ne 0) { exit 1 }
$driverJars = @($SqliteJdbc)
if ($driverJars.Count -eq 0 -and (Test-Path $androidStudio)) {
    $driverJars += @(Get-ChildItem "$androidStudio\plugins\android\lib" -Filter "sqlite-jdbc*.jar" -ErrorAction SilentlyContinue | Select-Object -First 1 | ForEach-Object { $_.FullName })
    $driverJars += @(Get-ChildItem "$androidStudio\lib" -Recurse -Filter "slf4j-api*.jar" -ErrorAction SilentlyContinue | Select-Object -First 1 | ForEach-Object { $_.FullName })
}
Write-Host ("SQLite driver jars: " + ($driverJars -join "; "))
$classPath = (@($storeOutput) + $driverJars) -join [System.IO.Path]::PathSeparator
& $javaPath -cp $classPath CardStoreTestKt
if ($LASTEXITCODE -ne 0) { exit 1 }

# The updater test (fake server, local HTTP server, both stores).
$updaterOutput = Join-Path $env:TEMP "carddata_updater_test.jar"
& $kotlincPath @files "tools\carddata_test\CardDataUpdaterTest.kt" "tools\carddata_test\JdbcSqlExecutor.kt" -include-runtime -d $updaterOutput
if ($LASTEXITCODE -ne 0) { exit 1 }
$updaterClassPath = (@($updaterOutput) + $driverJars) -join [System.IO.Path]::PathSeparator
& $javaPath -cp $updaterClassPath CardDataUpdaterTestKt
if ($LASTEXITCODE -ne 0) { exit 1 }

# The image test (catalog, on-demand image download, image plan).
$imagesOutput = Join-Path $env:TEMP "carddata_images_test.jar"
& $kotlincPath @files "tools\carddata_test\CardImagesTest.kt" -include-runtime -d $imagesOutput
if ($LASTEXITCODE -ne 0) { exit 1 }
& $javaPath -cp $imagesOutput CardImagesTestKt
exit $LASTEXITCODE
