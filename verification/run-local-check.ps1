param(
    [string]$Cache = "$env:TEMP\awqat-robo-launch",
    [string]$Jdk = "$env:TEMP\awqat-jdk21"
)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$classes = 'build-check\robolectric'
$jars = @(Get-ChildItem -LiteralPath (Join-Path $Cache 'm2') -Filter '*.jar' -Recurse | ForEach-Object FullName)
if (-not $jars.Count) { throw 'Robolectric cache is unavailable. No dependencies were downloaded.' }
$compileCp = [string]::Join(';', @((Join-Path $Cache 'android.jar')) + $jars)
Push-Location $project
$sources = @(Get-ChildItem 'app/src/main/java/org/mushaf/app' -Filter '*.java' | ForEach-Object { 'app/src/main/java/org/mushaf/app/' + $_.Name })
$sources += 'verification/RobolectricCheck.java'
try {
    New-Item -ItemType Directory -Force -Path $classes | Out-Null
    & (Join-Path $Jdk 'bin\javac.exe') -encoding UTF-8 --release 17 -cp $compileCp -d $classes $sources
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $runtimeCp = [string]::Join(';', @($classes, (Join-Path $Cache 'android.jar'), (Join-Path $Cache 'deps\monitor.jar'), (Join-Path $Cache 'deps\espresso-idling-resource.jar')) + $jars)
    & (Join-Path $Jdk 'bin\java.exe') '-Drobolectric.offline=true' "-Drobolectric.dependency.dir=$Cache\deps" '-Drobolectric.enabledSdks=35' -cp $runtimeCp org.junit.runner.JUnitCore org.mushaf.app.RobolectricCheck
    exit $LASTEXITCODE
} finally { Pop-Location }
