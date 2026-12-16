param([switch]$Sign, [string]$Keystore = '', [string]$Alias = 'forte-obd')
$ErrorActionPreference = 'Stop'
function Run([string]$Program, [string[]]$Arguments) { & $Program @Arguments; if ($LASTEXITCODE -ne 0) { throw "$Program exited with status $LASTEXITCODE" } }
$sdk = $env:ANDROID_HOME; if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }; if (-not $sdk) { throw 'Set ANDROID_HOME to the Android SDK folder' }
$androidJar = Join-Path $sdk 'platforms/android-36/android.jar'
$tools = Join-Path $sdk 'build-tools/36.0.0'
if (-not (Test-Path $androidJar) -or -not (Test-Path $tools)) { throw 'Install Android SDK platform 36 and build tools 36.0.0' }
$root = $PSScriptRoot; $out = Join-Path $root 'out'; $build = Join-Path $out ([Guid]::NewGuid().ToString('N'))
$classes = Join-Path $build 'classes'; $tests = Join-Path $build 'test'; $dex = Join-Path $build 'dex'
$null = New-Item -ItemType Directory -Path $classes,$tests,$dex -Force
$code = @(Get-ChildItem (Join-Path $root 'src') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
$testCode = @(Get-ChildItem (Join-Path $root 'test') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
$oldJavaHome=$env:JAVA_HOME
try {
    $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent (Get-Command java).Source)
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',$androidJar,'-d',$classes)+$code)
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',$classes,'-d',$tests)+$testCode)
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.ObdTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.NextVersionTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.PerformanceLogTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.UsbCsvExportTest')
    # Desktop fakes belong exclusively on the test classpath. D8 receives the production tree only.
    $mockCode = @(Get-ChildItem (Join-Path $root 'desktop') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',$classes,'-d',$tests)+$mockCode)
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.AttemptCheck')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.SessionCheck')
    $classFiles=@(Get-ChildItem $classes -Recurse -Filter '*.class' | Select-Object -ExpandProperty FullName)
    Run (Join-Path $tools 'd8.bat') (@('--min-api','19','--lib',$androidJar,'--output',$dex)+$classFiles)
    $res=Join-Path $build 'resources.zip'; $unsigned=Join-Path $build 'unsigned.apk'; $aligned=Join-Path $out 'Forte-OBD-0.4.4-unsigned.apk'
    Run (Join-Path $tools 'aapt2.exe') @('compile','--dir',(Join-Path $root 'res'),'-o',$res)
    Run (Join-Path $tools 'aapt2.exe') @('link','-I',$androidJar,'--manifest',(Join-Path $root 'AndroidManifest.xml'),'-o',$unsigned,$res)
    Run 'python' @('-c','from zipfile import ZipFile; import sys; z=ZipFile(sys.argv[1], "a"); z.write(sys.argv[2], "classes.dex"); z.close()', $unsigned,(Join-Path $dex 'classes.dex'))
    Run (Join-Path $tools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
    Write-Host "Unsigned aligned APK: $aligned"
    if ($Sign) {
        if (-not $Keystore) { $Keystore = Join-Path $env:LOCALAPPDATA 'ForteObd/development.keystore' }
        if (-not (Test-Path -LiteralPath $Keystore)) { throw 'Original keystore not found. No replacement key will be generated.' }
        $apk=Join-Path $out 'Forte-OBD-0.4.4.apk'
        # apksigner prompts for the keystore/key password. Never creates a replacement key.
        Run (Join-Path $tools 'apksigner.bat') @('sign','--ks',$Keystore,'--ks-key-alias',$Alias,'--min-sdk-version','19','--v1-signing-enabled','true','--v2-signing-enabled','true','--v3-signing-enabled','false','--v4-signing-enabled','false','--out',$apk,$aligned)
        Run (Join-Path $tools 'apksigner.bat') @('verify','--verbose','--min-sdk-version','19','--print-certs',$apk)
        Run 'python' @((Join-Path $root 'package.py'),$apk)
    }
} finally {
    $env:JAVA_HOME = $oldJavaHome
    $resolvedBuild = (Resolve-Path -LiteralPath $build).Path
    $resolvedOut = (Resolve-Path -LiteralPath $out).Path
    if ((Split-Path -Parent $resolvedBuild) -eq $resolvedOut) {
        Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
    }
}
