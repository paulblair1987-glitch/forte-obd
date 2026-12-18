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
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.AlphaCheck')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.ObdTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.NextVersionTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.PerformanceLogTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.UsbCsvExportTest')
    Run 'java' @('-ea','-cp',"$classes;$tests",'com.fortegt.obd.LinkWatchTest',(Join-Path $root 'test/fixtures/link-replay.tsv'))
    # Desktop fakes belong exclusively on the test classpath. D8 receives the production tree only.
    $mockCode = @(Get-ChildItem (Join-Path $root 'desktop') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
    $mockCode+=@((Join-Path $root 'phone/ArchivedLogs.java'),(Join-Path $root 'phone/AutoStartPolicy.java'),(Join-Path $root 'phone/DriveLog.java'),(Join-Path $root 'phone/DriveReport.java'),(Join-Path $root 'phone/DriveMetrics.java'),(Join-Path $root 'phone/DriveLab.java'))
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',"$classes;$tests",'-d',$tests)+$mockCode)
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.DriveLogCheck',$build)
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.RelayCheck')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.AttemptCheck')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.SessionCheck')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.BetaCheck')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.BetaJournalCheck',$build)
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.Preview2Check')
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.DctCheck',(Join-Path $root 'test/fixtures/gear-replay.tsv'),(Join-Path $root 'test/fixtures/all-blocks.tsv'))
    Run 'java' @('-ea',"-Dforte.fixtures=$root/test/fixtures",'-cp',"$tests;$classes",'com.fortegt.obd.RateCheck')
    foreach ($check in @('Release511Check','Release512Check','Release515Check','FuelTiming')) {
        Run 'java' @('-ea',"-Dforte.fixtures=$root/test/fixtures",'-cp',"$tests;$classes","com.fortegt.obd.$check")
    }
    Run 'java' @('-ea','-cp',"$tests;$classes",'com.fortegt.obd.Release516Check',(Join-Path $root 'test/fixtures/telemetry-contract.csv'))
    $appJar = Join-Path $build 'dashboard.jar'
    Run 'jar' @('cf',$appJar,'-C',$classes,'.')
    Run (Join-Path $tools 'd8.bat') @('--min-api','19','--lib',$androidJar,'--output',$dex,$appJar)
    $res=Join-Path $build 'resources.zip'; $unsigned=Join-Path $build 'unsigned.apk'; $aligned=Join-Path $out 'Forte-OBD-0.5.19-unsigned.apk'
    Run (Join-Path $tools 'aapt2.exe') @('compile','--dir',(Join-Path $root 'res'),'-o',$res)
    Run (Join-Path $tools 'aapt2.exe') @('link','-I',$androidJar,'--manifest',(Join-Path $root 'AndroidManifest.xml'),'-o',$unsigned,$res)
    Run 'python' @('-c','from zipfile import ZipFile; import sys; z=ZipFile(sys.argv[1], "a"); z.write(sys.argv[2], "classes.dex"); z.close()', $unsigned,(Join-Path $dex 'classes.dex'))
    Run (Join-Path $tools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
    Write-Host "Unsigned aligned APK: $aligned"
    $phoneClasses = Join-Path $build 'phoneClasses'
    $phoneDex = Join-Path $build 'phoneDex'
    $null = New-Item -ItemType Directory -Path $phoneClasses,$phoneDex
    $phoneCode = @(Get-ChildItem (Join-Path $root 'phone') -Filter '*.java' | Select-Object -ExpandProperty FullName)
    $phoneCode += @($code | Where-Object { $_ -match '[\\/](Obd|BluetoothFrame|Telemetry|PollPlan|DriveStream|GtMark|AndroidBadge|Tiles|Profiles|MotionLog|SensorBus|Dct|ScanLoop)\.java$' })
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',$androidJar,'-d',$phoneClasses)+$phoneCode)
    $phoneJar = Join-Path $build 'relay.jar'
    Run 'jar' @('cf',$phoneJar,'-C',$phoneClasses,'.')
    Run (Join-Path $tools 'd8.bat') @('--min-api','31','--lib',$androidJar,'--output',$phoneDex,$phoneJar)
    $phoneTemp = Join-Path $build 'relay.apk'
    $phoneAligned = Join-Path $out 'Forte-Relay-0.5.19-unsigned.apk'
    Run (Join-Path $tools 'aapt2.exe') @('link','-I',$androidJar,'--manifest',(Join-Path $root 'phone/AndroidManifest.xml'),'-o',$phoneTemp,$res)
    Run 'python' @('-c','from zipfile import ZipFile; import sys; z=ZipFile(sys.argv[1], "a"); z.write(sys.argv[2], "classes.dex"); z.close()', $phoneTemp,(Join-Path $phoneDex 'classes.dex'))
    Run (Join-Path $tools 'zipalign.exe') @('-f','4',$phoneTemp,$phoneAligned)
    if ($Sign) {
        if (-not $Keystore) { $Keystore = Join-Path $env:LOCALAPPDATA 'ForteObd/development.keystore' }
        if (-not (Test-Path -LiteralPath $Keystore)) { throw 'Original keystore not found. No replacement key will be generated.' }
        $apk=Join-Path $out 'Forte-OBD-0.5.19.apk'
        $passArgs=@(); if ($env:FORTE_BUILD_PASS) { $passArgs=@('--ks-pass','env:FORTE_BUILD_PASS') }
        Run (Join-Path $tools 'apksigner.bat') (@('sign') + $passArgs + @('--ks',$Keystore,'--ks-key-alias',$Alias,'--min-sdk-version','19','--v1-signing-enabled','true','--v2-signing-enabled','true','--v3-signing-enabled','false','--v4-signing-enabled','false','--out',$apk,$aligned))
        Run (Join-Path $tools 'apksigner.bat') @('verify','--verbose','--min-sdk-version','19','--print-certs',$apk)
        Run 'python' @((Join-Path $root 'package.py'),$apk)
        $relay = Join-Path $out 'Forte-Relay-0.5.19.apk'
        Run (Join-Path $tools 'apksigner.bat') (@('sign') + $passArgs + @('--ks',$Keystore,'--ks-key-alias',$Alias,'--min-sdk-version','31','--out',$relay,$phoneAligned))
        Run (Join-Path $tools 'apksigner.bat') @('verify','--verbose','--print-certs',$relay)
    }
} finally {
    $env:JAVA_HOME = $oldJavaHome
    $resolvedBuild = (Resolve-Path -LiteralPath $build).Path
    $resolvedOut = (Resolve-Path -LiteralPath $out).Path
    if ((Split-Path -Parent $resolvedBuild) -eq $resolvedOut) {
        Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
    }
}
