param(
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$Jdk,
    [string]$Platform = '36',
    [string]$BuildTools = '36.0.0'
)
$ErrorActionPreference = 'Stop'

function Run-Tool {
    param([string]$Exe, [string[]]$ToolArgs)
    & $Exe @ToolArgs
    if ($LASTEXITCODE -ne 0) { throw "$Exe exited with code $LASTEXITCODE" }
}

$project = Split-Path $PSScriptRoot -Parent
$platformJar = Join-Path $Sdk "platforms/android-$Platform/android.jar"
$tools = Join-Path $Sdk "build-tools/$BuildTools"
$java = Join-Path $Jdk 'bin/java.exe'
$work = 'build-check/apk'
$classes = "$work/classes"
$unsigned = "$work/unsigned.apk"
$aligned = "$work/aligned.apk"
$final = "$work/Wa-Rattil-Al-Quran.apk"
$keyFile = Join-Path $project '.tools/local-debug.jks'
$stage = Join-Path ([IO.Path]::GetTempPath()) ('mushaf-apk-' + [Guid]::NewGuid().ToString('N'))


New-Item -ItemType Directory -Force -Path $stage, (Join-Path $project '.tools'), (Join-Path $project 'build-check/apk') | Out-Null
Copy-Item -LiteralPath (Join-Path $project 'app') -Destination $stage -Recurse
if (Test-Path -LiteralPath $keyFile) { Copy-Item -LiteralPath $keyFile -Destination (Join-Path $stage 'debug.jks') }
$key = 'debug.jks'
Push-Location $stage
try {
    New-Item -ItemType Directory -Force -Path $classes, '.tools' | Out-Null
    $sources = @(Get-ChildItem 'app/src/main/java/org/mushaf/app' -Filter '*.java' |
        ForEach-Object { 'app/src/main/java/org/mushaf/app/' + $_.Name })
    Run-Tool (Join-Path $Jdk 'bin/javac.exe') (@('-encoding','UTF-8','--release','17','-cp',$platformJar,'-d',$classes) + $sources)
    $gradle = Get-Content 'app/build.gradle.kts' -Raw
    $versionCode = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
    $versionName = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    if (!$versionCode -or !$versionName) { throw 'Missing version in app/build.gradle.kts' }
    $manifest = (Get-Content 'app/src/main/AndroidManifest.xml' -Raw -Encoding UTF8)
    $manifest.Replace('<manifest ', '<manifest package="org.mushaf.app" ') |
        Set-Content -LiteralPath "$work/AndroidManifest.xml" -Encoding utf8
    Run-Tool (Join-Path $tools 'aapt2.exe') @('compile','--dir','app/src/main/res','-o',"$work/resources.zip")
    Run-Tool (Join-Path $tools 'aapt2.exe') @('link','-o',$unsigned,'--custom-package','org.mushaf.app',
        '--rename-manifest-package','org.mushaf.app','--manifest',"$work/AndroidManifest.xml",
        '--min-sdk-version','26','--target-sdk-version','35','--version-code',$versionCode,'--version-name',$versionName,
        '-I',$platformJar,"$work/resources.zip")
    Run-Tool (Join-Path $Jdk 'bin/jar.exe') @('cf',"$work/classes.jar",'-C',$classes,'.')
    Run-Tool $java @('-cp',(Join-Path $tools 'lib/d8.jar'),'com.android.tools.r8.D8','--debug','--min-api','26','--lib',$platformJar,
        '--output',$work,"$work/classes.jar")
    Run-Tool 'python' @((Join-Path $PSScriptRoot 'pack-apk-assets.py'),$unsigned,"$work/classes.dex",'app/src/main/assets')
    Run-Tool (Join-Path $tools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
    if (!(Test-Path -LiteralPath $key)) {
        Run-Tool (Join-Path $Jdk 'bin/keytool.exe') @('-genkeypair','-keystore',$key,'-storepass','android',
            '-keypass','android','-alias','androiddebugkey','-keyalg','RSA','-keysize','2048',
            '-validity','3650','-dname','CN=Android Debug,O=Android,C=US')
    }
    $signer = Join-Path $tools 'lib/apksigner.jar'
    Run-Tool $java @('-jar',$signer,'sign','--ks',$key,'--ks-pass','pass:android','--key-pass','pass:android',
        '--out',$final,$aligned)
    Run-Tool $java @('-jar',$signer,'verify','--verbose',$final)
    Run-Tool (Join-Path $tools 'aapt2.exe') @('dump','badging',$final)
    if (!(Test-Path -LiteralPath $keyFile)) { Copy-Item -LiteralPath $key -Destination $keyFile }
    $output = Join-Path $project $final
    Copy-Item -LiteralPath $final -Destination $output -Force
    Get-Item -LiteralPath $output | Select-Object FullName,Length
} finally { Pop-Location }

