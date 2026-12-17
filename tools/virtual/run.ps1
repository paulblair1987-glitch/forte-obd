param([string]$Baseline="forte-obd-0.5.12",[string[]]$ExtraRoots=@())
$ErrorActionPreference='Stop'
$project=(Resolve-Path "$PSScriptRoot/../..").Path
$base=Split-Path $project
$previous=(Resolve-Path (Join-Path $base $Baseline)).Path
$bash=Join-Path $env:ProgramFiles 'Git/bin/bash.exe'
$results=Join-Path $base ("outputs/Virtual-Vehicle-"+(Split-Path $project -Leaf)+"-"+(Get-Date -Format yyyyMMdd-HHmmss))
$private=Join-Path ([IO.Path]::GetTempPath()) ("gt-replay-"+[guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path $private,$results
$roots=@("$base/outputs","$base/output")
$roots+=@(Get-ChildItem "$base/work/drive-*","$base/Anyscan-recordings-*" -Directory | ForEach-Object {$_.FullName})
$roots+=$ExtraRoots
Push-Location $project
try {
    python -X utf8 tools/test_usb_menu.py
    if($LASTEXITCODE){throw "USB catalog checks failed"}
    python -X utf8 tools/virtual/prepare.py $private @roots
    if($LASTEXITCODE){throw 'Capture import failed'}
    & $bash tools/virtual/compare.sh $private $previous
    if($LASTEXITCODE){throw 'Vehicle replay failed'}
    python -X utf8 tools/virtual/report.py $private
    if($LASTEXITCODE){throw 'Timing comparison failed'}
    & $bash test.sh | Tee-Object -FilePath "$results/portable.txt" | Select-String 'PASS 0.5.1[123]|XTOOL'
    if($LASTEXITCODE){throw 'Portable suite failed'}
    node desktop/DriveLabCheck.cjs | Tee-Object -FilePath "$results/drive-lab.txt"
    if($LASTEXITCODE){throw 'Drive Lab failed'}
    Write-Output "PASS $results"
} finally {
    Pop-Location
    foreach($file in 'sessions.csv','coverage.json','timing-candidate.csv','timing-baseline.csv','tradeoffs.csv','replay.txt','RESULTS.md'){
        if(Test-Path -LiteralPath "$private/$file"){Copy-Item -LiteralPath "$private/$file" -Destination $results}
    }
    $resolved=(Resolve-Path -LiteralPath $private).Path
    if((Split-Path $resolved -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and (Split-Path $resolved -Leaf) -match '^gt-replay-[0-9a-f]{32}$'){
        Remove-Item -LiteralPath $resolved -Force -Recurse
    }
}
