#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
javac --release 8 -encoding UTF-8 -d "$work" src/com/fortegt/obd/{Obd,Telemetry,BufferedCsv,CsvLog,PerformanceLog,PollPlan,Generation,DashboardStyle,NeonLayout,LoggerLayout,UsbCsvExport,DiscoveryDrain,LinkWatch,ScreenNames,BluetoothFrame,RelayProtocol,DriveStream,Dct,ScanLoop,GtMark,Tiles,Profiles,Panel,Alerts,SensorBus,CallHold,DriveIndex,FactoryValues}.java test/com/fortegt/obd/*.java tools/RenderPreview.java tools/RenderBadge.java
java -ea -cp "$work" com.fortegt.obd.AlphaCheck
java -ea -cp "$work" com.fortegt.obd.ObdTest
java -ea -cp "$work" com.fortegt.obd.NextVersionTest
java -ea -cp "$work" com.fortegt.obd.PerformanceLogTest
java -ea -cp "$work" com.fortegt.obd.UsbCsvExportTest
java -ea -cp "$work" com.fortegt.obd.LinkWatchTest test/fixtures/link-replay.tsv
javac --release 8 -encoding UTF-8 -cp "$work" -d "$work" desktop/mocks/android/{bluetooth,os}/*.java src/com/fortegt/obd/{BluetoothAttempt,SerialSession}.java desktop/*.java phone/ArchivedLogs.java phone/AutoStartPolicy.java phone/DriveLog.java phone/DriveReport.java phone/DriveMetrics.java phone/DriveLab.java
java -ea -cp "$work" com.fortegt.obd.DriveLogCheck "$work"
java -ea -cp "$work" com.fortegt.obd.RelayCheck
java -ea -cp "$work" com.fortegt.obd.AttemptCheck
java -ea -cp "$work" com.fortegt.obd.SessionCheck
java -ea -cp "$work" com.fortegt.obd.BetaCheck
java -ea -cp "$work" com.fortegt.obd.BetaJournalCheck "$work"
java -ea -cp "$work" com.fortegt.obd.Preview2Check
if [[ $# -gt 1 ]]; then
  java -ea -cp "$work" com.fortegt.obd.DctCheck "${@:2}"
else
  java -ea -cp "$work" com.fortegt.obd.DctCheck test/fixtures/gear-replay.tsv test/fixtures/all-blocks.tsv
fi
java -ea -cp "$work" com.fortegt.obd.Release511Check
java -ea -cp "$work" com.fortegt.obd.Release512Check
java -ea -cp "$work" com.fortegt.obd.Release515Check
java -ea -cp "$work" com.fortegt.obd.Release516Check test/fixtures/telemetry-contract.csv
java -ea -cp "$work" com.fortegt.obd.FuelTiming
java -ea -cp "$work" com.fortegt.obd.RateCheck
if [[ $# -gt 0 ]]; then
  mkdir -p "$1"
  for style in horizon track obsidian; do
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.5.12-${style}-preview.png" demo "$style"
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.5.12-${style}-offline.png" offline "$style"
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.5.12-${style}-bounds.png" bounds "$style"
  done
  for p in 0 1 2 3 4 5 6 7 8 9 10 11; do
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/page$p.png" "page$p" horizon
  done
  for mode in logger-demo logger-offline history; do
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.5.12-${mode}.png" "$mode" horizon
  done
  java -cp "$work" com.fortegt.obd.PerformanceLogTest "$1/Forte-Performance-synthetic.csv"
fi
